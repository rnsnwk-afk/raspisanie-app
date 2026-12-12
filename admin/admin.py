#!/usr/bin/env python3
"""Админка расписания. Только стандартная библиотека. Слушает 127.0.0.1, наружу её отдаёт Caddy по HTTPS."""
import base64, datetime, urllib.error, urllib.request, hashlib, hmac, http.server, json, os, re, secrets, subprocess, tempfile, threading, time
import crashes

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.environ.get("RAS_DATA", "/srv/ras-data/update.json")
CONF = os.environ.get("RAS_CONF", "/etc/ras-admin")            # password, premium.key
STATE = os.environ.get("RAS_STATE", "/var/lib/ras-admin")      # codes.json, backup/
PORT = int(os.environ.get("RAS_PORT", "8787"))
SESSION = 7 * 86400
ORIGIN = os.environ.get("RAS_ORIGIN", "https://your-domain.example")
RP_ID = re.sub(r"^https?://|:\d+$", "", ORIGIN)
LOCK = threading.Lock()
sessions, fails, challenges = {}, {}, {}


class Bad(Exception):
    pass


# ---------- проверка расписания, правила те же, что в School.java ----------

def need(ok, msg):
    if not ok:
        raise Bad(msg)


def text(v, limit, what, lines=False):
    need(isinstance(v, str), what)
    v = v.strip()
    need(len(v) <= limit, f"{what}: слишком длинно")
    need(not re.search(r"[\x00-\x09\x0b-\x1f]" if lines else r"[\x00-\x1f]", v), f"{what}: лишние символы")
    return v


def lesson(v):
    need(isinstance(v, str) and v.count("|") <= 1, "Урок: знак | использовать нельзя")
    s, _, r = v.partition("|")
    s = text(s, 60, "Предмет")
    return f"{s}|{text(r, 40, 'Кабинет') if s else ''}"


def date(v):
    need(isinstance(v, str) and re.fullmatch(r"20\d\d-\d\d-\d\d", v), "Проверь дату")
    try:
        datetime.date.fromisoformat(v)
    except ValueError:
        raise Bad("Такой даты нет: " + v)
    return v


def bells(rows):
    need(isinstance(rows, list) and 1 <= len(rows) <= 15, "Звонки: нужно от 1 до 15 строк")
    prev, out = 0, []
    for row in rows:
        m = re.fullmatch(r"\s*(\d{1,2})[:.](\d\d)\s*[-–—]\s*(\d{1,2})[:.](\d\d)\s*", row if isinstance(row, str) else "", re.A)
        need(m, f"Звонки: не понял «{str(row)[:30]}», нужно 8:00-8:40")
        a, b, c, d = map(int, m.groups())
        need(a < 24 and c < 24 and b < 60 and d < 60 and a * 60 + b >= prev and c * 60 + d > a * 60 + b, f"Звонки: проверь время «{row}»")
        prev = c * 60 + d
        out.append(f"{a}:{b:02}-{c}:{d:02}")
    return out


def clean(d):
    need(isinstance(d, dict), "Неверные данные")
    days, types, bl, off = d.get("days"), d.get("types"), d.get("bells"), d.get("daysOff")
    need(isinstance(days, list) and len(days) == 6 and all(isinstance(x, list) and len(x) <= 15 for x in days), "Нужно 6 дней")
    need(isinstance(types, list) and len(types) == 6 and all(type(x) is int and x in (0, 1) for x in types), "Неверный классный час")
    need(isinstance(bl, list) and len(bl) == 2, "Нужно два расписания звонков")
    need(isinstance(off, list) and len(off) <= 100, "Слишком много каникул")
    out = {"days": [], "bells": [bells(x) for x in bl], "types": types, "daysOff": []}
    for day in days:
        day = [lesson(x) for x in day]
        while day and day[-1] == "|":
            day.pop()
        out["days"].append(day)
    for h in off:
        need(isinstance(h, list) and len(h) == 3, "Каникулы: неверная строка")
        a, b, name = date(h[0]), date(h[1]), text(h[2], 60, "Название каникул")
        need(name, "Каникулы: нужно название")
        need(a <= b, f"Каникулы «{name}»: конец раньше начала")
        out["daysOff"].append([a, b, name])
    out["daysOff"].sort()
    ch = d.get("changes", {})
    need(isinstance(ch, dict) and len(ch) <= 500, "Слишком много замен")
    today = (datetime.date.today() - datetime.timedelta(days=1)).isoformat()
    out["changes"] = {}
    for k, v in sorted(ch.items()):
        m = re.fullmatch(r"(20\d\d-\d\d-\d\d)\|(\d|1[0-4])", k, re.A)
        need(m, "Замена: неверный номер урока")
        if date(m[1]) >= today:
            out["changes"][k] = lesson(v)
    n = d.get("notice") or {}
    need(isinstance(n, dict), "Объявление: неверные данные")
    t = text(n.get("text", ""), 300, "Объявление", lines=True)
    if t:
        out["notice"] = {"text": t, "until": date(n.get("until"))}
    p = d.get("premium") or {}
    need(isinstance(p, dict), "Premium: неверные данные")
    out["premium"] = {"price": text(p.get("price", ""), 100, "Цена"), "contact": text(p.get("contact", ""), 200, "Контакт")}
    return out


def load():
    with open(DATA, encoding="utf-8") as f:
        return json.load(f)


def save(body):
    new = clean(body.get("table"))
    with LOCK:
        old = load()
        need(body.get("base") == old["data"], "Расписание уже изменили в другом месте. Обнови страницу и повтори")
        if new == {k: v for k, v in old.items() if k not in ("data", "app")}:
            return old
        new["data"] = old["data"] + 1
        if "app" in old:
            new["app"] = old["app"]
        bdir = os.path.join(STATE, "backup")
        os.makedirs(bdir, exist_ok=True)
        with open(os.path.join(bdir, f"{old['data']:06}.json"), "w", encoding="utf-8") as f:
            json.dump(old, f, ensure_ascii=False, indent=1)
        for x in sorted(os.listdir(bdir))[:-50]:
            os.remove(os.path.join(bdir, x))
        fd, tmp = tempfile.mkstemp(dir=os.path.dirname(DATA), prefix=".new")
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(new, f, ensure_ascii=False, indent=1)
            f.flush()
            os.fsync(f.fileno())
        os.chmod(tmp, 0o644)
        os.replace(tmp, DATA)
        push_after(old, new)
        return new


# ---------- мгновенный сигнал телефонам через Firebase ----------
# В сигнале только номер расписания. Сами данные телефон скачивает с нашего сервера.

push_token = ["", 0]


def b64u(b):
    return base64.urlsafe_b64encode(b).decode().rstrip("=")


def post_json(url, data, headers):
    r = urllib.request.Request(url, data=data, headers=headers)
    with urllib.request.urlopen(r, timeout=20) as a:
        return json.load(a)


def push_access(key):
    if push_token[1] > time.time() + 60:
        return push_token[0]
    now = int(time.time())
    head = b64u(json.dumps({"alg": "RS256", "typ": "JWT"}).encode())
    claim = b64u(json.dumps({"iss": key["client_email"], "scope": "https://www.googleapis.com/auth/firebase.messaging", "aud": "https://oauth2.googleapis.com/token", "iat": now, "exp": now + 3600}).encode())
    r = openssl(["dgst", "-sha256", "-sign", "k", "d"], {"k": key["private_key"].encode(), "d": f"{head}.{claim}".encode()})
    if r.returncode:
        raise OSError("не подписался запрос к Google")
    a = post_json("https://oauth2.googleapis.com/token", f"grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion={head}.{claim}.{b64u(r.stdout)}".encode(), {"Content-Type": "application/x-www-form-urlencoded"})
    push_token[:] = [a["access_token"], now + int(a["expires_in"])]
    return push_token[0]


def push(topic, number, urgent, dry=False):
    """Возвращает текст для журнала. Неудача не мешает сохранению: телефоны увидят новое при обычной проверке."""
    try:
        with open(os.path.join(CONF, "firebase.json"), encoding="utf-8") as f:
            key = json.load(f)
        body = {"validate_only": dry, "message": {"topic": topic, "data": {"number": str(number)},
                "android": {"priority": "HIGH" if urgent else "NORMAL", "collapse_key": "data", "ttl": "86400s"}}}
        post_json(f"https://fcm.googleapis.com/v1/projects/{key['project_id']}/messages:send", json.dumps(body).encode(),
                  {"Authorization": "Bearer " + push_access(key), "Content-Type": "application/json"})
        out = f"push ok: {topic} {number}"
    except FileNotFoundError:
        out = "push off: no key"
    except urllib.error.HTTPError as e:
        out = f"push failed: HTTP {e.code} " + re.sub(r"\s+", " ", e.read(400).decode(errors="replace"))
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as e:
        out = f"push failed: {type(e).__name__} {e}"
    print(out, flush=True)
    return out


def push_after(old, new):
    soon = [str(datetime.date.today() + datetime.timedelta(days=d)) for d in (0, 1)]
    near = lambda t: {k: v for k, v in t.get("changes", {}).items() if k[:10] in soon}
    urgent = bool(new.get("notice")) and new.get("notice") != old.get("notice") or near(new) != near(old)
    threading.Thread(target=push, args=("class_9d", new["data"], urgent), daemon=True).start()


# ---------- одноразовые коды Premium ----------

ABC = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"       # без похожих 0/O и 1/I


def codes():
    try:
        with open(os.path.join(STATE, "codes.json"), encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        return []


def store_codes(list_):
    fd, tmp = tempfile.mkstemp(dir=STATE, prefix=".codes")
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(list_, f, ensure_ascii=False, indent=1)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, os.path.join(STATE, "codes.json"))


def norm(code):
    return re.sub(r"[^A-Z0-9]", "", code.upper()) if isinstance(code, str) and len(code) <= 200 else ""


def new_code(body):
    note = text(body.get("note", ""), 60, "Кому")
    with LOCK:
        all_ = codes()
        need(len(all_) < 2000, "Слишком много кодов, удали старые")
        raw = "".join(secrets.choice(ABC) for _ in range(12))
        code = "-".join((raw[:4], raw[4:8], raw[8:]))
        all_.insert(0, {"code": code, "note": note, "created": str(datetime.date.today()), "phone": "", "used": ""})
        store_codes(all_)
        return {"code": code, "codes": all_}


def change_code(body, remove):
    with LOCK:
        all_ = codes()
        one = next((c for c in all_ if c["code"] == body.get("code")), None)
        need(one, "Такого кода нет")
        if remove:
            all_.remove(one)
        else:
            one["phone"] = one["used"] = ""
            one.pop("user", None)
        store_codes(all_)
        return {"codes": all_}


def sign(phone):
    r = subprocess.run(["openssl", "dgst", "-sha256", "-sign", os.path.join(CONF, "premium.key")],
                       input=b"raspisanie-premium-1:" + phone.encode(), capture_output=True, timeout=10)
    if r.returncode:
        raise OSError("openssl: " + r.stderr.decode(errors="replace")[:200])
    return "PRO-" + base64.b32encode(r.stdout).decode().rstrip("=")


def redeem(body, ip):
    """Без входа: меняет одноразовый код на активацию для одного телефона."""
    phone = re.sub(r"[^A-Z2-7]", "", str(body.get("phone", ""))[:40].upper())
    need(len(phone) == 10, "Неверный номер телефона")
    code, who = norm(body.get("code")), "code " + ip
    with LOCK:
        need(not too_many(who, 10), "Слишком много попыток. Подожди 15 минут")
        all_ = codes()
        one = next((c for c in all_ if hmac.compare_digest(norm(c["code"]), code)), None)
        if not one:
            fails.setdefault(who, []).append(time.time())
            raise Bad("Такого кода нет. Проверь, всё ли введено верно")
        # тот же телефон может повторить: например, после переустановки
        need(one["phone"] in ("", phone), "Этот код уже использован на другом телефоне")
        activation = sign(phone)                # сначала подпись: сбой не должен сжечь код
        if not one["phone"]:
            one["phone"], one["used"] = phone, str(datetime.date.today())
            if body.get("key") is not None:
                one["user"] = users()["all"].get(key_of(body), {}).get("id", 0)
            store_codes(all_)
        return {"activation": activation}


# ---------- люди: номер вместо регистрации ----------
# Ключ придумывает само приложение, он случайный. Храним отпечаток ключа, номер, класс, версию и даты. Имён и адресов нет.

def users():
    try:
        with open(os.path.join(STATE, "users.json"), encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        return {"next": 1, "all": {}}


def store_users(u):
    fd, tmp = tempfile.mkstemp(dir=STATE, prefix=".users")
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(u, f, ensure_ascii=False, separators=(",", ":"))
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, os.path.join(STATE, "users.json"))


def key_of(body):
    k = body.get("key")
    need(isinstance(k, str) and re.fullmatch(r"[0-9a-f]{32}", k), "Неверный ключ")
    return hashlib.sha256(k.encode()).hexdigest()[:32]


def hello(body, ip):
    """Без входа. Первый раз выдаёт номер, потом отмечает, что человек пользуется."""
    k, cls, ver = key_of(body), body.get("class"), body.get("version")
    need(isinstance(cls, str) and re.fullmatch(r"\d{1,2}[a-z]", cls), "Неверный класс")
    need(isinstance(ver, str) and re.fullmatch(r"[0-9.]{1,12}", ver), "Неверная версия")
    today = str(datetime.date.today())
    with LOCK:
        u = users()
        one = u["all"].get(k)
        if not one:
            who, now = "new " + ip, time.time()
            clean_fails(now)
            mine = [t for t in fails.get(who, []) if t > now - 900]
            # в школьной сети адрес общий, поэтому предел с запасом на весь класс
            need(len(mine) < 60 and len(u["all"]) < 5000, "Слишком много новых людей сразу. Попробуй позже")
            fails[who] = mine + [now]
            one = u["all"][k] = {"id": u["next"], "created": today}
            u["next"] += 1
        new = {**one, "class": cls, "version": ver, "seen": today}
        if new != one or one.get("seen") != today:
            u["all"][k] = new
            store_users(u)
        return {"id": one["id"]}


def people():
    return sorted(users()["all"].values(), key=lambda x: -x["id"])


def forget(body):
    with LOCK:
        u = users()
        k = next((k for k, v in u["all"].items() if v["id"] == body.get("id")), None)
        need(k, "Такого ID нет")
        del u["all"][k]                         # номер второй раз никому не достанется
        store_users(u)
        return {"users": people()}


# ---------- отчёты о вылетах ----------

def crash(body, ip):
    k, report, who, now = key_of(body), crashes.check(body), "crash " + ip, time.time()
    need(report, "Неверный отчёт")
    with LOCK:
        clean_fails(now)
        mine = [t for t in fails.get(who, []) if t > now - 900]
        need(len(mine) < 30, "Слишком много отчётов")
        fails[who] = mine + [now]
        crashes.add(STATE, report, users()["all"].get(k, {}).get("id", 0))
    return {"ok": True}


def crash_remove(body):
    with LOCK:
        left = [c for c in crashes.load(STATE) if c["sig"] != body.get("sig")]
        crashes.store(STATE, left)
        return {"crashes": left}


# ---------- вход ----------

def password_file():
    return os.path.join(CONF, "password")


def check_password(pw):
    try:
        with open(password_file()) as f:
            salt, want = f.read().split()
    except (FileNotFoundError, ValueError):
        raise Bad("Пароль ещё не задан")
    got = hashlib.scrypt(pw.encode(), salt=bytes.fromhex(salt), n=2 ** 14, r=8, p=1)
    return hmac.compare_digest(got.hex(), want)


def clean_fails(now):
    for k in [k for k, v in fails.items() if v[-1] < now - 900]:
        del fails[k]


def too_many(ip, limit=5):
    now = time.time()
    clean_fails(now)
    mine = [t for t in fails.get(ip, []) if t > now - 900]
    # общий предел отдельно для входа и для кодов: перебор кодов не должен закрыть вход админу
    kind = ip.split(" ")[0] if " " in ip else ""
    if kind == "finger":                        # подпись не подобрать, а общий предел позволил бы закрыть вход админу
        return len(mine) >= limit
    return len(mine) >= limit or sum(len(v) for k, v in fails.items() if (k.split(" ")[0] if " " in k else "") == kind) >= (300 if kind else 100)


def login(body, ip):
    pw = body.get("password")
    need(isinstance(pw, str) and 0 < len(pw) <= 200, "Введи пароль")
    with LOCK:                                  # по одной проверке за раз: перебор не съест память сервера
        need(not only_finger(), "Вход по паролю выключен, войди по отпечатку")
        need(not too_many(ip), "Слишком много попыток. Подожди 15 минут")
        if not check_password(pw):
            fails.setdefault(ip, []).append(time.time())
            print("login failed", ip, flush=True)
            raise Bad("Неверный пароль")
        fails.pop(ip, None)
        print("login ok", ip, flush=True)
        return new_session()


def new_session(finger=False):
    token = secrets.token_urlsafe(32)
    now = time.time()
    for k in [k for k, v in sessions.items() if v[0] < now]:
        del sessions[k]
    sessions[token] = (now + SESSION, stamp(), finger)
    return token


def stamp():
    """Меняется вместе с паролем: тогда перестают действовать и входы, и ключи доступа."""
    return os.stat(password_file()).st_mtime_ns


# ---------- вход по отпечатку (WebAuthn) ----------
# Палец проверяет телефон. Сюда приходит подпись случайного числа, а хранится только открытый ключ.

def keys():
    try:
        with open(os.path.join(STATE, "keys.json"), encoding="utf-8") as f:
            all_ = json.load(f)
    except FileNotFoundError:
        return []
    try:
        return [k for k in all_ if k["stamp"] == stamp()]
    except FileNotFoundError:
        return []


def store_keys(list_):
    fd, tmp = tempfile.mkstemp(dir=STATE, prefix=".keys")
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(list_, f, ensure_ascii=False)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, os.path.join(STATE, "keys.json"))


def key_names():
    return [{"id": k["id"], "name": k["name"], "created": k["created"]} for k in keys()]


def unb64(v, limit=4096):
    need(isinstance(v, str) and 0 < len(v) <= limit and re.fullmatch(r"[A-Za-z0-9_-]+", v), "Неверные данные ключа")
    return base64.urlsafe_b64decode(v + "=" * (-len(v) % 4))


def challenge(kind, ip):
    now = time.time()
    for c in [c for c, v in challenges.items() if v[1] < now]:
        del challenges[c]
    # у каждого адреса свои 10 мест: чужой поток запросов не вытеснит запрос админа
    mine = [c for c, v in challenges.items() if v[2] == ip]
    for c in mine[:-9]:
        del challenges[c]
    while len(challenges) >= 5000:
        del challenges[next(iter(challenges))]
    c = secrets.token_urlsafe(32)
    challenges[c] = (kind, now + 300, ip)
    return c


def check_client(body, kind):
    """Ответ браузера: тот ли запрос, тот ли сайт, проверен ли палец. Возвращает данные, которые подписал телефон."""
    client, auth = unb64(body.get("client")), unb64(body.get("auth"))
    c = json.loads(client)
    need(isinstance(c, dict), "Неверные данные ключа")
    saved = challenges.pop(c.get("challenge"), None) if isinstance(c.get("challenge"), str) else None   # каждое число годится один раз
    need(saved and saved[0] == kind and saved[1] > time.time(), "Запрос устарел, попробуй ещё раз")
    need(c.get("type") == "webauthn." + kind and c.get("origin") == ORIGIN and not c.get("crossOrigin"), "Запрос с другого сайта")
    need(len(auth) >= 37 and hmac.compare_digest(auth[:32], hashlib.sha256(RP_ID.encode()).digest()), "Ключ от другого сайта")
    need(auth[32] & 1 and auth[32] & 4, "Телефон не подтвердил отпечаток")
    return auth, auth + hashlib.sha256(client).digest()


def openssl(args, files):
    with tempfile.TemporaryDirectory() as d:
        for n, b in files.items():
            with open(os.path.join(d, n), "wb") as f:
                f.write(b)
        return subprocess.run(["openssl", *args], cwd=d, capture_output=True, timeout=10)


def pem(der):
    return b"-----BEGIN PUBLIC KEY-----\n" + base64.encodebytes(der) + b"-----END PUBLIC KEY-----\n"


def key_add(body, ip):
    """Только после входа и ещё раз с паролем: забытая открытая админка не должна дать постоянный доступ."""
    pw = body.get("password")
    need(isinstance(pw, str) and 0 < len(pw) <= 200, "Введи пароль")
    with LOCK:
        need(not too_many(ip), "Слишком много попыток. Подожди 15 минут")
        if not check_password(pw):
            fails.setdefault(ip, []).append(time.time())
            raise Bad("Неверный пароль")
        need(len(keys()) < 10, "Слишком много ключей, удали старые")
        return {"challenge": challenge("create", ip), "rp": RP_ID, "have": [k["id"] for k in keys()]}


def key_save(body):
    with LOCK:
        auth, _ = check_client(body, "create")
        need(auth[32] & 64 and len(auth) >= 55, "Телефон не создал ключ")
        n = int.from_bytes(auth[53:55], "big")
        cid, public = auth[55:55 + n], unb64(body.get("public"))
        need(0 < n <= 1023 and len(cid) == n and cid == unb64(body.get("id")), "Неверный ключ")
        r = openssl(["pkey", "-pubin", "-in", "k", "-noout", "-text_pub"], {"k": pem(public)})
        need(r.returncode == 0 and b"prime256v1" in r.stdout, "Такой ключ не поддерживается")
        all_ = [k for k in keys() if k["id"] != body["id"]]
        need(len(all_) < 10, "Слишком много ключей, удали старые")
        all_.append({"id": body["id"], "public": body["public"], "count": int.from_bytes(auth[33:37], "big"), "stamp": stamp(),
                     "name": text(body.get("name", ""), 40, "Название") or "Телефон", "created": str(datetime.date.today())})
        store_keys(all_)
        print("key added", flush=True)
        return {"keys": key_names()}


def key_remove(body):
    with LOCK:
        all_ = keys()
        left = [k for k in all_ if k["id"] != body.get("id")]
        need(len(left) < len(all_), "Такого ключа нет")
        store_keys(left)
        return {"keys": key_names()}


def key_login(body, ip):
    who = "finger " + ip
    with LOCK:
        need(not too_many(who, 10), "Слишком много попыток. Подожди 15 минут")
        try:
            all_ = keys()
            one = next((k for k in all_ if k["id"] == body.get("id")), None)
            need(one, "Этот ключ не подходит. Войди по паролю")
            auth, signed = check_client(body, "get")
            r = openssl(["dgst", "-sha256", "-verify", "k", "-signature", "s", "d"], {"k": pem(unb64(one["public"])), "s": unb64(body.get("signature")), "d": signed})
            need(r.returncode == 0, "Подпись не подошла")
            count = int.from_bytes(auth[33:37], "big")
            need(count == one["count"] == 0 or count > one["count"], "Похоже на копию ключа. Войди по паролю")
        except (Bad, ValueError):
            fails.setdefault(who, []).append(time.time())
            print("finger failed", ip, flush=True)
            raise
        if count:
            one["count"] = count
            store_keys(all_)
        print("finger ok", ip, flush=True)
        return new_session(True)


def only_finger():
    """Вход по паролю выключен. Если ключей нет (например, пароль сменили в Termux), пароль снова работает: запереться нельзя."""
    return os.path.exists(os.path.join(STATE, "only-finger")) and bool(keys())


def set_only(body, token):
    with LOCK:
        path = os.path.join(STATE, "only-finger")
        if body.get("on") is True:
            need(keys(), "Сначала включи вход по отпечатку")
            need(sessions[token][2], "Сначала выйди и войди по отпечатку: так мы убедимся, что он работает")
            open(path, "w").close()
        elif os.path.exists(path):
            os.remove(path)
        print("only finger:", only_finger(), flush=True)
        return {"only": only_finger()}


def logged_in(token):
    s = sessions.get(token)
    try:                                        # смена пароля закрывает все входы
        return bool(s) and s[0] > time.time() and s[1] == os.stat(password_file()).st_mtime_ns
    except FileNotFoundError:
        return False


class H(http.server.BaseHTTPRequestHandler):
    server_version, sys_version = "ras", ""
    timeout = 20
    FILES = {"/admin/": ("admin.html", "text/html"), "/admin/admin.js": ("admin.js", "text/javascript"),
             "/admin/preview": ("preview.html", "text/html"), "/admin/preview.js": ("preview.js", "text/javascript")}

    def log_message(self, fmt, *args):
        pass

    def reply(self, code, body, kind="application/json", **extra):
        if not isinstance(body, bytes):
            body = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind + "; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Robots-Tag", "noindex")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'")
        for k, v in extra.items():
            self.send_header(k.replace("_", "-"), v)
        self.end_headers()
        self.wfile.write(body)

    def token(self):
        m = re.search(r"(?:^|;\s*)ras=([A-Za-z0-9_-]+)", self.headers.get("Cookie", ""))
        return m[1] if m else ""

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/admin":
            return self.reply(302, b"", Location="/admin/")
        if path in self.FILES:
            name, kind = self.FILES[path]
            with open(os.path.join(HERE, name), "rb") as f:
                return self.reply(200, f.read(), kind)
        if path == "/admin/api/preview":          # черновик расписаний всей школы, видит только админ
            if not logged_in(self.token()):
                return self.reply(401, {"error": "Нужно войти"})
            with open(os.path.join(HERE, "classes.json"), "rb") as f:
                return self.reply(200, f.read())
        if path == "/admin/api/state":
            if not logged_in(self.token()):
                return self.reply(401, {"error": "Нужно войти"})
            try:
                return self.reply(200, {"table": load(), "codes": codes(), "users": people(), "crashes": crashes.load(STATE), "keys": key_names(), "only": only_finger(), "hint": "Меняется в Termux: bash /root/ras/admin/password.sh. "})
            except (OSError, ValueError) as e:
                print("state:", e, flush=True)
                return self.reply(500, {"error": "На сервере не читается файл расписания"})
        self.reply(404, {"error": "Нет такой страницы"})

    def do_POST(self):
        try:
            # чужой сайт не может отправить такой заголовок: защита вместе с SameSite
            need(self.headers.get("X-Ras") == "1", "Запрос отклонён")
            size = int(self.headers.get("Content-Length") or 0)
            need(0 < size <= 200_000, "Слишком большой запрос")
            body = json.loads(self.rfile.read(size))
            need(isinstance(body, dict), "Неверные данные")
            if self.path == "/admin/api/login":
                ip = self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()
                return self.reply(200, {"ok": True}, Set_Cookie=f"ras={login(body, ip)}; Path=/admin; Max-Age={SESSION}; HttpOnly; Secure; SameSite=Strict")
            if self.path == "/admin/api/key-ask":   # начало входа по отпечатку
                ip = self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()
                with LOCK:
                    ids = [k["id"] for k in keys()]
                    return self.reply(200, {"have": ids, "rp": RP_ID, "only": only_finger(), "challenge": challenge("get", ip) if ids else ""})
            if self.path == "/admin/api/key-login":
                ip = self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()
                return self.reply(200, {"ok": True}, Set_Cookie=f"ras={key_login(body, ip)}; Path=/admin; Max-Age={SESSION}; HttpOnly; Secure; SameSite=Strict")
            if self.path == "/admin/api/hello":
                return self.reply(200, hello(body, self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()))
            if self.path == "/admin/api/crash":
                return self.reply(200, crash(body, self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()))
            if self.path == "/admin/api/redeem":
                return self.reply(200, redeem(body, self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()))
            if not logged_in(self.token()):
                return self.reply(401, {"error": "Нужно войти"})
            if self.path == "/admin/api/save":
                return self.reply(200, {"table": save(body)})
            if self.path == "/admin/api/code":
                return self.reply(200, new_code(body))
            if self.path == "/admin/api/key-add":
                return self.reply(200, key_add(body, self.headers.get("X-Forwarded-For", "?").split(",")[-1].strip()))
            if self.path == "/admin/api/key-save":
                return self.reply(200, key_save(body))
            if self.path == "/admin/api/only":
                return self.reply(200, set_only(body, self.token()))
            if self.path == "/admin/api/key-remove":
                return self.reply(200, key_remove(body))
            if self.path == "/admin/api/crash-remove":
                return self.reply(200, crash_remove(body))
            if self.path == "/admin/api/forget":
                return self.reply(200, forget(body))
            if self.path in ("/admin/api/unbind", "/admin/api/remove"):
                return self.reply(200, change_code(body, self.path.endswith("remove")))
            if self.path == "/admin/api/logout":
                sessions.pop(self.token(), None)
                return self.reply(200, {"ok": True}, Set_Cookie="ras=; Path=/admin; Max-Age=0; HttpOnly; Secure; SameSite=Strict")
            self.reply(404, {"error": "Нет такой страницы"})
        except Bad as e:
            self.reply(400, {"error": str(e)})
        except (ValueError, KeyError, TypeError):
            self.reply(400, {"error": "Неверные данные"})
        except (OSError, subprocess.SubprocessError) as e:
            print(self.path, e, flush=True)
            self.reply(500, {"error": "Сервер не смог сохранить. Ничего не изменилось"})


if __name__ == "__main__":
    http.server.ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
