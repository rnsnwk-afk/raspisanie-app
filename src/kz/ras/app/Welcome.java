package kz.ras.app;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Первый запуск: заставка, приветствие, класс, свои кабинеты, цвет, разрешения, виджет. */
public class Welcome extends Activity {
    static final String MODE = "mode";
    static final int FIRST = 0, REPLAY = 1, CLASS = 2;
    private static final int HELLO = 0, GRADE = 1, ROOMS = 2, COLOR = 3, ALLOW = 4, WIDGET = 5, READY = 6;
    private static final int FILL = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String[] DAYS = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Integer> steps = new ArrayList<>();
    private Look look;
    private int[] colors;
    private FrameLayout root, stage;
    private LinearLayout header, page, foot;
    private View bar;
    private int mode, at;
    private ValueAnimator moving;
    private Runnable clock;
    private List<School.Grade> grades = new ArrayList<>();
    private boolean gradesFailed;
    private School.Grade chosen;
    private int grade;
    private boolean loading;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        android.content.res.Configuration o = new Look(base).override(base);
        if (o != null) applyOverrideConfiguration(o);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getIntExtra(MODE, FIRST);
        colors();
        root = new FrameLayout(this);
        stage = new FrameLayout(this);
        root.addView(stage, FILL, FILL);
        header();
        setContentView(root);
        paintWindow();
        grades = Store.grades(this);
        loadGrades();
        if (mode == CLASS) { steps.add(GRADE); steps.add(ROOMS); show(0, 0); return; }
        if (b == null) splash(); else begin();
    }

    @Override protected void onDestroy() { super.onDestroy(); handler.removeCallbacksAndMessages(null); if (moving != null) moving.cancel(); }

    private void colors() { look = new Look(this); colors = look.colors(this); }

    private void paintWindow() {
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(c(Theme.BG)));
        getWindow().setStatusBarColor(c(Theme.BG));
        getWindow().setNavigationBarColor(c(Theme.BG));
    }

    private int c(int slot) { return colors[slot]; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    /** Текст, который точно виден на этом фоне. */
    private int ink(int slot, int on) { return Theme.readable(c(slot), c(on)); }

    // ---------- заставка ----------

    private void splash() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setGravity(Gravity.CENTER);
        s.setBackgroundResource(R.drawable.launcher_bg);
        s.setClickable(true);
        getWindow().setStatusBarColor(0xFF2F9A70);
        getWindow().setNavigationBarColor(0xFF0E4A34);
        ImageView v = new ImageView(this);
        AnimatedVectorDrawable a = (AnimatedVectorDrawable) getDrawable(R.drawable.splash_anim);
        v.setImageDrawable(a);
        s.addView(v, dp(132), dp(132));
        LinearLayout name = new LinearLayout(this);
        name.setPadding(0, dp(22), 0, 0);
        String word = "Расписание";
        name.setContentDescription(word);
        for (int i = 0; i < word.length(); i++) {
            TextView t = new TextView(this);
            t.setText(word.substring(i, i + 1));
            t.setTextSize(32);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(0xFFFFFFFF);
            t.setAlpha(0);
            t.setTranslationY(dp(20));
            t.animate().alpha(1).translationY(0).setStartDelay(900 + i * 45L).setDuration(700).setInterpolator(Motion.BOUNCE);
            name.addView(t);
        }
        s.addView(name, new LinearLayout.LayoutParams(WRAP, WRAP));
        root.addView(s, FILL, FILL);
        a.start();
        handler.postDelayed(() -> {
            paintWindow();
            begin();
            if (!Motion.on() || !s.isAttachedToWindow()) { root.removeView(s); return; }
            Animator out = ViewAnimationUtils.createCircularReveal(s, s.getWidth() / 2, (int) (s.getHeight() * 0.45f), (float) Math.hypot(s.getWidth(), s.getHeight()), 0);
            out.setDuration(750);
            out.setInterpolator(Motion.SOFT);
            out.addListener(new AnimatorListenerAdapter() { @Override public void onAnimationEnd(Animator x) { s.setVisibility(View.GONE); root.removeView(s); } });
            out.start();
        }, Motion.on() ? 2300 : 600);
    }

    /** Лишние шаги не показываем: нечего выбирать, уже разрешено, виджет стоит. */
    private void begin() {
        steps.clear();
        steps.add(HELLO);
        if (grades.size() > 1 || gradesFailed && mode == FIRST) steps.add(GRADE);
        steps.add(ROOMS);
        steps.add(COLOR);
        if (mode == REPLAY || !notifyOk() || !batteryOk()) steps.add(ALLOW);
        if (mode == REPLAY || !hasWidget()) steps.add(WIDGET);
        steps.add(READY);
        show(0, 0);
    }

    private void loadGrades() {
        new Thread(() -> {
            String s = Sync.grades();
            handler.post(() -> {
                gradesFailed = s == null && grades.isEmpty();
                if (s != null) { Store.saveGrades(this, s); grades = School.grades(s); }
                if (at < steps.size() && steps.get(at) == GRADE) {
                    if (grades.size() < 2 && !gradesFailed) next();     // открыт только один класс, выбирать нечего
                    else if (chosen == null && !loading) show(at, 0);
                }
                else if (!steps.isEmpty() && steps.get(at) == HELLO && grades.size() > 1 && !steps.contains(GRADE)) steps.add(1, GRADE);
            });
        }).start();
    }

    // ---------- рамка: шапка с полоской и страница ----------

    private void header() {
        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(56), 0);
        ImageView back = icon(R.drawable.ic_arrow_left, ink(Theme.TEXT, Theme.BG));
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Назад");
        back.setOnClickListener(v -> onBackPressed());
        Motion.press(back, 0.8f);
        header.addView(back, dp(48), dp(48));
        FrameLayout track = new FrameLayout(this);
        track.setBackground(shape(c(Theme.LINE), 3));
        track.setClipToOutline(true);
        bar = new View(this);
        bar.setBackground(shape(c(Theme.ACCENT), 3));
        bar.setPivotX(0);
        bar.setScaleX(0);
        track.addView(bar, FILL, FILL);
        header.addView(track, new LinearLayout.LayoutParams(0, dp(5), 1));
        header.setVisibility(View.INVISIBLE);
        root.addView(header, FILL, dp(64));
    }

    @Override public void onBackPressed() {
        if (moving != null || loading) return;
        if (at > 0 && steps.get(at) != READY) show(at - 1, -1);
        else super.onBackPressed();
    }

    private void next() {
        if (moving != null) return;
        if (at + 1 < steps.size()) { show(at + 1, 1); return; }
        Store.setWelcomed(this);
        Updater.update(this);
        if (mode == FIRST) startActivity(new Intent(this, MainActivity.class));
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /** dir: 1 вперёд, -1 назад, 0 без движения. */
    private void show(int i, int dir) {
        if (moving != null) moving.end();
        handler.removeCallbacks(clock);
        at = i;
        int step = steps.get(i);
        View old = stage.getChildAt(stage.getChildCount() - 1);

        LinearLayout all = column();
        all.setBackgroundColor(c(Theme.BG));
        all.setClickable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page = column();
        page.setPadding(dp(24), dp(72), dp(24), dp(12));
        page.setClipToPadding(false);
        page.setClipChildren(false);
        scroll.addView(page);
        foot = column();
        foot.setPadding(dp(24), dp(8), dp(24), dp(20));
        all.addView(scroll, new LinearLayout.LayoutParams(FILL, 0, 1));
        all.addView(foot, FILL, WRAP);
        if (step == HELLO) hello(); else if (step == GRADE) pickGrade(); else if (step == ROOMS) pickRooms(); else if (step == COLOR) pickColor();
        else if (step == ALLOW) allow(); else if (step == WIDGET) widget(); else ready();

        boolean bare = step == HELLO || step == READY;
        header.setVisibility(View.VISIBLE);
        header.animate().alpha(bare ? 0 : 1).setDuration(250).withEndAction(() -> header.setVisibility(bare ? View.INVISIBLE : View.VISIBLE));
        bar.animate().scaleX(steps.size() < 2 ? 1 : (float) i / (steps.size() - 1)).setDuration(600).setInterpolator(Motion.SOFT);

        stage.addView(all, dir < 0 ? 0 : stage.getChildCount(), new FrameLayout.LayoutParams(FILL, FILL));
        if (old == null || dir == 0 || !Motion.on()) {
            if (old != null) stage.removeView(old);
            if (old == null) Motion.rise(page, dp(26));
            return;
        }
        Motion.rise(page, dp(26));
        View upper = dir > 0 ? all : old, lower = dir > 0 ? old : all;
        float w = Math.max(1, stage.getWidth());
        upper.setElevation(dp(14));
        moving = ValueAnimator.ofFloat(dir > 0 ? 1 : 0, dir > 0 ? 0 : 1).setDuration(480);
        moving.setInterpolator(Motion.SOFT);
        moving.addUpdateListener(a -> {
            float k = (float) a.getAnimatedValue();
            upper.setTranslationX(w * k);
            lower.setTranslationX(-0.28f * w * (1 - k));
        });
        upper.setTranslationX(dir > 0 ? w : 0);
        moving.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                moving = null;
                stage.removeView(old);
                all.setTranslationX(0);
                all.setElevation(0);
            }
        });
        moving.start();
    }

    // ---------- шаги ----------

    private void hello() {
        title("Привет! Теперь урок всегда перед глазами", "Так он выглядит на экране блокировки:");
        LinearLayout note = column();
        note.setBackground(shape(mix(c(Theme.CARD), c(Theme.TEXT), 0.07f), 6));
        note.setPadding(dp(14), dp(12), dp(14), dp(14));
        note.addView(text("Расписание · 3 урок · до 10:20", 13, c(Theme.MUTED), false));
        LinearLayout plate = row();
        plate.setBackground(shape(c(Theme.N_BG), 6));
        plate.setPadding(dp(14), dp(10), dp(14), dp(10));
        Motion.Rolling timer = new Motion.Rolling(this, dp(33), c(Theme.N_TIMER), Typeface.DEFAULT);
        int[] left = {12 * 60 + 45};
        clock = () -> {
            timer.setText(String.format("%02d:%02d", left[0] / 60, left[0] % 60));
            left[0] = left[0] > 0 ? left[0] - 1 : 2400;
            handler.postDelayed(clock, 1000);
        };
        clock.run();
        plate.addView(timer, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout words = column();
        words.setPadding(dp(16), 0, 0, 0);
        words.addView(text("Геометрия", 15, c(Theme.N_TITLE), true));
        words.addView(text("каб. 220", 14, c(Theme.N_ROOM), false));
        words.addView(text("→ География, 319", 13, c(Theme.N_NEXT), false));
        plate.addView(words);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
        lp.topMargin = dp(8);
        note.addView(plate, lp);
        add(note, 0);
        item(R.drawable.ic_layout_grid, "Виджет на главном экране", "Урок, кабинет и время до звонка", 22);
        item(R.drawable.ic_bell, "Замены и объявления", "Приходят сами через интернет", 12);
        item(R.drawable.ic_palette, "Темы на любой вкус", "Можно собрать свою", 12);
        button("Начать", true, v -> next());
    }

    private void pickGrade() {
        title("В каком ты классе?", "Расписание подставится само. Потом класс можно сменить в настройках.");
        if (grades.isEmpty()) {
            add(text(gradesFailed ? "Не получилось загрузить список классов. Проверь интернет." : "Загружаю список…", 16, ink(Theme.TEXT, Theme.BG), false), 8);
            if (gradesFailed) {
                button("Повторить", true, v -> { gradesFailed = false; show(at, 0); loadGrades(); });
                skip("Выберу потом");
            }
            return;
        }
        Set<Integer> numbers = new LinkedHashSet<>();
        for (School.Grade g : grades) numbers.add(number(g));
        if (chosen == null && mode != FIRST) for (School.Grade g : grades) if (g.id.equals(Store.classId(this))) { chosen = g; grade = number(g); }
        label("Класс", 8);
        LinearLayout letters = column();
        TextView info = text("", 16, ink(Theme.MUTED, Theme.BG), false);
        TextView[] ok = {null};
        List<Object> ns = new ArrayList<>(numbers);
        TextView letterLabel = text("Буква", 15, ink(Theme.MUTED, Theme.BG), true);
        Runnable[] fill = {null};
        fill[0] = () -> {
            letters.removeAllViews();
            letterLabel.setVisibility(grade == 0 ? View.INVISIBLE : View.VISIBLE);
            List<Object> ls = new ArrayList<>();
            List<School.Grade> at1 = new ArrayList<>();
            for (School.Grade g : grades) if (number(g) == grade) { at1.add(g); ls.add(g.name.substring(g.name.length() - 1)); }
            letters.addView(chips(ls, at1.indexOf(chosen), n -> { chosen = at1.get(n); tell(info, ok[0]); }));
            tell(info, ok[0]);
        };
        add(chips(ns, ns.indexOf(grade), n -> { grade = (Integer) ns.get(n); chosen = null; fill[0].run(); }), 8);
        add(letterLabel, 16);
        add(letters, 8);
        add(info, 14);
        ok[0] = button("Дальше", chosen != null, v -> takeClass((TextView) v, info));
        fill[0].run();
    }

    private static int number(School.Grade g) { return Integer.parseInt(g.name.substring(0, g.name.length() - 1)); }

    private void tell(TextView info, TextView ok) {
        info.setText(chosen == null ? "" : chosen.name + ", " + chosen.shift + " смена");
        if (ok != null) enable(ok, chosen != null);
    }

    private void takeClass(TextView ok, TextView info) {
        if (chosen == null || loading) return;
        if (chosen.id.equals(Store.classId(this)) && Store.welcomed(this)) { next(); return; }   // тот же класс: свои правки не трогаем
        loading = true;
        enable(ok, false);
        ok.setText("Загружаю…");
        School.Grade g = chosen;
        new Thread(() -> {
            String json = null;
            try {
                json = Sync.download(g.id);
            } catch (java.io.IOException e) {
                android.util.Log.w("Raspisanie", "class", e);
            }
            String got = json;
            handler.post(() -> {
                loading = false;
                ok.setText("Дальше");
                enable(ok, true);
                if (got == null) { info.setText("Не получилось загрузить расписание " + g.name + ". Проверь интернет и нажми ещё раз."); return; }
                Store.switchClass(this, g.id, got);
                Updater.update(this);
                next();
            });
        }).start();
    }

    private void pickRooms() {
        Timetable t = Store.load(this);
        Map<String, String[]> split = t.splitLessons();
        title("Твои кабинеты", split.isEmpty() ? "Твой класс на группы не делится, выбирать нечего." : "На этих уроках класс делится на группы. Выбери, куда ходишь ты.");
        for (Map.Entry<String, String[]> e : split.entrySet()) {
            String key = e.getKey();
            StringBuilder when = new StringBuilder();
            for (int d = 0; d < Timetable.DAYS; d++) for (String[] l : t.lessons(d)) if ((l[0] + "|" + l[1]).equals(key)) { when.append(when.length() > 0 ? ", " : "").append(DAYS[d]); break; }
            LinearLayout card = column();
            card.setBackground(shape(c(Theme.CARD), 6));
            card.setPadding(dp(14), dp(12), dp(14), dp(14));
            LinearLayout head = row();
            head.addView(text(key.substring(0, key.indexOf('|')), 16, ink(Theme.TEXT, Theme.CARD), true));
            TextView days = text("  " + when, 14, ink(Theme.MUTED, Theme.CARD), false);
            head.addView(days);
            card.addView(head);
            List<Object> rooms = new ArrayList<>(java.util.Arrays.asList(e.getValue()));
            View row = chips(rooms, rooms.indexOf(t.groups.get(key)), Math.max(2, rooms.size()), Theme.BG, n -> {
                Timetable now = Store.load(this);
                now.groups.put(key, (String) rooms.get(n));
                Store.save(this, now);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
            lp.topMargin = dp(8);
            card.addView(row, lp);
            add(card, 10);
        }
        button(mode == CLASS ? "Готово" : "Дальше", true, v -> next());
        if (!split.isEmpty() && mode != CLASS) skip("Выберу потом");
    }

    private void pickColor() {
        title("Выбери цвет", "Им станут приложение, виджет и уведомление. Светлая или тёмная тема как в телефоне.");
        LinearLayout dots = row();
        for (int i = 0; i < Look.COLORS.length; i++) {
            final int n = i;
            boolean on = look.custom == null && look.color == i;
            ImageView d = icon(R.drawable.ic_check, 0xFFFFFFFF);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Look.NOTE[i]);
            d.setBackground(g);
            d.setPadding(dp(13), dp(13), dp(13), dp(13));
            d.setImageAlpha(on ? 255 : 0);
            d.setContentDescription(Look.COLORS[i]);
            d.setSelected(on);
            d.setOnClickListener(v -> {
                if (look.custom == null && look.color == n) return;
                Motion.tick(v);
                Store.setLook(this, look.mode, n);
                recolor();
            });
            Motion.press(d, 0.8f);
            dots.addView(d, dp(52), dp(52));
            if (i + 1 < Look.COLORS.length) dots.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        }
        add(dots, 10);
        sample(22);
        button("Дальше", true, v -> next());
    }

    /** Старые цвета плавно растворяются в новых. */
    private void recolor() {
        View old = stage.getChildAt(stage.getChildCount() - 1);
        colors();
        paintWindow();
        bar.setBackground(shape(c(Theme.ACCENT), 3));
        LinearLayout keep = (LinearLayout) old;
        stage.removeView(old);
        show(at, 0);
        for (int i = 0; i < page.getChildCount(); i++) { View v = page.getChildAt(i); v.animate().cancel(); v.setAlpha(1); v.setTranslationY(0); }
        stage.addView(keep, FILL, FILL);
        keep.setEnabled(false);
        keep.animate().alpha(0).setDuration(Motion.on() ? 320 : 0).withEndAction(() -> stage.removeView(keep));
        Updater.update(this);
    }

    /** Настоящий текущий урок выбранного класса. */
    private void sample(int top) {
        Timetable.State st = Store.load(this).at(LocalDateTime.now());
        LinearLayout card = column();
        card.setBackground(shape(c(Theme.ACCENT), 6));
        card.setPadding(dp(20), dp(16), dp(20), dp(18));
        int on = ink(Theme.ON_ACCENT, Theme.ACCENT);
        LinearLayout r = row();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
        lp.rightMargin = dp(7);
        r.addView(icon(Icons.now(st), on), lp);
        r.addView(text(st.label, 14, on, false));
        card.addView(r);
        card.addView(text(st.title, 23, on, true));
        String more = st.detail.isEmpty() ? st.next : st.detail;
        if (!more.isEmpty()) card.addView(text(more, 16, on, false));
        add(card, top);
    }

    private boolean notifyOk() { return getSystemService(android.app.NotificationManager.class).areNotificationsEnabled(); }
    private boolean batteryOk() { return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()); }
    private boolean hasWidget() { return AppWidgetManager.getInstance(this).getAppWidgetIds(new ComponentName(this, ScheduleWidget.class)).length > 0; }

    private void allow() {
        boolean all = notifyOk() && batteryOk();
        title("Чтобы урок не пропадал", all ? "Оба разрешения уже включены." : "Телефон спросит разрешения. Без них урок не появится на экране блокировки или сменится с опозданием.");
        item(notifyOk() ? R.drawable.ic_check : R.drawable.ic_bell_line, "Уведомления", notifyOk() ? "Включены" : "Показывать урок и таймер", 14);
        item(batteryOk() ? R.drawable.ic_check : R.drawable.ic_battery_charging, "Работа в фоне", batteryOk() ? "Разрешена" : "Менять урок точно по звонку", 12);
        button(all ? "Дальше" : "Разрешить", true, v -> { if (all) next(); else askNotify(); });
        if (!all) skip("Не сейчас");
    }

    private void askNotify() {
        if (!notifyOk() && Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        else askBattery();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { askBattery(); }

    private void askBattery() {
        if (batteryOk()) { next(); return; }
        try {
            startActivityForResult(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())), 2);
        } catch (android.content.ActivityNotFoundException e) {
            next();
        }
    }

    @Override protected void onActivityResult(int r, int result, Intent data) {
        super.onActivityResult(r, result, data);
        if (r == 2 && steps.get(at) == ALLOW) handler.post(this::next);
    }

    private void widget() {
        title(hasWidget() ? "Виджет уже стоит" : "Поставим виджет?", "Текущий урок будет прямо на главном экране телефона.");
        sample(14);
        AppWidgetManager wm = AppWidgetManager.getInstance(this);
        if (hasWidget() || !wm.isRequestPinAppWidgetSupported()) {
            if (!hasWidget()) add(text("Зажми пустое место на главном экране, выбери «Виджеты» и найди «Расписание».", 16, ink(Theme.MUTED, Theme.BG), false), 16);
            button("Дальше", true, v -> next());
            return;
        }
        button("Поставить виджет", true, v -> {
            wm.requestPinAppWidget(new ComponentName(this, ScheduleWidget.class), null, null);
            handler.postDelayed(this::next, 500);
        });
        skip("Не сейчас");
    }

    private void ready() {
        FrameLayout box = new FrameLayout(this);
        box.setClipChildren(false);
        ImageView ok = icon(R.drawable.ic_check, ink(Theme.ON_ACCENT, Theme.ACCENT));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c(Theme.ACCENT));
        ok.setBackground(g);
        ok.setPadding(dp(28), dp(28), dp(28), dp(28));
        if (Motion.on()) {
            ok.setScaleX(0);
            ok.setScaleY(0);
            ok.animate().scaleX(1).scaleY(1).setStartDelay(200).setDuration(800).setInterpolator(Motion.BOUNCE);
            handler.postDelayed(() -> Motion.tick(ok), 350);
        }
        box.addView(ok, new FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, dp(230));
        page.addView(box, lp);
        TextView t = text("Всё готово!", 30, ink(Theme.TEXT, Theme.BG), true), s = text("Удачи на уроках!", 17, ink(Theme.MUTED, Theme.BG), false);
        t.setGravity(Gravity.CENTER);
        s.setGravity(Gravity.CENTER);
        add(t, 0);
        add(s, 8);
        TextView id = text("", 16, ink(Theme.MUTED, Theme.BG), false);
        id.setGravity(Gravity.CENTER);
        add(id, 18);
        Store.setWelcomed(this);                // класс выбран, можно получать номер
        new Thread(() -> {
            Sync.hello(getApplicationContext());
            handler.post(() -> {
                int n = Store.userId(this);
                if (n == 0) return;             // без интернета номер придёт позже
                id.setText("Твой ID: " + n + "\nКакие данные хранятся, написано в настройках");
                id.setAlpha(0);
                id.animate().setStartDelay(0).alpha(1).setDuration(400);
            });
        }).start();
        button("Открыть расписание", true, v -> next());
    }

    // ---------- детали ----------

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private static int mix(int a, int b, float k) {
        int out = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) out |= Math.round((a >> s & 255) * (1 - k) + (b >> s & 255) * k) << s;
        return out;
    }

    private ImageView icon(int res, int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
        return v;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void add(View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
        lp.topMargin = dp(top);
        page.addView(v, lp);
    }

    private void title(String t, String sub) {
        TextView h = text(t, 30, ink(Theme.TEXT, Theme.BG), true);
        h.setLineSpacing(0, 0.98f);
        add(h, 0);
        add(text(sub, 17, ink(Theme.MUTED, Theme.BG), false), 8);
        page.addView(new View(this), FILL, dp(12));
    }

    private void label(String s, int top) { add(text(s, 15, ink(Theme.MUTED, Theme.BG), true), top); }

    private void item(int res, String t, String sub, int top) {
        LinearLayout r = row();
        int a = ink(Theme.ACCENT, Theme.BG);
        ImageView i = icon(res, a);
        i.setBackground(shape(a & 0xFFFFFF | 0x22000000, 6));
        i.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
        lp.rightMargin = dp(14);
        r.addView(i, lp);
        LinearLayout w = column();
        w.addView(text(t, 17, ink(Theme.TEXT, Theme.BG), true));
        w.addView(text(sub, 15, ink(Theme.MUTED, Theme.BG), false));
        r.addView(w, new LinearLayout.LayoutParams(0, WRAP, 1));
        add(r, top);
    }

    private TextView button(String s, boolean on, View.OnClickListener click) {
        TextView b = text(s, 17, ink(Theme.ON_ACCENT, Theme.ACCENT), true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(c(Theme.ACCENT), 6), null));
        b.setOnClickListener(click);
        Motion.press(b, 0.96f);
        enable(b, on);
        foot.addView(b, FILL, dp(56));
        return b;
    }

    private static void enable(TextView b, boolean on) { b.setEnabled(on); b.animate().alpha(on ? 1 : 0.35f).setDuration(180); }

    private void skip(String s) {
        TextView b = text(s, 16, ink(Theme.MUTED, Theme.BG), false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(v -> next());
        foot.addView(b, FILL, dp(48));
    }

    private interface Pick { void at(int n); }

    private View chips(List<Object> names, int on, Pick pick) { return chips(names, on, 4, Theme.CARD, pick); }

    /** Плитки выбора: появляются пружинкой, выбранная заливается цветом. */
    private View chips(List<Object> names, int on, int columns, int back, Pick pick) {
        LinearLayout all = column();
        all.setClipChildren(false);
        List<TextView> views = new ArrayList<>();
        LinearLayout r = null;
        for (int i = 0; i < (names.size() + columns - 1) / columns * columns; i++) {
            if (i % columns == 0) {
                r = row();
                r.setClipChildren(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
                if (i > 0) lp.topMargin = dp(10);
                all.addView(r, lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(back == Theme.CARD ? 54 : 48), 1);
            if (i % columns > 0) lp.leftMargin = dp(10);
            if (i >= names.size()) { r.addView(new View(this), lp); continue; }
            final int n = i;
            TextView t = text(String.valueOf(names.get(i)), 18, 0, true);
            t.setGravity(Gravity.CENTER);
            paint(t, i == on, back);
            t.setOnClickListener(v -> {
                for (TextView x : views) paint(x, x == v, back);
                Motion.tick(v);
                pick.at(n);
            });
            Motion.press(t, 0.88f);
            if (Motion.on()) {
                t.setScaleX(0.5f);
                t.setScaleY(0.5f);
                t.setAlpha(0);
                t.animate().scaleX(1).scaleY(1).alpha(1).setStartDelay(i * 35L).setDuration(560).setInterpolator(Motion.BOUNCE).withEndAction(() -> t.animate().setStartDelay(0));
            }
            views.add(t);
            r.addView(t, lp);
        }
        return all;
    }

    private void paint(TextView t, boolean on, int back) {
        t.setSelected(on);
        t.setTextColor(on ? ink(Theme.ON_ACCENT, Theme.ACCENT) : ink(Theme.TEXT, back));
        t.setBackground(shape(c(on ? Theme.ACCENT : back), 6));
    }
}
