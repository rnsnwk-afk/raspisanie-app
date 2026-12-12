"""Отчёты о вылетах приложения. Одинаковые складываются в одну запись, скрытые имена переводит карта сборки."""
import datetime, hashlib, json, os, re, tempfile

MAPS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "maps")
FRAME = re.compile(r"at ([\w.$]+)\.([\w$<>]+):(-?\d+)$")
HEAD = re.compile(r"((?:Caused by: )?)([\w.$]+)(: .*)$")
MAPPED = re.compile(r"    (?:(\d+):(\d+):)?\S+ ([^\s(]+)\([^)]*\)(?::(\d+))?(?::(\d+))? -> (\S+)$")


def load(state):
    try:
        with open(os.path.join(state, "crashes.json"), encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        return []


def store(state, items):
    fd, tmp = tempfile.mkstemp(dir=state, prefix=".crashes")
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(items, f, ensure_ascii=False, separators=(",", ":"))
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, os.path.join(state, "crashes.json"))


def readable(trace, version):
    """Карта большая, поэтому читаем её построчно и берём только нужные классы."""
    lines = trace.split("\n")
    want = {m[1] for m in map(FRAME.match, lines) if m} | {m[2] for m in map(HEAD.match, lines) if m}
    names, methods, cur = {}, {}, None
    try:
        with open(os.path.join(MAPS, f"mapping-{version}.txt"), encoding="utf-8") as f:
            for l in f:
                if l[0] not in " #\n":
                    a, _, b = l.rstrip().rstrip(":").partition(" -> ")
                    cur = b if b in want else None
                    if cur:
                        names[cur] = a
                elif cur and (m := MAPPED.match(l.rstrip())):
                    methods.setdefault((cur, m[6]), []).append(m)
    except FileNotFoundError:
        return trace
    out = []
    for l in lines:
        if m := FRAME.match(l):
            cls, name, line = m[1], m[2], int(m[3])
            hits = methods.get((cls, name), [])
            exact = [h for h in hits if h[1] and int(h[1]) <= line <= int(h[2])]
            for h in exact or hits[:1]:
                full = h[3] if "." in h[3] else names[cls] + "." + h[3]
                at = int(h[4] or 0)
                if exact and h[5] and int(h[5]) - at == int(h[2]) - int(h[1]):
                    at += line - int(h[1])
                if exact and not at:
                    continue                    # служебный метод, его добавил сборщик
                out.append(f"at {full}" + (f":{at}" if exact else ""))
            if not hits:
                out.append(f"at {names.get(cls, cls)}.{name}" + (f":{line}" if line > 0 else ""))
        elif (m := HEAD.match(l)) and m[2] in names:
            out.append(m[1] + names[m[2]] + m[3])
        else:
            out.append(l)
    return "\n".join(out)


def check(body):
    """Отчёт приходит без входа, поэтому верим только тому, что подходит по виду. None, если не подходит."""
    ver, sdk, model, trace = (body.get(k) for k in ("version", "android", "model", "trace"))
    if not (isinstance(ver, str) and re.fullmatch(r"[0-9.]{1,12}", ver) and type(sdk) is int and 20 < sdk < 100
            and isinstance(model, str) and isinstance(trace, str) and 0 < len(trace) <= 6000):
        return None
    trace = "".join(x for x in trace if x == "\n" or x.isprintable()).strip()
    return (ver, f"{re.sub(r'[^A-Za-z0-9 .()+_-]', '', model)[:60]}, Android API {sdk}", trace) if trace else None


def add(state, report, uid):
    ver, phone, trace = report
    # один и тот же вылет узнаём по месту в коде: текст ошибки бывает разным
    place = "\n".join(l if l.startswith("at ") else l.split(": ")[0] for l in trace.split("\n"))
    sig = hashlib.sha256((ver + "\n" + place).encode()).hexdigest()[:16]
    items, today = load(state), str(datetime.date.today())
    one = next((c for c in items if c["sig"] == sig), None)
    if one:
        items.remove(one)
    else:
        one = {"sig": sig, "version": ver, "count": 0, "first": today, "phones": [], "ids": [], "trace": readable(trace, ver)}
    one["count"] += 1
    one["last"] = today
    if phone not in one["phones"]:
        one["phones"] = (one["phones"] + [phone])[-5:]
    if uid and uid not in one["ids"]:
        one["ids"] = (one["ids"] + [uid])[-20:]
    store(state, ([one] + items)[:100])
