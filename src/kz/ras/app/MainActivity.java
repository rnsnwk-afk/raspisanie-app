package kz.ras.app;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity implements Motion.Host {
    private static final String[] SHORT = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб"};
    private static final String[] LONG = {"Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота"};
    private static final int FILL = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final int HOME = 0, SETTINGS = 1, EDIT = 2, GROUPS = 3, HOLIDAYS = 4, LOOK = 5, THEME = 6, PREMIUM = 7, PHOTO = 8, FONTS = 9;
    private static final int PICK_PHOTO = 10, PICK_FONT = 11;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Look look;
    private View appShade;                      // слой поверх фото в самом приложении
    private Extras extras;
    private Typeface face;
    private int[] colors;                       // цвета текущего оформления
    private int[] draft;                        // тема в редакторе
    private String draftName = "";
    private int draftIndex = -1;                // какую тему правим, -1 новая
    private boolean draftChanged;
    private Timetable table;
    private Timetable.State state;
    private LinearLayout page;
    private Motion.Rolling timer;
    private ScrollView scroll;
    private Motion.Stage stage;
    private LinearLayout into;                  // куда add() кладёт блоки: обычно сама страница
    private final int[] scrolled = new int[10]; // где остановились на каждом экране
    private boolean fresh;                      // первый показ: блоки въезжают по очереди
    private static Bitmap shot;                 // снимок экрана для плавной смены темы
    private int day;
    private int screen = HOME, parent = HOME;   // parent: куда вернёт «Назад»

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        look = new Look(base);
        android.content.res.Configuration o = look.override(base);
        if (o != null) applyOverrideConfiguration(o);
    }

    private int tint(int id) {
        if (colors == null) colors = look.colors(this);
        return colors[id == R.color.bg ? Theme.BG : id == R.color.card ? Theme.CARD : id == R.color.text ? Theme.TEXT : id == R.color.muted ? Theme.MUTED
                : id == R.color.line ? Theme.LINE : id == R.color.accent ? Theme.ACCENT : id == R.color.on_accent ? Theme.ON_ACCENT : Theme.MARK];
    }

    /** Для текста прямо на фоне экрана, не на карточке. */
    private TextView onBg(TextView t) {
        t.setTextColor(Theme.readable(t.getCurrentTextColor(), tint(R.color.bg)));
        if (extras.appPhoto) t.setShadowLayer(dp(4), 0, 0, tint(R.color.bg));
        return t;
    }

    private View withPhoto(View content) {
        Bitmap b = extras.appPhoto ? Extras.appBitmap(this) : null;
        if (b == null) return content;
        FrameLayout all = new FrameLayout(this);
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setImageBitmap(b);
        View shade = new View(this);
        shade.setBackgroundColor(tint(R.color.bg) & 0xFFFFFF | extras.dim * 255 / 100 << 24);
        all.addView(photo, FILL, FILL);
        appShade = shade;
        all.addView(shade, FILL, FILL);
        all.addView(content, FILL, FILL);
        return all;
    }

    @Override protected void onCreate(Bundle b) {
        if (Look.STYLE[look.color] != 0) getTheme().applyStyle(Look.STYLE[look.color], true);
        super.onCreate(b);
        if (!Store.welcomed(this)) {
            startActivity(new Intent(this, Welcome.class));
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        extras = new Extras(this);
        face = Extras.typeface(this, extras.font);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(tint(R.color.bg)));
        getWindow().setStatusBarColor(tint(R.color.bg));
        getWindow().setNavigationBarColor(tint(R.color.bg));
        int today = Timetable.dayIndex(LocalDate.now());
        day = b != null ? b.getInt("day") : today < Timetable.DAYS ? today : 0;
        if (b != null) { screen = b.getInt("screen"); parent = b.getInt("parent");
            draft = b.getIntArray("draft"); draftName = b.getString("draftName", ""); draftIndex = b.getInt("draftIndex"); draftChanged = b.getBoolean("draftChanged");
            if (screen == THEME && draft == null) screen = LOOK;
        }
        fresh = b == null;
        stage = new Motion.Stage(this, this);
        scroll = newPage();
        stage.addView(scroll, FILL, FILL);
        setContentView(withPhoto(stage));
        if (b != null) restoreScroll(b.getInt("scrollY"));
        fadeOldLook();
        if (b == null && !canNotify()) requestNotify();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("day", day); b.putInt("screen", screen); b.putInt("parent", parent); b.putInt("scrollY", scroll.getScrollY());
        b.putIntArray("draft", draft); b.putString("draftName", draftName); b.putInt("draftIndex", draftIndex); b.putBoolean("draftChanged", draftChanged);
    }
    @Override public void onBackPressed() { if (screen == HOME) super.onBackPressed(); else if (screen == THEME) leaveEditor(); else go(backTarget()); }

    @Override protected void onResume() { super.onResume();
        Look now = new Look(this);              // цвет могли поменять на начальных экранах
        if (now.color != look.color || now.mode != look.mode || !java.util.Arrays.equals(now.custom, look.custom)) { handler.post(this::recreate); }
        table = Store.load(this); changed(); handler.post(tick);
        if (fresh) { fresh = false; Motion.rise(page, dp(28)); }
        Sync.onChange = () -> { table = Store.load(this); changed(); };
        Sync.schedule(this);
        Push.subscribe(this);
        Sync.maybe(this, Sync.HOUR / 6);
    }
    @Override protected void onPause() { super.onPause(); Sync.onChange = null; handler.removeCallbacks(tick); }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { if (table != null) changed(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            LocalDateTime now = LocalDateTime.now();
            if (!now.isBefore(state.wake)) {
                changed();
                if (screen == HOME && nowView != null && Motion.on()) {   // звонок: карточка мягко подпрыгивает
                    nowView.setScaleX(0.94f);
                    nowView.setScaleY(0.94f);
                    nowView.animate().setStartDelay(0).scaleX(1).scaleY(1).setDuration(650).setInterpolator(Motion.BOUNCE);
                }
            }
            showTimer(now);
            handler.postDelayed(this, 1000 - System.currentTimeMillis() % 1000);
        }
    };

    private void showTimer(LocalDateTime now) {
        if (timer == null || state.target == null) return;
        long s = Math.max(0, (Duration.between(now, state.target).toMillis() + 999) / 1000);
        timer.setText(s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60));
    }

    private void changed() {
        state = table.at(LocalDateTime.now());
        Updater.update(this);
        render();
    }

    private void saved() { Store.save(this, table); changed(); }

    // ---------- экран ----------

    private static int parentOf(int to, int from) {
        return to <= SETTINGS || to == GROUPS && from == HOME ? HOME : to == PHOTO || to == FONTS ? PREMIUM : to == THEME ? LOOK : SETTINGS;
    }

    private static int depth(int s) { return s == HOME ? 0 : s == SETTINGS ? 1 : s == PHOTO || s == FONTS || s == THEME ? 3 : 2; }

    private int backTarget() { return screen == SETTINGS ? HOME : screen == THEME ? LOOK : parent; }

    private ScrollView newPage() {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        if (!extras.appPhoto) s.setBackgroundColor(tint(R.color.bg));
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(32));
        page.setClipToPadding(false);
        page.setClipChildren(false);
        s.addView(page);
        return s;
    }

    private void restoreScroll(int y) {
        ScrollView s = scroll;
        if (y > 0) s.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (s.getViewTreeObserver().isAlive()) s.getViewTreeObserver().removeOnPreDrawListener(this);
                s.scrollTo(0, y);
                return true;
            }
        });
    }

    // ---------- переходы между экранами ----------

    private View upper, lower;                  // верхний экран ездит, нижний чуть сдвигается следом
    private ValueAnimator moving;
    private int fromScreen, fromParent;

    private void go(int to) {
        if (moving != null) moving.end();
        if (to == screen) { render(); return; }
        boolean back = depth(to) < depth(screen);
        ScrollView old = scroll;
        scrolled[screen] = old.getScrollY();
        parent = parentOf(to, screen);
        screen = to;
        scroll = newPage();
        stage.addView(scroll, back ? 0 : stage.getChildCount(), new FrameLayout.LayoutParams(FILL, FILL));
        render();
        if (back) restoreScroll(scrolled[to]);
        upper = back ? old : scroll;
        lower = back ? scroll : old;
        slide(back ? 0 : width(), back ? width() : 0, () -> stage.removeView(old));
    }

    private int width() { return Math.max(1, stage.getWidth()); }

    /** x: насколько верхний экран сдвинут вправо. */
    private void place(float x) {
        float k = Math.max(0, Math.min(1, x / width()));
        upper.setTranslationX(x);
        lower.setTranslationX(-0.28f * width() * (1 - k));
        if (extras.appPhoto) {                  // страницы прозрачные, поэтому ещё и растворяются
            upper.setAlpha(1 - k);
            lower.setAlpha(k);
        } else {
            upper.setElevation(dp(14));
            lower.setForeground(new android.graphics.drawable.ColorDrawable(Math.round(46 * (1 - k)) << 24));
        }
    }

    private void slide(float from, float to, Runnable after) {
        place(from);
        stage.busy = true;
        moving = ValueAnimator.ofFloat(from, to).setDuration(Motion.on() ? 430 : 0);
        moving.setInterpolator(Motion.SOFT);
        moving.addUpdateListener(a -> place((float) a.getAnimatedValue()));
        moving.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                moving = null;
                stage.busy = false;
                after.run();
                for (View v : new View[]{upper, lower}) {
                    v.setTranslationX(0);
                    v.setAlpha(1);
                    v.setElevation(0);
                    v.setForeground(null);
                }
            }
        });
        moving.start();
    }

    @Override public boolean canBack() { return screen != HOME && moving == null && !(screen == THEME && draftChanged); }
    @Override public boolean canSwipeDay() { return screen == HOME && moving == null; }

    /** Палец потянул экран вправо: под ним появляется предыдущий. */
    @Override public void backStart() {
        fromScreen = screen;
        fromParent = parent;
        upper = scroll;
        int to = backTarget();
        parent = parentOf(to, screen);
        screen = to;
        scroll = newPage();
        lower = scroll;
        stage.addView(lower, 0, new FrameLayout.LayoutParams(FILL, FILL));
        render();
        restoreScroll(scrolled[to]);
        place(0);
    }

    @Override public void backMove(float dx) { place(dx); }

    @Override public void backEnd(boolean leave) {
        View top = upper, under = lower;
        slide(top.getTranslationX(), leave ? width() : 0, () -> {
            if (leave) {
                stage.removeView(top);
                if (fromScreen == THEME) draft = null;
                return;
            }
            stage.removeView(under);
            scroll = (ScrollView) top;
            page = into = (LinearLayout) scroll.getChildAt(0);
            screen = fromScreen;
            parent = fromParent;
            timer = null;
            render();                           // на случай, если за это время что-то изменилось
        });
        if (leave) Motion.tick(stage);
    }

    /** Смена темы, фото и шрифта: старый вид плавно растворяется в новом. */
    private void refresh() {
        View d = getWindow().getDecorView();
        if (!Motion.on() || d.getWidth() == 0 || !d.isAttachedToWindow()) { recreate(); return; }
        Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(getWindow(), b, ok -> {
                if (ok == android.view.PixelCopy.SUCCESS) shot = b;
                if (!isDestroyed()) recreate();
            }, handler);
        } catch (IllegalArgumentException e) {
            recreate();
        }
    }

    private void fadeOldLook() {
        Bitmap b = shot;
        shot = null;
        if (b == null) return;
        ViewGroup d = (ViewGroup) getWindow().getDecorView();
        ImageView v = new ImageView(this);
        v.setImageBitmap(b);
        v.setScaleType(ImageView.ScaleType.FIT_XY);
        d.addView(v, new ViewGroup.LayoutParams(FILL, FILL));
        v.animate().alpha(0).setStartDelay(60).setDuration(420).withEndAction(() -> d.removeView(v));
    }

    private void render() {
        if (dayMotion != null) dayMotion.end();
        page.removeAllViews();
        into = page;
        timer = null;
        nowView = null;
        if (screen == HOME) {
            homeHeader();
            nowCard();
            notice();
            dayTabs();
            untilHolidays();
            setup();
        } else if (screen == SETTINGS) {
            header("Настройки");
            settings();
        } else if (screen == GROUPS) {
            header("Мои кабинеты");
            groupList();
        } else if (screen == PREMIUM) {
            header("Premium");
            premium();
        } else if (screen == PHOTO) {
            header("Фото");
            photoScreen();
        } else if (screen == FONTS) {
            header("Шрифт");
            fontList();
        } else if (screen == THEME) {
            header(draftName);
            editor();
        } else if (screen == LOOK) {
            header("Оформление");
            lookList();
        } else if (screen == HOLIDAYS) {
            header("Каникулы и праздники");
            holidayList();
        } else {
            header("Изменить расписание");
            dayTabs();
        }
        showTimer(LocalDateTime.now());
    }

    private View button(int res, String name, View.OnClickListener click) {
        ImageView v = icon(res, Theme.readable(tint(R.color.text), tint(R.color.bg)));
        v.setPadding(dp(12), dp(12), dp(12), dp(12));
        v.setContentDescription(name);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(tint(R.color.line)), null, null));
        v.setOnClickListener(click);
        Motion.press(v, 0.8f);
        return v;
    }

    private void homeHeader() {
        LinearLayout r = row();
        r.addView(onBg(text("Расписание", 22, R.color.text, true)), new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(button(R.drawable.ic_settings, "Настройки", v -> go(SETTINGS)), new LinearLayout.LayoutParams(dp(48), dp(48)));
        add(r, 0);
    }

    private void header(String title) {
        LinearLayout r = row();
        r.addView(button(R.drawable.ic_arrow_left, "Назад", v -> onBackPressed()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        r.addView(onBg(text(title, 22, R.color.text, true)));
        add(r, 0);
    }

    private void nowCard() {
        LinearLayout card = card(R.color.accent);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout top = row();
        LinearLayout left = column();
        LinearLayout what = row();
        LinearLayout.LayoutParams small18 = new LinearLayout.LayoutParams(dp(18), dp(18));
        small18.rightMargin = dp(7);
        what.addView(icon(Icons.now(state), Theme.readable(tint(R.color.on_accent), tint(R.color.accent))), small18);
        what.addView(text(state.label, 14, R.color.on_accent, false));
        left.addView(what);
        left.addView(text(state.title, 24, R.color.on_accent, true));
        if (!state.detail.isEmpty()) left.addView(text(state.detail, 17, R.color.on_accent, false));
        top.addView(left, new LinearLayout.LayoutParams(0, WRAP, 1));
        timer = null;
        if (state.target != null) {
            LinearLayout right = column();
            right.setGravity(Gravity.END);
            timer = new Motion.Rolling(this, 34 * Extras.scale(extras.font) * getResources().getDisplayMetrics().scaledDensity,
                    Theme.readable(tint(R.color.on_accent), tint(R.color.accent)), face);
            right.addView(timer, new LinearLayout.LayoutParams(WRAP, WRAP));
            right.addView(text(state.timerLabel, 13, R.color.on_accent, false));
            top.addView(right);
        }
        card.addView(top);
        if (!state.next.isEmpty()) {
            TextView n = text(state.next, 15, R.color.on_accent, false);
            n.setPadding(0, dp(12), 0, 0);
            card.addView(n);
        }
        nowView = card;
        add(card, 4);
    }

    private void notice() {
        String s = Store.school(this).noticeOn(LocalDate.now());
        if (s.isEmpty()) return;
        LinearLayout card = card(R.color.card);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout r = row(), words = column();
        addTile(r, R.drawable.ic_bell, onCard(R.color.pause), 36);
        words.addView(text("Объявление", 13, R.color.pause, true));
        words.addView(text(s, 16, R.color.text, false));
        r.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1));
        card.addView(r);
        add(card, 12);
    }

    private View nowView, pill;
    private LinearLayout dayNames;
    private FrameLayout dayBox;                 // уроки выбранного дня
    private ValueAnimator dayMotion;

    private void dayTabs() {
        FrameLayout bar = new FrameLayout(this);
        LinearLayout backs = row(), names = row();
        dayNames = names;
        View mark = pill = new View(this);
        mark.setBackground(shape(R.color.accent, 6));
        for (int i = 0; i < Timetable.DAYS; i++) {
            final int d = i;
            View back = new View(this);
            back.setBackground(shape(R.color.card, 6));
            TextView t = text(SHORT[i], 15, R.color.text, false);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> pickDay(d));
            Motion.press(t, 0.86f);
            styleDay(t, i == day);
            for (View v : new View[]{back, t}) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
                if (i > 0) lp.leftMargin = dp(6);
                (v == t ? names : backs).addView(v, lp);
            }
        }
        bar.addView(backs, FILL, WRAP);
        bar.addView(mark, new FrameLayout.LayoutParams(0, dp(48)));
        bar.addView(names, FILL, WRAP);
        names.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, or, ob) -> {
            View at = names.getChildAt(day);
            if (at == null || rr - l == or - ol) return;
            mark.post(() -> {
                mark.getLayoutParams().width = at.getWidth();
                mark.requestLayout();
                mark.setTranslationX(at.getLeft());
            });
        });
        add(bar, 16);
        dayBox = new FrameLayout(this);
        dayBox.setClipChildren(false);
        dayBox.addView(dayPage(), new FrameLayout.LayoutParams(FILL, WRAP));
        add(dayBox, 0);
    }

    private void styleDay(TextView t, boolean on) {
        t.setTextColor(Theme.readable(tint(on ? R.color.on_accent : R.color.text), tint(on ? R.color.accent : R.color.card)));
        t.setTypeface(face, on ? Typeface.BOLD : Typeface.NORMAL);
        t.setSelected(on);
    }

    private LinearLayout dayPage() {
        LinearLayout c = column(), was = into;
        c.setClipChildren(false);
        into = c;
        if (screen == HOME) dateLessons();
        else { weekLessons(); bellSettings(); }
        into = was;
        return c;
    }

    /** Метка перелетает на новый день, уроки сменяются в ту же сторону. */
    private void pickDay(int d) {
        if (d == day) return;
        if (dayMotion != null) dayMotion.end();
        int side = d > day ? 1 : -1;
        styleDay((TextView) dayNames.getChildAt(day), false);
        day = d;
        TextView name = (TextView) dayNames.getChildAt(d);
        styleDay(name, true);
        Motion.tick(name);
        pill.animate().translationX(name.getLeft()).setDuration(Motion.on() ? 560 : 0).setInterpolator(Motion.BOUNCE);

        FrameLayout box = dayBox;
        View old = box.getChildAt(0);
        LinearLayout next = dayPage();
        box.addView(next, new FrameLayout.LayoutParams(FILL, WRAP));
        if (!Motion.on()) { box.removeView(old); return; }
        next.measure(View.MeasureSpec.makeMeasureSpec(box.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int h0 = box.getHeight(), h1 = next.getMeasuredHeight();
        float way = box.getWidth() * 0.5f * side;
        next.setAlpha(0);
        next.setTranslationX(way);
        dayMotion = ValueAnimator.ofFloat(0, 1).setDuration(430);
        dayMotion.setInterpolator(Motion.SOFT);
        dayMotion.addUpdateListener(a -> {
            float k = (float) a.getAnimatedValue();
            old.setTranslationX(-way * k);
            old.setAlpha(Math.max(0, 1 - 1.8f * k));
            next.setTranslationX(way * (1 - k));
            next.setAlpha(k);
            box.getLayoutParams().height = Math.round(h0 + (h1 - h0) * k);
            box.requestLayout();
        });
        dayMotion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                dayMotion = null;
                box.removeView(old);
                next.setTranslationX(0);
                next.setAlpha(1);
                box.getLayoutParams().height = WRAP;
                box.requestLayout();
            }
        });
        dayMotion.start();
    }

    @Override public void swipeDay(int step) {
        int d = day + step;
        if (d >= 0 && d < Timetable.DAYS) { pickDay(d); return; }
        if (!Motion.on()) return;               // дальше дней нет: список упруго качнётся
        dayBox.setTranslationX(-step * dp(22));
        dayBox.animate().setStartDelay(0).translationX(0).setDuration(560).setInterpolator(Motion.BOUNCE);
    }

    /** Ближайшая дата выбранного дня недели, считая сегодня. */
    private LocalDate date() {
        LocalDate now = LocalDate.now();
        return now.plusDays((day - Timetable.dayIndex(now) + 7) % 7);
    }

    /** Главный экран: уроки на конкретную дату, с заменами. */
    private void dateLessons() {
        LocalDate date = date();
        boolean today = date.equals(LocalDate.now());
        TextView head = text(LONG[day] + ", " + Timetable.dateText(date) + (today ? ", сегодня" : ""), 14, R.color.muted, false);
        onBg(head).setPadding(dp(4), 0, 0, 0);
        add(head, 14);
        LinearLayout card = card(R.color.card);
        List<String[]> ls = table.lessonsOn(date);
        if (ls.isEmpty()) {
            TextView none = text(table.holiday(date) != null ? table.holiday(date) : "Уроков нет", 16, R.color.muted, false);
            none.setGravity(Gravity.CENTER);
            none.setMinHeight(dp(96));
            card.addView(none);
            add(card, 8);
            return;
        }
        List<int[]> bells = Timetable.parseBells(table.bells[table.types[day]]);
        int shift = table.types[day] == Timetable.CLASS_HOUR ? 1 : 0;
        int cur = today && state.current != null ? state.current.num : -1;
        if (shift == 1 && bells.get(0) != Timetable.NO_TIME && !table.slots(date).isEmpty()) lesson(card, "", "Классный час", "", bells.get(0), "", cur == 0, null);
        for (int i = 0; i < ls.size(); i++) {
            final int index = i;
            String[] l = ls.get(i);
            boolean changed = table.isChanged(date, i), off = l[0].isEmpty();
            String name = !off ? l[0] : changed && !table.usual(day, i)[0].isEmpty() ? table.usual(day, i)[0] : "Нет урока";
            TextView t = lesson(card, String.valueOf(i + 1), name, l[1], i + shift < bells.size() ? bells.get(i + shift) : null,
                    !changed ? "" : off ? " · урока не будет" : " · замена", cur == i + 1, v -> editChange(date, index));
            if (off) {
                t.setTextColor(tint(R.color.muted));
                if (changed) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            }
        }
        add(card, 8);
    }

    /** Правка постоянного расписания. */
    private void weekLessons() {
        LinearLayout card = card(R.color.card);
        List<String[]> ls = table.lessons(day);
        List<int[]> bells = Timetable.parseBells(table.bells[table.types[day]]);
        int shift = table.types[day] == Timetable.CLASS_HOUR ? 1 : 0;
        int max = bells.size() - shift;
        for (int i = 0; i < Math.max(ls.size(), Math.min(ls.size() + 1, max)); i++) {
            final int index = i;
            boolean add = i >= ls.size(), empty = add || ls.get(i)[0].isEmpty();
            TextView t = lesson(card, String.valueOf(i + 1), add ? "Добавить урок" : empty ? "Нет урока" : ls.get(i)[0],
                    empty ? "" : ls.get(i)[1], i < max ? bells.get(i + shift) : null, "", false, v -> editLesson(index));
            if (empty) t.setTextColor(tint(R.color.muted));
        }
        add(card, 12);
    }

    private TextView lesson(LinearLayout card, String num, String subject, String room, int[] time, String mark, boolean current, View.OnClickListener click) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(58));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView n = text(num, 16, current ? R.color.accent : R.color.muted, current);
        r.addView(n, new LinearLayout.LayoutParams(dp(24), WRAP));
        addTile(r, subject.equals("Добавить урок") ? R.drawable.ic_plus : Icons.subject(subject), onCard(current ? R.color.accent : R.color.muted), 34);
        LinearLayout mid = column();
        TextView name = text(subject, 17, current ? R.color.accent : R.color.text, current);
        mid.addView(name);
        mid.addView(text((time == null ? "нет времени звонка" : Timetable.hm(time[0]) + "–" + Timetable.hm(time[1])) + mark, 13,
                mark.isEmpty() ? R.color.muted : R.color.pause, false));
        r.addView(mid, new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(text(room, 17, current ? R.color.accent : R.color.text, true));
        if (click != null) clickable(r, click);
        card.addView(r);
        return name;
    }

    /** Только то, что ещё не включено. Когда всё готово, карточки нет. */
    private void setup() {
        LinearLayout card = card(R.color.card);
        School school = Store.school(this);
        if (school.appCode > Sync.myCode(this))
            item(R.drawable.ic_download, card, "Обновить приложение", "Версия " + school.appName + ". Скачай и установи поверх", v -> updateApp(school));
        if (!table.groupsChosen())
            item(R.drawable.ic_door_open, card, "Выбрать свои кабинеты", "Для уроков, где класс делится на группы", v -> go(GROUPS));
        if (Store.notifyOn(this) && !canNotify())
            item(R.drawable.ic_bell_line, card, "Включить уведомления", "Урок и таймер на экране блокировки", v -> notificationSettings());
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            item(R.drawable.ic_battery_charging, card, "Разрешить работу в фоне", "Чтобы урок менялся точно по звонку", v ->
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        if (AppWidgetManager.getInstance(this).getAppWidgetIds(new ComponentName(this, ScheduleWidget.class)).length == 0)
            item(R.drawable.ic_layout_grid, card, "Поставить виджет", "На главный экран", v -> pinWidget());
        if (card.getChildCount() > 0) add(card, 12);
    }

    /** Заголовок раздела и новая карточка под ним. */
    private LinearLayout section(String title) {
        TextView t = onBg(text(title, 14, R.color.muted, true));
        t.setPadding(dp(4), 0, 0, 0);
        add(t, 20);
        LinearLayout card = card(R.color.card);
        add(card, 6);
        return card;
    }

    private void settings() {
        LinearLayout look1 = section("Вид");
        item(R.drawable.ic_palette, look1, "Оформление", look.custom != null ? "Своя тема" : Look.MODES[look.mode] + ", " + Look.COLORS[look.color].toLowerCase(), v -> go(LOOK));
        item(R.drawable.ic_crown, look1, "Premium", extras.active ? "Своя тема, фото, шрифт, напоминания" : "Своя тема, фото в уведомлении, вибрация на уроках", v -> go(PREMIUM));

        LinearLayout lessons = section("Расписание");
        if (!table.splitLessons().isEmpty())
            item(R.drawable.ic_door_open, lessons, "Мои кабинеты", "Для уроков, где класс делится на группы", v -> go(GROUPS));
        item(R.drawable.ic_calendar_days, lessons, "Каникулы и праздники", "Уже внесены, менять не обязательно", v -> go(HOLIDAYS));
        item(R.drawable.ic_pencil, lessons, "Изменить расписание", "Насовсем. Замену на один день ставь на главном экране", v -> go(EDIT));

        LinearLayout notes = section("Уведомление");
        toggle(R.drawable.ic_bell_line, notes, "Показывать во время уроков", "В шторке и на экране блокировки", Store.notifyOn(this), on -> {
            Store.setNotify(this, on);
            if (on && !canNotify()) requestNotify();
            changed();
        });
        item(R.drawable.ic_eye_off, notes, "Не видно урок на блокировке", "Разреши показывать содержимое уведомлений", v -> notificationSettings());
        item(R.drawable.ic_circle_alert, notes, "Уведомление не приходит", "Разреши автозапуск и работу в фоне в разделе про батарею", v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));

        LinearLayout app1 = section("Приложение");
        item(R.drawable.ic_message_circle, app1, "Поддержка", "Вопрос, ошибка или идея. Telegram @" + Store.school(this).telegram(), v ->
                telegram("Привет! Пишу по приложению «Расписание».\n" + (Store.userId(this) > 0 ? "ID " + Store.userId(this) + ", " : "") + "версия " + Sync.myName(this)
                        + ", " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE + "\n\n"));
        int id = Store.userId(this);
        item(R.drawable.ic_tag, app1, id == 0 ? "Твой ID" : "Твой ID: " + id, id == 0 ? "Появится после проверки обновлений" : "Нажми, чтобы узнать подробнее", id == 0 ? null : v ->
                new AlertDialog.Builder(this).setTitle("ID " + id).setMessage("Это твой номер в приложении. Назови его, если что-то не работает.")
                        .setPositiveButton("Понятно", null).setNeutralButton("Скопировать", (d, w) -> {
                            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("ID", String.valueOf(id)));
                            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show();
                        }).show());
        item(R.drawable.ic_shield, app1, "Какие данные хранятся", "И как их удалить", v -> privacy());
        if (Store.grades(this).size() > 1)
            item(R.drawable.ic_users, app1, "Сменить класс", "Сейчас " + className(), v -> startActivity(new Intent(this, Welcome.class).putExtra(Welcome.MODE, Welcome.CLASS)));
        item(R.drawable.ic_graduation_cap, app1, "Начальные экраны", "Посмотреть ещё раз", v -> startActivity(new Intent(this, Welcome.class).putExtra(Welcome.MODE, Welcome.REPLAY)));
        long synced = Store.synced(this);
        LinearLayout check = item(R.drawable.ic_refresh_cw, app1, "Проверить обновления", "Версия " + Sync.myName(this) + (synced == 0 ? ", ещё не проверялось" : ", проверено " + checked(synced)), v -> {
            Toast.makeText(this, "Проверяю…", Toast.LENGTH_SHORT).show();
            Sync.run(this, ok -> {
                if (isDestroyed()) return;
                boolean app = Store.school(this).appCode > Sync.myCode(this);
                Toast.makeText(this, !ok ? "Не получилось. Проверь интернет" : app ? "Есть новая версия приложения" : "Расписание актуальное", Toast.LENGTH_LONG).show();
                if (ok && app) go(HOME); else render();
            });
        });
        check.setOnLongClickListener(v -> { testReport(); return true; });
    }

    /** Тот же текст, что на странице privacy.html. */
    private void privacy() {
        try (java.io.InputStream in = getAssets().open("privacy.txt"); java.util.Scanner all = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A")) {
            new AlertDialog.Builder(this).setTitle("Какие данные хранятся").setMessage(all.next().trim()).setPositiveButton("Понятно", null).show();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Долгое нажатие на «Проверить обновления»: доходят ли отчёты об ошибках. Само приложение при этом не падает. */
    private void testReport() {
        Toast.makeText(this, "Отправляю проверочный отчёт…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            try {
                Crash.save(this, new IllegalStateException("Проверка отчётов, это не ошибка"));
                ok = Crash.send(this);
            } catch (java.io.IOException | org.json.JSONException e) {
                android.util.Log.w("Raspisanie", "report", e);
            }
            String s = ok ? "Отчёт дошёл до сервера" : "Не дошёл. Отправится сам, когда будет связь";
            handler.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show());
        }).start();
    }

    /** Открывает чат с готовым текстом, отправляет его сам человек. */
    private void telegram(String text) {
        String name = Store.school(this).telegram();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/" + name + "?text=" + Uri.encode(text))));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "Найди в Telegram: @" + name, Toast.LENGTH_LONG).show();
        }
    }

    private void lookList() {
        LinearLayout modes = card(R.color.card);
        for (int i = 0; i < Look.MODES.length; i++) {
            final int m = i;
            choice(modes, Look.MODES[i], null, look.custom == null && i == look.mode, v -> setLook(m, look.color));
        }
        add(modes, 12);
        LinearLayout colors = card(R.color.card);
        for (int i = 0; i < Look.COLORS.length; i++) {
            final int n = i;
            choice(colors, Look.COLORS[i], dot(getResources().getColor(Look.ACCENT[i], getTheme())), look.custom == null && i == look.color, v -> setLook(look.mode, n));
        }
        add(colors, 12);

        LinearLayout own = card(R.color.card);
        List<String[]> themes = Store.themes(this);
        String active = Store.custom(this);
        for (int i = 0; i < themes.size(); i++) {
            final int n = i;
            String[] t = themes.get(i);
            choice(own, t[0], dot(Theme.decode(t[1])[Theme.ACCENT]), look.custom != null && t[1].equals(active), v -> themeMenu(n));
        }
        if (extras.active) {
            item(R.drawable.ic_plus, own, "Создать свою тему", "Начнём с цветов, которые стоят сейчас", v ->
                    openEditor(look.colors(this), "Моя тема " + (themes.size() + 1), -1));
            item(R.drawable.ic_key_round, own, "Поставить тему по коду", "Код может прислать одноклассник", v -> enterCode());
        } else item(R.drawable.ic_crown, own, "Своя тема", "Любой цвет каждой детали и темы по коду. Это в Premium", v -> go(PREMIUM));
        add(own, 12);
    }

    private static GradientDrawable dot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(2, 0x66808080);             // чтобы кружок был виден на карточке того же цвета
        return d;
    }

    // ---------- Premium ----------

    private void premium() {
        LinearLayout card = card(R.color.card);
        if (!extras.active) {
            School s = Store.school(this);
            item(R.drawable.ic_palette, card, "Своя тема", "Любой цвет каждой детали, обмен темами по коду", null);
            item(R.drawable.ic_image, card, "Своё фото в уведомлении", "Под таймером и уроком, ещё на виджете и в приложении", null);
            item(R.drawable.ic_moon, card, "Вечером план на завтра", "К какому времени, уроки, кабинеты и замены", null);
            item(R.drawable.ic_alarm_clock, card, "Предупреждение перед уроком", "Вибрация за 1–5 минут до конца перемены, сразу с кабинетом", null);
            item(R.drawable.ic_vibrate, card, "Вибрация вместо звонка на уроках", "На перемене звук вернётся сам", null);
            item(R.drawable.ic_hourglass, card, "Сколько осталось до каникул", "В учебных днях", null);
            item(R.drawable.ic_type, card, "Другие шрифты", "В приложении, уведомлении и на виджете. Семь на выбор или свой файл", null);
            add(card, 12);
            LinearLayout buy = card(R.color.card);
            item(R.drawable.ic_shopping_bag, buy, s.price.isEmpty() ? "Купить" : "Купить за " + s.price,
                    s.contact.isEmpty() ? "Напиши в Telegram @" + s.telegram() + ". Можно договориться и встретиться вживую" : s.contact, v ->
                    telegram("Привет! Хочу купить Premium в приложении «Расписание»." + (Store.userId(this) > 0 ? " Мой ID: " + Store.userId(this) : "")));
            item(R.drawable.ic_ticket, buy, "Ввести код", "Код одноразовый, он закрепится за этим телефоном", v -> enterPremium());
            add(buy, 12);
            return;
        }
        android.content.SharedPreferences p = Store.prefs(this);
        int warn = p.getInt("warn", 0), evening = p.getInt("evening", 0);
        LinearLayout view = section("Вид");
        item(R.drawable.ic_palette, view, "Своя тема", look.custom != null ? "Включена" : "Создать или поставить по коду", v -> go(LOOK));
        item(R.drawable.ic_image, view, "Фото", !extras.hasPhoto ? "Не выбрано" : where(), v -> go(PHOTO));
        item(R.drawable.ic_type, view, "Шрифт", Extras.FONTS[extras.font], v -> go(FONTS));
        LinearLayout help = section("Напоминания и звук");
        item(R.drawable.ic_alarm_clock, help, "Предупреждать перед уроком", warn == 0 ? "Выключено" : "За " + warn + " мин, вибрацией", v ->
                pickNumber("За сколько минут", "warn", new int[]{0, 1, 2, 3, 5}, warn, " мин"));
        item(R.drawable.ic_moon, help, "Вечером план на завтра", evening == 0 ? "Выключено" : "В " + evening + ":00, если завтра есть уроки", v ->
                pickNumber("Во сколько", "evening", new int[]{0, 16, 17, 18, 19, 20, 21}, evening, ":00"));
        toggle(R.drawable.ic_vibrate, help, "Вибрация вместо звонка на уроках", "На перемене звук вернётся сам", p.getBoolean("autoSilent", false), on -> {
            Extras.set(this, "autoSilent", on);
            changed();
        });
    }

    private String where() {
        String s = (extras.notePhoto ? ", в уведомлении" : "") + (extras.widgetPhoto ? ", на виджете" : "") + (extras.appPhoto ? ", в приложении" : "");
        return s.isEmpty() ? "Выбрано, но нигде не показывается" : "Видно" + s.substring(1);
    }

    private void fontList() {
        LinearLayout fonts = card(R.color.card);
        for (int i = 0; i < Extras.FONTS.length; i++) {
            final int n = i;
            boolean own = i == Extras.OWN, ready = !own || Extras.fontFile(this).exists();
            TextView t = choice(fonts, Extras.FONTS[i] + (ready ? "" : " (.ttf или .otf)"), null, i == extras.font, v -> {
                if (n == Extras.OWN) pick("*/*", PICK_FONT);
                else { Extras.set(this, "font", n); refresh(); }
            });
            if (ready) {
                t.setTypeface(Extras.typeface(this, i));
                t.setTextSize(17 * Extras.scale(i));
            }
        }
        add(fonts, 12);
        TextView note = onBg(text("Шрифт меняется в приложении, в уведомлении и на виджете. Таймер в уведомлении и на виджете всегда обычный: его рисует система.", 13, R.color.muted, false));
        note.setPadding(dp(4), 0, dp(4), 0);
        add(note, 8);
    }

    // ---------- фото: ползунки и живой пример ----------

    /** Пример с фото: меняется прямо во время движения ползунка. */
    private final class PhotoSample {
        final ImageView image = new ImageView(MainActivity.this);
        final GradientDrawable shade = new GradientDrawable();
        final FrameLayout view = new FrameLayout(MainActivity.this);
        final int color;
        final float aspect;

        PhotoSample(View content, int slot, int radius, float aspect) {
            color = shown()[slot];
            this.aspect = aspect;
            GradientDrawable clip = new GradientDrawable();
            clip.setCornerRadius(dp(radius));
            view.setBackground(clip);
            view.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            View layer = new View(MainActivity.this);
            layer.setBackground(shade);
            content.setBackground(null);
            view.addView(image, FILL, FILL);
            view.addView(layer, FILL, FILL);
            view.addView(content, FILL, WRAP);
        }

        void photo(Bitmap b, int focus) { image.setImageBitmap(Extras.crop(b, aspect, focus)); }
        void dim(int percent) { shade.setColor(color & 0xFFFFFF | percent * 255 / 100 << 24); }
    }

    private Bitmap small;                       // уменьшенное фото для примера

    private void photoScreen() {
        if (!extras.hasPhoto) {
            LinearLayout card = card(R.color.card);
            item(R.drawable.ic_image, card, "Выбрать фото", "Останется только в этом телефоне", v -> pick("image/*", PICK_PHOTO));
            add(card, 12);
            return;
        }
        if (small == null) {
            Bitmap b = Extras.appBitmap(this);
            if (b == null) { Extras.deletePhoto(this); extras = new Extras(this); photoScreen(); return; }
            float k = Math.min(1f, 1000f / Math.max(b.getWidth(), b.getHeight()));
            small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
        }
        View noteText = notePreview(), widgetText = widgetPreview();
        noteText.setPadding(dp(14), dp(5), dp(14), dp(5));
        PhotoSample note = new PhotoSample(noteText, Theme.N_BG, 6, 640f / 280), widget = new PhotoSample(widgetText, Theme.W_BG, 6, 2);
        sampleTitle("Уведомление", extras.notePhoto);
        add(note.view, 6);
        sampleTitle("Виджет", extras.widgetPhoto);
        add(widget.view, 6);
        note.photo(small, extras.focus);
        widget.photo(small, extras.focus);
        note.dim(extras.dim);
        widget.dim(extras.dim);

        LinearLayout bars = card(R.color.card);
        bars.setPadding(dp(16), dp(12), dp(16), dp(12));
        slider(bars, "Слой поверх фото", "ярче фото", "легче читать", 90, extras.dim, "%", v -> {
            note.dim(v);
            widget.dim(v);
            if (appShade != null) appShade.setBackgroundColor(tint(R.color.bg) & 0xFFFFFF | v * 255 / 100 << 24);
        }, v -> {
            Extras.set(this, "dim", v);
            photoSaved();
        });
        boolean wide = small.getWidth() > small.getHeight() * 2.3f;
        slider(bars, "Какая часть видна", wide ? "левая" : "верх", wide ? "правая" : "низ", 100, extras.focus, "", v -> {
            note.photo(small, v);
            widget.photo(small, v);
        }, v -> {
            Extras.set(this, "focus", v);
            Extras.forgetParts(this);
            photoSaved();
        });
        add(bars, 16);

        LinearLayout places = section("Где показывать");
        toggle(R.drawable.ic_bell_line, places, "В уведомлении", "В шторке и на экране блокировки", extras.notePhoto, on -> { Extras.set(this, "photoNote", on); photoSaved(); render(); });
        toggle(R.drawable.ic_layout_grid, places, "На виджете", "На главном экране телефона", extras.widgetPhoto, on -> { Extras.set(this, "photoWidget", on); photoSaved(); render(); });
        toggle(R.drawable.ic_smartphone, places, "В приложении", "За карточками", extras.appPhoto, on -> { Extras.set(this, "photoApp", on); refresh(); });
        LinearLayout file = card(R.color.card);
        item(R.drawable.ic_images, file, "Выбрать другое фото", "Настройки ползунков останутся", v -> pick("image/*", PICK_PHOTO));
        item(R.drawable.ic_trash_2, file, "Убрать фото", "Вернуть обычный фон", v -> { Extras.deletePhoto(this); refresh(); });
        add(file, 12);
    }

    private void photoSaved() {
        extras = new Extras(this);
        Updater.update(this);                   // настоящие виджет и уведомление меняются сразу
    }

    private void sampleTitle(String name, boolean on) {
        TextView t = onBg(text(name + (on ? "" : ", сейчас без фото"), 14, R.color.muted, true));
        t.setPadding(dp(4), 0, 0, 0);
        add(t, 14);
    }

    private interface OnValue { void set(int v); }

    private void slider(LinearLayout card, String name, String low, String high, int max, int now, String unit, OnValue moving, OnValue done) {
        TextView title = text(name + (unit.isEmpty() ? "" : ": " + now + unit), 16, R.color.text, false);
        title.setPadding(0, dp(6), 0, 0);
        card.addView(title);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(now);
        bar.setContentDescription(name);
        bar.setMinimumHeight(dp(48));
        ColorStateList accent = ColorStateList.valueOf(Theme.readable(tint(R.color.accent), tint(R.color.card)));
        bar.setThumbTintList(accent);
        bar.setProgressTintList(accent);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            boolean touching;
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                if (!unit.isEmpty()) title.setText(name + ": " + v + unit);
                moving.set(v);
                if (!touching) done.set(v);     // кнопками громкости или с помощью TalkBack
            }
            @Override public void onStartTrackingTouch(SeekBar b) { touching = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { touching = false; done.set(b.getProgress()); }
        });
        card.addView(bar, new LinearLayout.LayoutParams(FILL, WRAP));
        pair(card, text(low, 13, R.color.muted, false), text(high, 13, R.color.muted, false));
    }

    private void pickNumber(String title, String key, int[] values, int now, String unit) {
        String[] names = new String[values.length];
        int at = 0;
        for (int i = 0; i < values.length; i++) {
            names[i] = values[i] == 0 ? "Выключить" : values[i] + unit;
            if (values[i] == now) at = i;
        }
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, at, (d, i) -> {
            d.dismiss();
            Extras.set(this, key, values[i]);
            if (values[i] != 0 && !canNotify()) requestNotify();
            changed();
        }).setNegativeButton("Отмена", null).show();
    }

    private void enterPremium() {
        EditText code = field("XXXX-XXXX-XXXX", "");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(code, new LinearLayout.LayoutParams(FILL, WRAP));
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Код Premium").setMessage("Нужен интернет, один раз").setView(box)
                .setPositiveButton("Включить", null).setNegativeButton("Отмена", null).show();
        View ok = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setOnClickListener(v -> {
            String s = code.getText().toString().trim();
            if (s.isEmpty()) { code.setError("Введи код"); return; }
            ok.setEnabled(false);
            Extras.redeem(this, s, error -> {
                if (isDestroyed()) return;
                ok.setEnabled(true);
                if (error != null) { code.setError(error); code.requestFocus(); return; }
                dlg.dismiss();
                Toast.makeText(this, "Premium включён", Toast.LENGTH_LONG).show();
                refresh();
            });
        });
    }

    private void pick(String type, int request) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE), request);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "Не нашёл приложение для выбора файлов", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null || request != PICK_PHOTO && request != PICK_FONT) return;
        Uri uri = data.getData();
        boolean photo = request == PICK_PHOTO;
        Toast.makeText(this, "Загружаю…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = true;
            try {
                if (photo) Extras.importPhoto(this, uri); else Extras.importFont(this, uri);
            } catch (java.io.IOException e) {
                android.util.Log.w("Raspisanie", "import", e);
                ok = false;
            }
            boolean done = ok;
            handler.post(() -> {
                if (!done) Toast.makeText(this, photo ? "Не получилось открыть это фото" : "Этот файл не подходит, нужен шрифт .ttf или .otf", Toast.LENGTH_LONG).show();
                else {
                    if (!photo) Extras.set(this, "font", Extras.OWN);
                    if (!isDestroyed()) refresh();
                }
            });
        }).start();
    }

    /** На главном экране, только с Premium. */
    private void untilHolidays() {
        String s = extras.active ? table.untilBreak(LocalDate.now()) : "";
        if (s.isEmpty()) return;
        LinearLayout card = card(R.color.card);
        item(R.drawable.ic_hourglass, card, s, "Не считая сегодня", null);
        add(card, 12);
    }

    // ---------- свои темы ----------

    private void themeMenu(int index) {
        List<String[]> themes = Store.themes(this);
        String[] t = themes.get(index);
        // тему, созданную до того, как они стали частью Premium, не отбираем: её можно ставить и удалять
        String[] all = {"Поставить", "Удалить", "Поделиться кодом", "Изменить"};
        new AlertDialog.Builder(this).setTitle(t[0]).setItems(extras.active ? all : Arrays.copyOf(all, 2), (d, i) -> {
            if (i == 0) useTheme(t[1]);
            else if (i == 2) shareTheme(t);
            else if (i == 3) openEditor(Theme.decode(t[1]), t[0], index);
            else new AlertDialog.Builder(this).setTitle("Удалить тему «" + t[0] + "»?").setPositiveButton("Удалить", (x, w) -> {
                themes.remove(index);
                Store.saveThemes(this, themes);
                if (t[1].equals(Store.custom(this))) useTheme(""); else render();
            }).setNegativeButton("Отмена", null).show();
        }).show();
    }

    private void useTheme(String code) {
        Store.setCustom(this, code);
        screen = LOOK;
        parent = SETTINGS;
        refresh();
    }

    private void shareTheme(String[] t) {
        new AlertDialog.Builder(this).setTitle("Код темы «" + t[0] + "»").setMessage(t[1])
                .setPositiveButton("Отправить", (d, w) -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Тема «" + t[0] + "» для приложения «Расписание»:\n" + t[1]), null)))
                .setNeutralButton("Скопировать", (d, w) -> {
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Код темы", t[1]));
                    Toast.makeText(this, "Код скопирован", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Закрыть", null).show();
    }

    private static String themeName(EditText e, String fallback) {
        String s = e.getText().toString().replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? fallback : s.length() > 30 ? s.substring(0, 30) : s;
    }

    private void enterCode() {
        List<String[]> themes = Store.themes(this);
        String fallback = "Моя тема " + (themes.size() + 1);
        EditText code = field("Код, начинается с RAS-", ""), name = field("Название", fallback);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(code, new LinearLayout.LayoutParams(FILL, WRAP));
        box.addView(name, new LinearLayout.LayoutParams(FILL, WRAP));
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Тема по коду").setView(box)
                .setPositiveButton("Поставить", null).setNegativeButton("Отмена", null).show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] c = Theme.decode(code.getText().toString());
            if (c == null) {
                code.setError("Код неполный или с ошибкой. Скопируй его целиком");
                code.requestFocus();
                return;
            }
            String clean = Theme.encode(c);
            themes.add(new String[]{themeName(name, fallback), clean});
            Store.saveThemes(this, themes);
            dlg.dismiss();
            useTheme(clean);
        });
    }

    private void openEditor(int[] from, String name, int index) {
        draft = from;
        draftName = name;
        draftIndex = index;
        draftChanged = false;
        go(THEME);
    }

    private void leaveEditor() {
        if (draftChanged) new AlertDialog.Builder(this).setTitle("Выйти без сохранения?").setPositiveButton("Выйти", (d, w) -> closeEditor())
                .setNegativeButton("Остаться", null).show();
        else closeEditor();
    }

    private void closeEditor() { draft = null; draftChanged = false; go(LOOK); parent = SETTINGS; }

    private void saveTheme() {
        List<String[]> themes = Store.themes(this);
        String[] t = {draftName, Theme.encode(draft)};
        if (draftIndex >= 0 && draftIndex < themes.size()) themes.set(draftIndex, t); else themes.add(t);
        Store.saveThemes(this, themes);
        draft = null;
        draftChanged = false;
        useTheme(t[1]);
    }

    private void editor() {
        LinearLayout top = card(R.color.card);
        item(R.drawable.ic_save, top, "Сохранить и поставить", "Код для друзей появится в списке тем", v -> saveTheme());
        item(R.drawable.ic_tag, top, "Название", draftName, v -> {
            EditText e = field("Название", draftName);
            LinearLayout box = column();
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(e, new LinearLayout.LayoutParams(FILL, WRAP));
            new AlertDialog.Builder(this).setTitle("Название темы").setView(box).setPositiveButton("Готово", (d, w) -> {
                draftName = themeName(e, draftName);
                draftChanged = true;
                render();
            }).setNegativeButton("Отмена", null).show();
        });
        add(top, 12);
        part("Приложение", appPreview(), Theme.BG, Theme.MARK);
        part("Виджет", widgetPreview(), Theme.W_BG, Theme.W_LINE);
        part("Уведомление", notePreview(), Theme.N_BG, Theme.N_NEXT);
    }

    /** Предпросмотр и под ним цвета этой части. */
    private void part(String title, View preview, int from, int to) {
        add(onBg(text(title, 18, R.color.text, true)), 24);
        add(preview, 8);
        LinearLayout card = card(R.color.card);
        for (int i = from; i <= to; i++) {
            final int slot = i;
            boolean poor = Theme.ON[i] >= 0 && Theme.contrast(draft[i], draft[Theme.ON[i]]) < 3;
            LinearLayout r = item(card, Theme.NAMES[i], hex(draft[i]) + (poor ? " · плохо видно на фоне" : ""), v -> pickColor(slot));
            View d = new View(this);
            d.setBackground(dot(draft[i]));
            r.addView(d, new LinearLayout.LayoutParams(dp(32), dp(32)));
        }
        add(card, 8);
    }

    private static String hex(int c) { return String.format("#%06X", c & 0xFFFFFF); }

    /** Цвета для примеров: в редакторе темы его черновик, в остальных местах текущие. */
    private int[] shown() {
        tint(R.color.bg);
        return screen == THEME ? draft : colors;
    }

    private TextView sample(String s, int sp, int slot, boolean bold) {
        TextView t = text(s, sp, R.color.text, bold);
        t.setTextColor(shown()[slot]);
        return t;
    }

    /** Таймер: система всегда рисует его обычным шрифтом. */
    private TextView clock(String s, int sp, int slot, boolean bold) {
        TextView t = sample(s, sp, slot, bold);
        t.setTextSize(sp);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    private LinearLayout box(int slot, int radius) {
        LinearLayout l = column();
        GradientDrawable g = new GradientDrawable();
        g.setColor(shown()[slot]);
        g.setCornerRadius(dp(radius));
        g.setStroke(2, 0x66808080);
        l.setBackground(g);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        return l;
    }

    private void pair(LinearLayout to, View left, View right) {
        LinearLayout r = row();
        r.addView(left, new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(right);
        to.addView(r);
    }

    private View appPreview() {
        LinearLayout bg = box(Theme.BG, 6), now = box(Theme.ACCENT, 6), list = box(Theme.CARD, 6);
        pair(now, sample("Геометрия", 18, Theme.ON_ACCENT, true), sample("12:45", 22, Theme.ON_ACCENT, true));
        bg.addView(now);
        pair(list, sample("3  Геометрия", 16, Theme.ACCENT, true), sample("220", 16, Theme.ACCENT, true));
        list.addView(sample("9:40–10:20", 13, Theme.MUTED, false));
        pair(list, sample("4  География", 16, Theme.TEXT, false), sample("319", 16, Theme.TEXT, true));
        list.addView(sample("10:35–11:15 · замена", 13, Theme.MARK, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
        lp.topMargin = dp(8);
        bg.addView(list, lp);
        return bg;
    }

    private View widgetPreview() {
        LinearLayout w = box(Theme.W_BG, 6), left = column(), right = column();
        left.addView(sample("3 урок · до 10:20", 13, Theme.W_LABEL, false));
        left.addView(sample("Геометрия", 20, Theme.W_TITLE, true));
        left.addView(sample("каб. 220", 15, Theme.W_ROOM, false));
        right.setGravity(Gravity.END);
        right.addView(clock("12:45", 26, Theme.W_TIMER, true));
        right.addView(clock("перемена 04:10", 13, Theme.W_BREAK, true));
        pair(w, left, right);
        View line = new View(this);
        line.setBackgroundColor(shown()[Theme.W_LINE]);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, dp(1));
        lp.topMargin = lp.bottomMargin = dp(7);
        w.addView(line, lp);
        w.addView(sample("Дальше: География, каб. 319", 14, Theme.W_NEXT, false));
        return w;
    }

    private View notePreview() {
        LinearLayout n = box(Theme.N_BG, 6), r = row(), right = column();
        r.addView(clock("12:45", 30, Theme.N_TIMER, false));
        right.addView(sample("Геометрия", 14, Theme.N_TITLE, true));
        right.addView(sample("каб. 220", 13, Theme.N_ROOM, false));
        right.addView(sample("→ География, 319", 12, Theme.N_NEXT, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1);
        lp.leftMargin = dp(14);
        r.addView(right, lp);
        n.addView(r);
        return n;
    }

    /** Выбор любого цвета: оттенок, насыщенность, яркость или точный код. */
    private void pickColor(int slot) {
        float[] hsv = new float[3];
        Color.colorToHSV(draft[slot], hsv);
        int[] chosen = {draft[slot]};
        boolean[] busy = {false};
        View swatch = new View(this);
        EditText code = field("#RRGGBB", hex(chosen[0]));
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        SeekBar[] bars = new SeekBar[3];
        LinearLayout box = column();
        box.setPadding(dp(20), dp(12), dp(20), 0);
        box.addView(swatch, new LinearLayout.LayoutParams(FILL, dp(64)));
        String[] names = {"Оттенок", "Насыщенность", "Яркость"};
        int[] max = {360, 100, 100};
        Runnable paint = () -> {
            GradientDrawable g = new GradientDrawable();
            g.setColor(chosen[0]);
            g.setCornerRadius(dp(6));
            g.setStroke(2, 0x66808080);
            swatch.setBackground(g);
            int[][] tracks = {new int[7], {Color.HSVToColor(new float[]{hsv[0], 0, hsv[2]}), Color.HSVToColor(new float[]{hsv[0], 1, hsv[2]})},
                    {0xFF000000, Color.HSVToColor(new float[]{hsv[0], hsv[1], 1})}};
            for (int i = 0; i < 7; i++) tracks[0][i] = Color.HSVToColor(new float[]{i * 60 % 360, 1, 1});
            for (int i = 0; i < 3; i++) ((GradientDrawable) bars[i].getTag()).setColors(tracks[i]);
        };
        for (int i = 0; i < 3; i++) {
            final int n = i;
            TextView label = new TextView(this);
            label.setText(names[i]);
            label.setPadding(0, dp(12), 0, 0);
            box.addView(label);
            GradientDrawable track = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0, 0});
            track.setCornerRadius(dp(6));
            View strip = new View(this);
            strip.setBackground(track);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, dp(14));
            lp.leftMargin = lp.rightMargin = dp(16);
            lp.topMargin = dp(6);
            box.addView(strip, lp);
            SeekBar bar = bars[i] = new SeekBar(this);
            bar.setTag(track);
            bar.setContentDescription(names[i]);
            bar.setMax(max[i]);
            bar.setProgress(Math.round(i == 0 ? hsv[0] : hsv[i] * 100));
            bar.setPadding(dp(16), dp(8), dp(16), dp(8));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                    if (!user) return;
                    hsv[n] = n == 0 ? p % 360 : p / 100f;
                    chosen[0] = Color.HSVToColor(hsv);
                    busy[0] = true;
                    code.setText(hex(chosen[0]));
                    code.setError(null);
                    busy[0] = false;
                    paint.run();
                }
                @Override public void onStartTrackingTouch(SeekBar b) { }
                @Override public void onStopTrackingTouch(SeekBar b) { }
            });
            box.addView(bar, new LinearLayout.LayoutParams(FILL, WRAP));
        }
        box.addView(code, new LinearLayout.LayoutParams(FILL, WRAP));
        code.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                String t = e.toString().trim().replace("#", "");
                if (busy[0] || !t.matches("[0-9a-fA-F]{6}")) return;
                chosen[0] = 0xFF000000 | Integer.parseInt(t, 16);
                Color.colorToHSV(chosen[0], hsv);
                for (int i = 0; i < 3; i++) bars[i].setProgress(Math.round(i == 0 ? hsv[0] : hsv[i] * 100));
                paint.run();
            }
        });
        paint.run();
        ScrollView sc = new ScrollView(this);
        sc.addView(box);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(Theme.NAMES[slot]).setView(sc)
                .setPositiveButton("Готово", null).setNegativeButton("Отмена", null).show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!code.getText().toString().trim().matches("#?[0-9a-fA-F]{6}")) {
                code.setError("Нужно так: #1B6B4C");
                return;
            }
            draft[slot] = chosen[0];
            draftChanged = true;
            dlg.dismiss();
            render();
        });
    }

    private TextView choice(LinearLayout card, String name, GradientDrawable dot, boolean on, View.OnClickListener click) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(54));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        if (dot != null) {
            View d = new View(this);
            d.setBackground(dot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(24), dp(24));
            lp.rightMargin = dp(14);
            r.addView(d, lp);
        }
        TextView label = text(name, 16, on ? R.color.accent : R.color.text, on);
        r.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (on) r.addView(icon(R.drawable.ic_check, onCard(R.color.accent)), new LinearLayout.LayoutParams(dp(22), dp(22)));
        r.setSelected(on);
        clickable(r, click);
        card.addView(r);
        return label;
    }

    private void setLook(int mode, int color) {
        if (look.custom == null && mode == look.mode && color == look.color) return;
        Store.setLook(this, mode, color);
        refresh();                             // виджет и уведомление перекрасит onResume
    }

    private void groupList() {
        LinearLayout card = card(R.color.card);
        for (Map.Entry<String, String[]> e : table.splitLessons().entrySet()) {
            String key = e.getKey(), both = key.substring(key.indexOf('|') + 1), mine = table.groups.get(key);
            String[] rooms = e.getValue();
            item(Icons.subject(key), card, key.substring(0, key.indexOf('|')) + ", " + both,
                    mine == null ? "Не выбран" : mine.equals(both) ? "Показывать все" : "Мой: " + mine, v -> {
                String[] options = Arrays.copyOf(rooms, rooms.length + 1);
                options[rooms.length] = "Показывать все";
                int now = mine == null ? -1 : mine.equals(both) ? rooms.length : Arrays.asList(rooms).indexOf(mine);
                new AlertDialog.Builder(this).setTitle(key.substring(0, key.indexOf('|')) + ": твой кабинет")
                        .setSingleChoiceItems(options, now, (d, i) -> {
                            table.groups.put(key, i == rooms.length ? both : rooms[i]);
                            d.dismiss();
                            saved();
                        }).setNegativeButton("Отмена", null).show();
            });
        }
        add(card, 12);
    }

    private static String range(LocalDate[] h) {
        return h[0].equals(h[1]) ? Timetable.dateText(h[0]) : Timetable.dateText(h[0]) + " – " + Timetable.dateText(h[1]);
    }

    private void holidayList() {
        LinearLayout card = card(R.color.card);
        for (String[] h : table.daysOff) {
            LocalDate[] r = {LocalDate.parse(h[0]), LocalDate.parse(h[1])};
            if (r[1].isBefore(LocalDate.now())) continue;
            boolean open = table.schoolOpen.contains(h[0]);
            item(R.drawable.ic_calendar_days, card, h[2], range(r) + (open ? " · уроки есть" : ""), v -> new AlertDialog.Builder(this).setTitle(h[2])
                    .setMessage(open ? "Сейчас отмечено, что уроки в это время есть." : "Если твоя школа в это время учится, отметь, что уроки есть.")
                    .setPositiveButton(open ? "Уроков нет" : "Уроки есть", (d, w) -> {
                        if (open) table.schoolOpen.remove(h[0]); else table.schoolOpen.add(h[0]);
                        saved();
                    }).setNegativeButton("Отмена", null).show());
        }
        for (LocalDate[] h : table.holidays)
            item(R.drawable.ic_calendar_days, card, range(h), "Нажми, чтобы удалить", v -> new AlertDialog.Builder(this).setTitle("Удалить эти дни?").setMessage(range(h))
                    .setPositiveButton("Удалить", (d, w) -> { table.holidays.remove(h); saved(); })
                    .setNegativeButton("Отмена", null).show());
        item(R.drawable.ic_plus, card, "Добавить свои дни", "Например, карантин", v ->
                pickDate("Первый день без уроков", LocalDate.now(), from -> pickDate("Последний день без уроков", from, to -> {
                    table.holidays.add(new LocalDate[]{from, to});
                    table.holidays.sort((x, y) -> x[0].compareTo(y[0]));
                    saved();
                })));
        add(card, 12);
    }

    private interface OnDate { void set(LocalDate d); }

    private void pickDate(String title, LocalDate min, OnDate cb) {
        DatePickerDialog d = new DatePickerDialog(this, (v, y, m, dd) -> cb.set(LocalDate.of(y, m + 1, dd)),
                min.getYear(), min.getMonthValue() - 1, min.getDayOfMonth());
        d.getDatePicker().setMinDate(min.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
        d.setMessage(title);
        d.show();
    }

    private void bellSettings() {
        LinearLayout card = card(R.color.card);
        toggle(R.drawable.ic_users, card, "Классный час в этот день", "Звонки будут по второму расписанию", table.types[day] == Timetable.CLASS_HOUR, on -> {
            table.types[day] = on ? Timetable.CLASS_HOUR : Timetable.NORMAL;
            saved();
        });
        item(R.drawable.ic_clock, card, "Обычные звонки", "Изменить время", v -> editBells(Timetable.NORMAL));
        item(R.drawable.ic_clock, card, "Звонки с классным часом", "Изменить время", v -> editBells(Timetable.CLASS_HOUR));
        add(card, 12);
    }

    private String className() {
        for (School.Grade g : Store.grades(this)) if (g.id.equals(Store.classId(this))) return g.name;
        return "9Д";
    }

    private static String checked(long at) {
        LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), ZoneId.systemDefault());
        return Timetable.dateText(t.toLocalDate()) + " в " + Timetable.hm(t.getHour() * 60 + t.getMinute());
    }

    private void updateApp(School school) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Sync.appUrl(school))));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "Не нашёл браузер", Toast.LENGTH_LONG).show();
        }
    }

    private void notificationSettings() {
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    // ---------- действия ----------

    private boolean canNotify() {
        return getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
    }

    private void requestNotify() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    private void pinWidget() {
        AppWidgetManager wm = AppWidgetManager.getInstance(this);
        if (!wm.isRequestPinAppWidgetSupported() || !wm.requestPinAppWidget(new ComponentName(this, ScheduleWidget.class), null, null))
            Toast.makeText(this, "Зажми пустое место на главном экране, выбери «Виджеты» и найди «Расписание»", Toast.LENGTH_LONG).show();
    }

    private void editChange(LocalDate date, int index) {
        String[] l = table.lessonsOn(date).get(index);
        EditText subject = field("Предмет", l[0]), room = field("Кабинет", l[1]);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(text("Только на этот день и только у тебя", 14, R.color.muted, false));
        box.addView(subject, new LinearLayout.LayoutParams(FILL, WRAP));
        box.addView(room, new LinearLayout.LayoutParams(FILL, WRAP));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Замена, " + Timetable.dateText(date) + ", " + (index + 1) + " урок").setView(box)
                .setPositiveButton("Сохранить", (d, w) -> { table.change(date, index, subject.getText().toString(), room.getText().toString()); saved(); })
                .setNegativeButton("Отмена", null);
        if (table.isMyChange(date, index)) b.setNeutralButton("Вернуть", (d, w) -> { table.undoChange(date, index); saved(); });
        else if (!l[0].isEmpty()) b.setNeutralButton("Урока не будет", (d, w) -> { table.change(date, index, "", ""); saved(); });
        b.show();
    }

    private void editLesson(int index) {
        List<String[]> ls = table.lessons(day);
        String[] old = index < ls.size() ? ls.get(index) : new String[]{"", ""};
        EditText subject = field("Предмет", old[0]), room = field("Кабинет", old[1]);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(subject, new LinearLayout.LayoutParams(FILL, WRAP));
        box.addView(room, new LinearLayout.LayoutParams(FILL, WRAP));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(SHORT[day] + ", " + (index + 1) + " урок").setView(box)
                .setPositiveButton("Сохранить", (d, w) -> { table.setLesson(day, index, subject.getText().toString(), room.getText().toString()); saved(); })
                .setNegativeButton("Отмена", null);
        if (!old[0].isEmpty()) b.setNeutralButton("Убрать урок", (d, w) -> { table.setLesson(day, index, "", ""); saved(); });
        b.show();
    }

    private void editBells(int type) {
        EditText f = field("8:00-8:40", table.bells[type]);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(text(type == Timetable.CLASS_HOUR ? "Первая строка: классный час, дальше уроки по порядку" : "Каждая строка: один урок", 14, R.color.muted, false));
        box.addView(f, new LinearLayout.LayoutParams(FILL, WRAP));
        ScrollView sc = new ScrollView(this);
        sc.addView(box);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Время звонков").setView(sc)
                .setPositiveButton("Сохранить", null).setNegativeButton("Отмена", null).show();
        // свой обработчик, чтобы при ошибке окно не закрывалось
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                Timetable.parseBells(f.getText().toString());
                table.bells[type] = f.getText().toString().trim();
                saved();
                dlg.dismiss();
            } catch (IllegalArgumentException e) {
                f.setError(e.getMessage());
                f.requestFocus();
            }
        });
    }

    // ---------- мелочи вёрстки ----------

    private interface OnToggle { void set(boolean on); }

    private void toggle(int icon, LinearLayout card, String title, String sub, boolean on, OnToggle cb) {
        LinearLayout r = item(icon, card, title, sub, null);
        Switch s = new Switch(this);
        s.setChecked(on);
        s.setContentDescription(title);
        if (look.custom != null) {
            int[][] states = {{android.R.attr.state_checked}, {}};
            int onColor = tint(R.color.accent), offColor = tint(R.color.muted);
            s.setThumbTintList(new ColorStateList(states, new int[]{onColor, offColor}));
            s.setTrackTintList(new ColorStateList(states, new int[]{onColor & 0xFFFFFF | 0x80000000, offColor & 0xFFFFFF | 0x55000000}));
        }
        s.setOnCheckedChangeListener((v, c) -> v.post(() -> cb.set(c)));
        r.addView(s);
        clickable(r, v -> s.toggle());
    }

    /** Иконка нужного цвета. */
    private ImageView icon(int res, int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
        return v;
    }

    /** Иконка в мягком квадрате цвета темы. */
    private View tile(int res, int color, int size) {
        ImageView v = icon(res, color);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color & 0xFFFFFF | 0x22000000);
        g.setCornerRadius(dp(6));
        v.setBackground(g);
        int pad = dp(size) * 23 / 100;
        v.setPadding(pad, pad, pad, pad);
        return v;
    }

    private int onCard(int color) { return Theme.readable(tint(color), tint(R.color.card)); }

    private void addTile(LinearLayout row, int res, int color, int size) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
        lp.rightMargin = dp(14);
        row.addView(tile(res, color, size), lp);
    }

    private LinearLayout item(LinearLayout card, String title, String sub, View.OnClickListener click) { return item(0, card, title, sub, click); }

    private LinearLayout item(int icon, LinearLayout card, String title, String sub, View.OnClickListener click) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(60));
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        if (icon != 0) addTile(r, icon, onCard(R.color.accent), 36);
        LinearLayout c = column();
        c.addView(text(title, 16, R.color.text, false));
        c.addView(text(sub, 13, R.color.muted, false));
        r.addView(c, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (click != null) clickable(r, click);
        card.addView(r);
        return r;
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setText(value);
        return e;
    }

    private void clickable(View v, View.OnClickListener l) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(tint(R.color.line)), null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        v.setOnClickListener(l);
        Motion.press(v, 0.82f);
    }

    private LinearLayout card(int color) {
        LinearLayout l = column();
        GradientDrawable g = shape(color, 6);
        if (extras.appPhoto && color == R.color.card) g.setAlpha(225);
        l.setBackground(g);
        l.setClipToOutline(true);
        return l;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(tint(color));
        g.setCornerRadius(dp(radius));
        return g;
    }

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp * Extras.scale(extras.font));
        int back = tint(color == R.color.on_accent ? R.color.accent : R.color.card);
        t.setTextColor(Theme.readable(tint(color), back));
        t.setTypeface(face, bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    private void add(View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
        lp.topMargin = dp(top);
        into.addView(v, lp);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
