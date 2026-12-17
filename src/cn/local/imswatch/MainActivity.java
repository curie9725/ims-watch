package cn.local.imswatch;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int FILL = -1, WRAP = -2;
    private static final int WHITE = 0xffffffff, MINT = 0xff66f2c7, PEACH = 0xffffb296;
    private static final int SOFT = 0xffbcd0e5;
    private int paper, surface, ink, muted, accent, positive, warning, rule;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        public void run() {
            render();
            ui.postDelayed(this, 1000);
        }
    };
    private SharedPreferences sp;
    private LinearLayout history, refresh;
    private TextView headline, stamp, voice, sms, hint, bellText, clear;
    private Glyph radar, bell, arrow;
    private Switch monitor;
    private String lastSnapshot = "", lastEvents;
    private boolean expanded;

    @Override protected void onCreate(Bundle saved) {
        boolean dark = (getResources().getConfiguration().uiMode &
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar :
                android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(saved);
        sp = getSharedPreferences("watch", MODE_PRIVATE);
        paper = dark ? 0xff10151c : 0xfff2f5f9;
        surface = dark ? 0xff1c242f : WHITE;
        ink = dark ? 0xfff0f4fb : 0xff142339;
        muted = dark ? 0xffa9b8cb : 0xff566981;
        accent = dark ? 0xff97c8ff : 0xff155dbc;
        positive = dark ? MINT : 0xff008369;
        warning = dark ? PEACH : 0xffad3a19;
        rule = dark ? 0xff313d4d : 0xffe3eaf2;

        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setNavigationBarContrastEnforced(false);
        getWindow().getDecorView().setBackgroundColor(paper);
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnApplyWindowInsetsListener((v, w) -> {
            Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return w;
        });
        LinearLayout page = new LinearLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int gutter = Math.max(dp(16), (MeasureSpec.getSize(w) - dp(550)) / 2);
                setPadding(gutter, dp(10), gutter, dp(18));
                super.onMeasure(w, h);
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page, FILL, WRAP);
        setContentView(scroll);

        LinearLayout top = box(true);
        TextView name = label("IMS 监控", 26, ink, true);
        name.setPadding(dp(4), 0, 0, 0);
        top.addView(name, flex());
        LinearLayout alerts = box(true);
        bell = new Glyph("bell", accent);
        alerts.addView(bell, dp(20), dp(20));
        bellText = label("通知设置", 14, accent, true);
        bellText.setPadding(dp(6), 0, 0, 0);
        alerts.addView(bellText);
        button(alerts, v -> openNotifications());
        top.addView(alerts);
        page.addView(top, FILL, WRAP);

        LinearLayout hero = box(false);
        GradientDrawable sky = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff142846, 0xff163b58, 0xff11455a});
        sky.setCornerRadius(dp(26));
        hero.setBackground(sky);
        pad(hero, 20, 20, 16, 18);
        LinearLayout summary = box(true), words = box(false);
        TextView slot = label("SIM 1", 13, WHITE, true);
        slot.setLetterSpacing(0.07f);
        slot.setBackground(shape(0x22ffffff, 8));
        pad(slot, 10, 4, 10, 4);
        words.addView(slot, WRAP, WRAP);
        headline = label("检测中", 33, WHITE, true);
        headline.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(words, headline, 10);
        refresh = box(true);
        arrow = new Glyph("refresh", SOFT);
        refresh.addView(arrow, dp(17), dp(17));
        stamp = label("", 13, SOFT, false);
        stamp.setPadding(dp(5), 0, 0, 0);
        refresh.addView(stamp);
        button(refresh, v -> {
            if (Watch.running()) {
                arrow.setRotation(0);
                arrow.animate().rotation(360).setDuration(650).start();
                Watch.refresh(this);
            }
        });
        refresh.setPadding(0, 0, dp(6), 0);
        words.addView(refresh);
        summary.addView(words, flex());
        radar = new Glyph("radar", SOFT);
        summary.addView(radar, dp(112), dp(112));
        hero.addView(summary, FILL, WRAP);
        hero.addView(line(0x33ffffff), FILL, dp(1));
        LinearLayout caps = box(true);
        voice = capability(caps, "phone", "IMS 语音");
        sms = capability(caps, "message", "IMS 短信");
        add(hero, caps, 16);
        add(page, hero, 12);

        hint = label("", 14, warning, false);
        hint.setLineSpacing(dp(3), 1);
        pad(hint, 6, 0, 6, 0);
        add(page, hint, 12);

        LinearLayout controls = box(true);
        controls.setBackground(shape(surface, 20));
        pad(controls, 18, 16, 12, 16);
        LinearLayout controlText = box(false);
        controlText.addView(label("后台监控", 17, ink, true));
        add(controlText, label("约每 30 秒检测，连续两次异常时提醒", 13, muted, false), 4);
        controls.addView(controlText, flex());
        monitor = new Switch(this);
        monitor.setContentDescription("后台监控");
        monitor.setMinHeight(dp(48));
        monitor.setMinimumWidth(dp(60));
        monitor.setSwitchMinWidth(dp(46));
        monitor.setThumbTintList(tints(accent, muted));
        monitor.setTrackTintList(tints((accent & 0xffffff) | 0x55000000, rule));
        monitor.setOnClickListener(v -> {
            try {
                if (!monitor.isChecked()) Watch.stop(this);
                else if (Watch.permissions(this)) Watch.start(this);
                else {
                    monitor.setChecked(false);
                    about();
                }
            } catch (RuntimeException e) {
                monitor.setChecked(Watch.running());
                Toast.makeText(this, "无法切换监控，请检查系统权限", Toast.LENGTH_SHORT).show();
            }
            ui.removeCallbacks(tick);
            ui.postDelayed(tick, 350);
        });
        controls.addView(monitor);
        controls.setOnClickListener(v -> monitor.performClick());
        controls.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(page, controls, 12);

        LinearLayout heading = box(true);
        pad(heading, 4, 0, 0, 0);
        TextView title = label("最近记录", 18, ink, true);
        title.setAccessibilityHeading(true);
        heading.addView(title, flex());
        clear = label("清空", 14, muted, false);
        button(clear, v -> new AlertDialog.Builder(this)
                .setTitle("清空所有记录？").setMessage("删除后无法恢复，监控设置将保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, which) -> {
                    Watch.clear(this);
                    expanded = false;
                    render();
                }).show());
        heading.addView(clear);
        add(page, heading, 12);
        history = box(false);
        history.setBackground(shape(surface, 20));
        pad(history, 18, 4, 16, 4);
        page.addView(history, FILL, WRAP);
        TextView footer = label("记录仅存本机    ·    使用说明", 13, muted, false);
        footer.setGravity(Gravity.CENTER);
        button(footer, v -> about());
        add(page, footer, 8);
    }

    @Override protected void onStart() {
        super.onStart();
        if (!Watch.running() && sp.getBoolean("enabled", true) && Watch.permissions(this)) {
            try { Watch.start(this); } catch (RuntimeException e) {
                Toast.makeText(this, "未能启动，请手动开启后台监控", Toast.LENGTH_SHORT).show();
            }
        } else if (Watch.running() && System.currentTimeMillis() - sp.getLong("time", 0) > 15000) {
            Watch.refresh(this);
        }
        lastSnapshot = "";
        lastEvents = null;
        ui.post(tick);
    }

    @Override protected void onStop() {
        ui.removeCallbacks(tick);
        super.onStop();
    }

    private void render() {
        boolean active = Watch.running();
        monitor.setChecked(active);
        boolean notify = getSystemService(NotificationManager.class).areNotificationsEnabled();
        long time = sp.getLong("time", 0);
        int v = sp.getInt("voice", -1), s = sp.getInt("sms", -1);
        String state = sp.getString("state", "checking");
        if (!active) state = "paused";
        if (!Watch.permissions(this)) state = "permission";
        if (("online".equals(state) || "offline".equals(state))
                && (System.currentTimeMillis() - time > 100000 || time <= 0)) state = "stale";
        String key = state + "/" + time + "/" + v + "/" + s + "/" + notify + "/" + active;
        if (!key.equals(lastSnapshot)) {
            lastSnapshot = key;
            bell.tint(notify ? accent : warning);
            bellText.setTextColor(notify ? accent : warning);
            bellText.setText(notify ? "通知设置" : "通知已关");
            String text, tip = "";
            int tint = SOFT;
            boolean online = "online".equals(state);
            switch (state) {
                case "online":
                    text = "已注册";
                    tint = v == 0 || s == 0 ? PEACH : MINT;
                    if (tint == PEACH) tip = "部分 IMS 能力不可用，请留意来电和短信。";
                    break;
                case "offline":
                    text = "未注册";
                    tint = PEACH;
                    tip = "通话和短信可能受影响。空闲时可开飞行模式 10 秒再关闭，尝试重新注册。";
                    break;
                case "paused": text = "已暂停"; break;
                case "airplane": text = "飞行模式"; break;
                case "nosim": text = "未插卡"; break;
                case "checking": text = "检测中"; break;
                case "registering": text = "注册中"; break;
                case "permission":
                    text = "待授权";
                    tip = "缺少诊断权限，点下方「使用说明」了解详情。";
                    break;
                case "stale": text = "待更新"; break;
                default:
                    text = "读取失败";
                    tip = "暂时无法确认 IMS 状态，稍后会自动重试。";
                    break;
            }
            if (!notify && active && tip.isEmpty()) tip = "通知已关闭，请在右上角开启提醒。";
            hint.setVisibility(tip.isEmpty() ? View.GONE : View.VISIBLE);
            hint.setText(tip);
            headline.setText(text);
            radar.tint(tint);
            boolean canRead = active && !"permission".equals(state);
            refresh.setEnabled(canRead);
            arrow.setVisibility(canRead ? View.VISIBLE : View.GONE);
            String updated = time > 0 ? "上次检测 " + format(time, "HH:mm:ss") : "尚无检测记录";
            stamp.setText(updated);
            refresh.setContentDescription(updated + (canRead ? "，点按刷新" : ""));
            status(voice, online ? v : -1);
            status(sms, online ? s : -1);
        }
        String events = sp.getString("events", "[]");
        if (!events.equals(lastEvents)) {
            lastEvents = events;
            try { showEvents(new JSONArray(events)); }
            catch (JSONException malformed) {
                history.removeAllViews();
                history.addView(label("暂时无法读取记录", 14, muted, false));
            }
        }
    }

    private void showEvents(JSONArray rows) {
        history.removeAllViews();
        int count = rows.length();
        clear.setVisibility(count > 0 ? View.VISIBLE : View.INVISIBLE);
        if (count == 0) {
            TextView empty = label("状态发生变化时，记录会出现在这里", 14, muted, false);
            pad(empty, 0, 18, 0, 18);
            history.addView(empty);
            return;
        }
        String today = format(System.currentTimeMillis(), "yyyyMMdd");
        int shown = expanded ? count : Math.min(5, count);
        for (int i = 0; i < shown; i++) {
            JSONObject event = rows.optJSONObject(i);
            if (event == null) continue;
            if (i > 0) history.addView(line(rule), FILL, dp(1));
            LinearLayout row = box(true);
            pad(row, 0, 14, 0, 14);
            String kind = event.optString("kind");
            int color = "ok".equals(kind) ? positive : "warn".equals(kind) ? warning : muted;
            View dot = new View(this);
            dot.setBackground(shape(color, 5));
            row.addView(dot, dp(8), dp(8));
            TextView msg = label(event.optString("msg"), 15, ink, false);
            pad(msg, 12, 0, 8, 0);
            row.addView(msg, flex());
            long when = event.optLong("t");
            String pattern = today.equals(format(when, "yyyyMMdd")) ? "HH:mm:ss" : "MM/dd\nHH:mm:ss";
            TextView date = label(format(when, pattern), 13, muted, false);
            date.setGravity(Gravity.END);
            row.addView(date);
            history.addView(row, FILL, WRAP);
        }
        if (count > 5) {
            TextView more = label(expanded ? "收起记录" : "查看全部 " + count + " 条记录", 14, accent, true);
            more.setGravity(Gravity.CENTER);
            button(more, x -> { expanded = !expanded; showEvents(rows); });
            history.addView(line(rule), FILL, dp(1));
            history.addView(more, FILL, WRAP);
        }
    }

    private void about() {
        new AlertDialog.Builder(this).setTitle("关于 IMS 监控")
                .setMessage("仅监控卡 1。IMS 注册和服务能力反映系统上报的状态，无法保证每次来电或短信都能收到。休眠时检测可能延迟，短暂掉线可能漏记。\n\n"
                        + "未注册时，可在没有通话的情况下打开飞行模式约 10 秒再关闭，然后点检测时间刷新。此操作会暂时断网。\n\n"
                        + "通过电脑授权的系统诊断和使用情况访问权限用于读取 IMS 状态。应用不保存诊断原文，不联网，也不会自动切换网络。")
                .setPositiveButton("知道了", null).show();
    }

    private void openNotifications() {
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private TextView capability(LinearLayout parent, String symbol, String title) {
        LinearLayout col = box(false), row = box(true);
        row.addView(new Glyph(symbol, SOFT), dp(18), dp(18));
        TextView name = label(title, 14, SOFT, false);
        pad(name, 6, 0, 0, 0);
        row.addView(name);
        col.addView(row);
        TextView value = label("—", 18, WHITE, true);
        add(col, value, 4);
        parent.addView(col, flex());
        return value;
    }

    private void status(TextView target, int value) {
        target.setText(value == 1 ? "可用" : value == 0 ? "不可用" : "—");
        target.setTextColor(value == 1 ? MINT : value == 0 ? PEACH : SOFT);
    }

    private static String format(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.CHINA).format(new Date(time));
    }
    private int dp(int px) { return Math.round(getResources().getDisplayMetrics().density * px); }
    private void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }
    private LinearLayout.LayoutParams flex() { return new LinearLayout.LayoutParams(0, WRAP, 1); }
    private LinearLayout box(boolean horizontal) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (horizontal) { l.setGravity(Gravity.CENTER_VERTICAL); l.setBaselineAligned(false); }
        return l;
    }
    private void add(LinearLayout p, View v, int margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FILL, WRAP);
        lp.topMargin = dp(margin);
        p.addView(v, lp);
    }
    private TextView label(String value, int size, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (strong) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void button(View v, View.OnClickListener click) {
        v.setMinimumHeight(dp(48));
        pad(v, 10, 0, 10, 0);
        if (v instanceof TextView) ((TextView)v).setGravity(Gravity.CENTER);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x306da4df), null, shape(WHITE, 16)));
        v.setFocusable(true);
        v.setOnClickListener(click);
    }
    private View line(int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        return v;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private ColorStateList tints(int on, int off) {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{on, off});
    }

    private final class Glyph extends View {
        private final String symbol;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int color;
        Glyph(String name, int tint) {
            super(MainActivity.this);
            symbol = name;
            color = tint;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void tint(int value) { color = value; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float scale = getWidth() / 24f;
            c.scale(scale, scale);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.9f);
            path.reset();
            switch (symbol) {
                case "radar":
                    p.setStyle(Paint.Style.FILL);
                    p.setAlpha(18);
                    c.drawCircle(12, 12, 12, p);
                    c.drawCircle(12, 12, 9.5f, p);
                    p.setAlpha(255);
                    c.drawCircle(12, 12, 1.4f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(0.86f);
                    for (int r = 4; r <= 7; r += 3) {
                        c.drawArc(12-r, 12-r, 12+r, 12+r, -47, 94, false, p);
                        c.drawArc(12-r, 12-r, 12+r, 12+r, 133, 94, false, p);
                    }
                    p.setStrokeWidth(0.18f);
                    p.setAlpha(65);
                    c.drawCircle(12, 12, 11.9f, p);
                    return;
                case "bell":
                    path.moveTo(4,17); path.lineTo(6,14); path.lineTo(6,9);
                    path.cubicTo(6,1,18,1,18,9);
                    path.lineTo(18,14); path.lineTo(20,17); path.close();
                    c.drawArc(10,18,14,22,20,140,false,p);
                    break;
                case "refresh":
                    c.drawArc(4,4,20,20,15,302,false,p);
                    path.moveTo(14,7); path.lineTo(19,7); path.lineTo(19,2);
                    break;
                case "phone":
                    path.moveTo(5,3); path.lineTo(8,3); path.lineTo(10,8);
                    path.lineTo(8,10); path.quadTo(10,14,14,16);
                    path.lineTo(16,14); path.lineTo(21,16); path.lineTo(21,19);
                    path.quadTo(21,22,17,21); path.quadTo(5,18,3,7);
                    path.quadTo(2,3,5,3); path.close();
                    break;
                case "message":
                    path.moveTo(3,21); path.lineTo(3,6); path.quadTo(3,4,5,4);
                    path.lineTo(19,4); path.quadTo(21,4,21,6);
                    path.lineTo(21,15); path.quadTo(21,17,19,17);
                    path.lineTo(8,17); path.close();
                    c.drawLine(8,10.5f,16,10.5f,p);
                    break;
            }
            c.drawPath(path,p);
        }
    }
}
