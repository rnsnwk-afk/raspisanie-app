package kz.ras.app;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** Анимации на пружинах. Если в телефоне анимации выключены, всё происходит сразу. */
final class Motion {
    /** Пружина без отскока: быстро трогается и мягко останавливается. */
    static final Interpolator SOFT = t -> t >= 1 ? 1 : (float) ((1 - (1 + 9 * t) * Math.exp(-9 * t)) / (1 - 10 * Math.exp(-9)));
    /** Пружина с лёгким отскоком. */
    static final Interpolator BOUNCE = t -> t >= 1 ? 1 : (float) (1 - Math.exp(-6.5 * t) * (Math.cos(9 * t) + 0.72 * Math.sin(9 * t)));

    static boolean on() { return ValueAnimator.areAnimatorsEnabled(); }

    /** Кнопка чуть сжимается под пальцем и пружинит обратно. */
    @SuppressLint("ClickableViewAccessibility")
    static void press(View v, float depth) {
        v.setOnTouchListener((view, e) -> {
            View target = view;
            if (view instanceof ViewGroup)          // в строке списка пружинит только иконка
                for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
                    if (((ViewGroup) view).getChildAt(i) instanceof ImageView) { target = ((ViewGroup) view).getChildAt(i); break; }
            if (target instanceof ViewGroup) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) target.animate().scaleX(depth).scaleY(depth).setDuration(110).setInterpolator(SOFT);
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
                target.animate().scaleX(1).scaleY(1).setDuration(480).setInterpolator(BOUNCE);
            return false;
        });
    }

    static void tick(View v) { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }

    /** Блоки экрана поднимаются на место друг за другом. */
    static void rise(ViewGroup page, float distance) {
        if (!on()) return;
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(distance);
            v.animate().alpha(1).translationY(0).setStartDelay(Math.min(i, 8) * 45L).setDuration(560).setInterpolator(SOFT);
        }
    }

    // ---------- таймер с перелистыванием цифр ----------

    static final class Rolling extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final int alpha;
        private String now = "", old = "";
        private float k = 1, digit;
        private ValueAnimator run;

        Rolling(Context c, float px, int color, Typeface face) {
            super(c);
            p.setTextSize(px);
            p.setColor(color);
            p.setTypeface(Typeface.create(face, Typeface.BOLD));
            p.setFakeBoldText(!p.getTypeface().isBold());
            alpha = p.getAlpha();
            for (char d = '0'; d <= '9'; d++) digit = Math.max(digit, p.measureText(String.valueOf(d)));
        }

        void setText(String s) {
            if (s.equals(now)) return;
            boolean resize = s.length() != now.length();
            old = now;
            now = s;
            setContentDescription(s);
            if (run != null) run.cancel();
            k = 1;
            if (!old.isEmpty() && isShown() && on()) {
                run = ValueAnimator.ofFloat(0, 1).setDuration(380);
                run.setInterpolator(SOFT);
                run.addUpdateListener(a -> { k = (float) a.getAnimatedValue(); invalidate(); });
                run.start();
            }
            if (resize) requestLayout();
            invalidate();
        }

        private float cell(char ch) { return Character.isDigit(ch) ? digit : p.measureText(String.valueOf(ch)); }

        @Override protected void onMeasure(int w, int h) {
            float width = 0;
            for (int i = 0; i < now.length(); i++) width += cell(now.charAt(i));
            Paint.FontMetrics m = p.getFontMetrics();
            setMeasuredDimension(resolveSize((int) Math.ceil(width), w), resolveSize((int) Math.ceil(m.descent - m.ascent), h));
        }

        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); if (run != null) run.cancel(); k = 1; }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth(), base = -p.getFontMetrics().ascent, way = getHeight() * 0.55f;
            for (int i = 1; i <= now.length(); i++) {      // с конца: при смене длины минуты не прыгают
                char a = now.charAt(now.length() - i), b = i <= old.length() ? old.charAt(old.length() - i) : ' ';
                float w = cell(a);
                x -= w;
                if (a == b || k >= 1) { draw(c, a, x, w, base, 1); continue; }
                draw(c, b, x, w, base + way * k, 1 - k);
                draw(c, a, x, w, base - way * (1 - k), k);
            }
        }

        private void draw(Canvas c, char ch, float x, float w, float y, float visible) {
            String s = String.valueOf(ch);
            p.setAlpha(Math.round(alpha * Math.max(0, Math.min(1, visible))));
            c.drawText(s, x + (w - p.measureText(s)) / 2, y, p);
            p.setAlpha(alpha);
        }
    }

    // ---------- сцена: ловит горизонтальные жесты ----------

    interface Host {
        boolean canBack();
        boolean canSwipeDay();
        void backStart();
        void backMove(float dx);
        void backEnd(boolean leave);
        void swipeDay(int step);
    }

    @SuppressLint("ViewConstructor")
    static final class Stage extends FrameLayout {
        private static final int NONE = 0, BACK = 1, DAY = 2;
        private final Host host;
        private final int slop;
        private VelocityTracker speed;
        private float x0, y0;
        private int mode;
        boolean busy;                           // идёт переход: случайные касания не нужны

        Stage(Context c, Host host) {
            super(c);
            this.host = host;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return busy && mode == NONE || track(e); }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) { if (!busy || mode != NONE) track(e); return true; }

        private boolean track(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = e.getX();
                    y0 = e.getY();
                    mode = NONE;
                    if (speed != null) speed.recycle();
                    speed = VelocityTracker.obtain();
                    speed.addMovement(e);
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    if (speed == null) return false;
                    speed.addMovement(e);
                    float dx = e.getX() - x0, dy = e.getY() - y0;
                    if (mode == NONE && Math.abs(dx) > slop * 1.5f && Math.abs(dx) > Math.abs(dy) * 1.8f) {
                        if (dx > 0 && host.canBack()) { mode = BACK; x0 = e.getX(); host.backStart(); }
                        else if (host.canSwipeDay()) mode = DAY;
                        else return false;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (mode == BACK) host.backMove(Math.max(0, e.getX() - x0));
                    return mode != NONE;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    int was = mode;
                    mode = NONE;
                    if (speed == null) return false;
                    speed.addMovement(e);
                    speed.computeCurrentVelocity(1000);
                    float v = speed.getXVelocity(), dx = e.getX() - x0, dp = getResources().getDisplayMetrics().density;
                    speed.recycle();
                    speed = null;
                    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    if (was == BACK) host.backEnd(up && (v > 500 * dp || v > -200 * dp && dx > getWidth() * 0.4f));
                    if (was == DAY && up && (Math.abs(dx) > 56 * dp || Math.abs(v) > 500 * dp && v * dx > 0)) host.swipeDay(dx < 0 ? 1 : -1);
                    return was != NONE;
                }
                default:
                    return mode != NONE;
            }
        }
    }
}
