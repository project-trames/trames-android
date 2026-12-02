// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

import java.util.Locale;

final class Ui {
    static String t(String zh, String en) {
        return Locale.getDefault().getLanguage().startsWith("zh") ? zh : en;
    }

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static final class Palette {
        final int background, panel, card, text, muted, line, accent, soft, danger;
        final boolean dark;

        Palette(Context c) {
            String mode = c.getSharedPreferences("appearance", 0).getString("style", "system");
            dark =
                    mode.equals("dark")
                            || (mode.equals("system")
                                    && (c.getResources().getConfiguration().uiMode
                                                    & Configuration.UI_MODE_NIGHT_MASK)
                                            == Configuration.UI_MODE_NIGHT_YES);
            background = Color.parseColor(dark ? "#191B20" : "#F8F7F4");
            panel = Color.parseColor(dark ? "#22242A" : "#F0EEE9");
            card = Color.parseColor(dark ? "#292C33" : "#FFFFFF");
            text = Color.parseColor(dark ? "#E9E7E1" : "#252B32");
            muted = Color.parseColor(dark ? "#A2A7AF" : "#747B83");
            line = Color.parseColor(dark ? "#383B44" : "#E3E1DB");
            accent = Color.parseColor(dark ? "#E49B77" : "#AD5738");
            soft = Color.parseColor(dark ? "#49362F" : "#F3E3D9");
            danger = Color.parseColor(dark ? "#F09595" : "#B84040");
        }
    }

    static GradientDrawable shape(Context c, int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        if (stroke != 0) d.setStroke(dp(c, 1), stroke);
        return d;
    }

    static TextView text(Context c, String value, int sp, int color) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static TextView button(Context c, String title, Palette p, boolean primary, Runnable action) {
        TextView v =
                text(
                        c,
                        title,
                        14,
                        primary ? (p.dark ? Color.rgb(34, 27, 24) : Color.WHITE) : p.accent);
        v.setTypeface(null, Typeface.BOLD);
        v.setGravity(Gravity.CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        v.setMinHeight(dp(c, 44));
        v.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        v.setBackground(shape(c, primary ? p.accent : p.soft, 0, 9));
        v.setOnClickListener(w -> action.run());
        v.setFocusable(true);
        return v;
    }

    static LinearLayout column(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    static LinearLayout row(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static void pad(View v, int amount) {
        int p = dp(v.getContext(), amount);
        v.setPadding(p, p, p, p);
    }

    static void detach(View v) {
        if (v.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) v.getParent()).removeView(v);
    }

    static View line(Context c, Palette p) {
        View v = new View(c);
        v.setBackgroundColor(p.line);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c, 1)));
        return v;
    }

    static String phase(String phase) {
        switch (phase) {
            case "running":
                return t("运行中", "Running");
            case "starting":
                return t("正在启动", "Starting");
            case "stopping":
                return t("正在停止", "Stopping");
            case "exited":
                return t("已退出", "Exited");
            case "failed":
                return t("启动失败", "Failed");
            default:
                return t("已停止", "Stopped");
        }
    }

    static View iconButton(Context c, String name, String label, Palette p, Runnable action) {
        Icon v = new Icon(c, name, p.accent);
        v.setContentDescription(label);
        v.setTooltipText(label);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        v.setBackground(shape(c, Color.TRANSPARENT, 0, 8));
        v.setOnClickListener(w -> action.run());
        v.setFocusable(true);
        return v;
    }

    static final class Icon extends View {
        final Paint paint = new Paint(3);
        final String name;

        Icon(Context c, String name, int color) {
            super(c);
            this.name = name;
            paint.setColor(color);
            paint.setStrokeWidth(1.7f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void line(Canvas c, float a, float b, float d, float e) {
            c.drawLine(a, b, d, e, paint);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            float s = Math.min(getWidth(), getHeight()) / 44f;
            canvas.translate((getWidth() - 24 * s) / 2, (getHeight() - 24 * s) / 2);
            canvas.scale(s, s);
            switch (name) {
                case "plus":
                    line(canvas, 12, 5, 12, 19);
                    line(canvas, 5, 12, 19, 12);
                    break;
                case "close":
                    line(canvas, 7, 7, 17, 17);
                    line(canvas, 17, 7, 7, 17);
                    break;
                case "back":
                    line(canvas, 15, 5, 8, 12);
                    line(canvas, 8, 12, 15, 19);
                    break;
                case "forward":
                    line(canvas, 9, 5, 16, 12);
                    line(canvas, 16, 12, 9, 19);
                    break;
                case "terminal":
                    canvas.drawRoundRect(3, 4, 21, 20, 3, 3, paint);
                    line(canvas, 7, 9, 10, 12);
                    line(canvas, 10, 12, 7, 15);
                    line(canvas, 13, 15, 17, 15);
                    break;
                case "home":
                    line(canvas, 3, 11, 12, 4);
                    line(canvas, 12, 4, 21, 11);
                    line(canvas, 5, 10, 5, 20);
                    line(canvas, 5, 20, 19, 20);
                    line(canvas, 19, 20, 19, 10);
                    break;
                case "desktop":
                    canvas.drawRoundRect(2, 4, 22, 17, 2, 2, paint);
                    line(canvas, 12, 17, 12, 21);
                    line(canvas, 8, 21, 16, 21);
                    break;
                case "edit":
                    line(canvas, 5, 16, 16, 5);
                    line(canvas, 16, 5, 19, 8);
                    line(canvas, 19, 8, 8, 19);
                    line(canvas, 8, 19, 4, 20);
                    line(canvas, 4, 20, 5, 16);
                    break;
                case "external":
                    line(canvas, 6, 18, 18, 6);
                    line(canvas, 9, 6, 18, 6);
                    line(canvas, 18, 6, 18, 15);
                    break;
                case "bookmark":
                    Path ribbon = new Path();
                    ribbon.moveTo(6, 4);
                    ribbon.lineTo(18, 4);
                    ribbon.lineTo(18, 21);
                    ribbon.lineTo(12, 17);
                    ribbon.lineTo(6, 21);
                    ribbon.close();
                    canvas.drawPath(ribbon, paint);
                    break;
                case "browser":
                    canvas.drawCircle(12, 12, 9, paint);
                    canvas.drawOval(8, 3, 16, 21, paint);
                    line(canvas, 3, 12, 21, 12);
                    break;
                case "settings":
                    line(canvas, 4, 7, 20, 7);
                    line(canvas, 4, 17, 20, 17);
                    canvas.drawCircle(9, 7, 3, paint);
                    canvas.drawCircle(15, 17, 3, paint);
                    break;
                case "stop":
                    canvas.drawRoundRect(6, 6, 18, 18, 2, 2, paint);
                    break;
                case "folder":
                    canvas.drawRoundRect(3, 7, 21, 20, 2, 2, paint);
                    line(canvas, 3, 7, 3, 4);
                    line(canvas, 3, 4, 10, 4);
                    line(canvas, 10, 4, 13, 7);
                    break;
                case "keyboard":
                    canvas.drawRoundRect(2, 5, 22, 19, 2, 2, paint);
                    for (int x = 6; x < 21; x += 4) {
                        line(canvas, x, 9, x, 9);
                        line(canvas, x, 12, x, 12);
                    }
                    line(canvas, 7, 16, 17, 16);
                    break;
                case "reload":
                    canvas.drawArc(4, 4, 20, 20, 35, 290, false, paint);
                    line(canvas, 20, 4, 20, 10);
                    line(canvas, 20, 10, 14, 10);
                    break;
                default:
                    canvas.drawCircle(6, 12, 1, paint);
                    canvas.drawCircle(12, 12, 1, paint);
                    canvas.drawCircle(18, 12, 1, paint);
            }
            canvas.restore();
        }
    }
}
