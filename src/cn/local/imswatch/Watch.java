package cn.local.imswatch;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.telephony.*;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.*;

public final class Watch extends Service {
    private static final String LIVE = "status", LOSS = "loss";
    private static final int LIVE_ID = 10, LOSS_ID = 11;
    private static volatile Watch instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Probe probe = new Probe();
    private final Reading.Detector detector = new Reading.Detector();
    private final Runnable timer = this::sample;
    private SharedPreferences prefs;
    private NotificationManager notifications;
    private TelephonyManager phone;
    private Changes changes;
    private int subscription = -1, samples = 0;
    private boolean busy, alerted;
    private long started = -10000;
    private String eventKey = "", noticeKey = "";

    static boolean running() { return instance != null; }
    static boolean permissions(Context c) {
        return c.checkSelfPermission("android.permission.DUMP") == PackageManager.PERMISSION_GRANTED &&
               c.checkSelfPermission("android.permission.PACKAGE_USAGE_STATS") == PackageManager.PERMISSION_GRANTED;
    }
    static void start(Context c) {
        c.getSharedPreferences("watch", 0).edit().putBoolean("enabled", true).apply();
        c.startForegroundService(new Intent(c, Watch.class));
    }
    static void stop(Context c) {
        c.getSharedPreferences("watch", 0).edit().putBoolean("enabled", false).apply();
        c.stopService(new Intent(c, Watch.class));
    }
    static void refresh(Context c) {
        Watch w = instance;
        if (w != null) w.request(0);
    }
    static void clear(Context c) {
        c.getSharedPreferences("watch", 0).edit().remove("events").apply();
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("watch", 0);
        prefs.edit().putString("state", "checking").putLong("time", 0)
                .putInt("voice", -1).putInt("sms", -1).apply();
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel live = new NotificationChannel(LIVE, "监控状态", NotificationManager.IMPORTANCE_LOW);
        live.setShowBadge(false);
        notifications.createNotificationChannel(live);
        NotificationChannel lost = new NotificationChannel(LOSS, "IMS 异常提醒", NotificationManager.IMPORTANCE_HIGH);
        lost.setDescription("卡 1 持续未注册或语音、短信能力异常时提醒");
        notifications.createNotificationChannel(lost);
        startForeground(LIVE_ID, status(new Reading("checking")));
        instance = this;
        registerReceiver(signals, new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED), RECEIVER_NOT_EXPORTED);
        sample();
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        return START_STICKY;
    }
    @Override public void onDestroy() {
        instance = null;
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(signals);
        unbindPhone();
        probe.close();
        worker.shutdownNow();
        notifications.cancel(LOSS_ID);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    private final BroadcastReceiver signals = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { request(1200); }
    };
    // A change in cellular service only triggers another IMS check. It never establishes IMS state.
    private final class Changes extends TelephonyCallback implements TelephonyCallback.ServiceStateListener {
        private int previous = -1;
        @Override public void onServiceStateChanged(ServiceState s) {
            if (previous >= 0 && previous != s.getState()) request(1500);
            previous = s.getState();
        }
    }
    private void unbindPhone() {
        try {
            if (phone != null && changes != null) phone.unregisterTelephonyCallback(changes);
        } catch (RuntimeException ignored) {}
        changes = null;
        phone = null;
        subscription = -1;
    }
    private void bindPhone() {
        try {
            int id = SubscriptionManager.getSubscriptionId(0);
            if (id == subscription) return;
            unbindPhone();
            if (SubscriptionManager.isValidSubscriptionId(id)) {
                phone = getSystemService(TelephonyManager.class).createForSubscriptionId(id);
                changes = new Changes();
                phone.registerTelephonyCallback(getMainExecutor(), changes);
                subscription = id;
            }
        } catch (RuntimeException ignored) { unbindPhone(); }
    }
    private void request(long delay) {
        if (instance != this || busy) return;
        main.removeCallbacks(timer);
        main.postDelayed(timer, Math.max(delay, started + 2000 - SystemClock.elapsedRealtime()));
    }
    private void sample() {
        if (instance != this || busy) return;
        busy = true;
        started = SystemClock.elapsedRealtime();
        bindPhone();
        worker.execute(() -> {
            Reading r = probe.read(this);
            main.post(() -> {
                if (instance != this) return;
                busy = false;
                samples++;
                update(r);
            });
        });
    }
    private void update(Reading r) {
        long now = System.currentTimeMillis();
        boolean confirmed = detector.repeated(r, SystemClock.elapsedRealtime());
        boolean uncertain = r.state.equals("unknown") || r.state.equals("permission");
        boolean fullyOk = r.online() && r.voice == 1 && r.sms == 1;
        boolean recovery = fullyOk && alerted;
        boolean pause = r.state.equals("airplane") || r.state.equals("nosim");
        SharedPreferences.Editor edit = prefs.edit().putString("state", r.state)
                .putInt("voice", r.voice).putInt("sms", r.sms).putLong("time", now);
        if (confirmed && !alerted) {
            alerted = true;
            showAlert(r);
        } else if (alerted && (recovery || pause)) {
            alerted = false;
            notifications.cancel(LOSS_ID);
        }
        if (!r.code().equals(eventKey) && (!r.bad() || confirmed)) {
            String msg = recovery ? "IMS 已恢复，语音和短信能力可用" : r.summary();
            String kind = confirmed ? "warn" : fullyOk ? "ok" : "info";
            addEvent(edit, msg, kind, now);
            eventKey = r.code();
        }
        edit.apply();
        if (!r.code().equals(noticeKey)) {
            try { notifications.notify(LIVE_ID, status(r)); } catch (SecurityException ignored) {}
            noticeKey = r.code();
        }
        boolean retry = (r.bad() && !confirmed) || r.state.equals("registering") || (uncertain && samples <= 2);
        request(retry ? 12000 : 30000);
    }
    private void addEvent(SharedPreferences.Editor edit, String msg, String kind, long time) {
        JSONArray rows = new JSONArray();
        try {
            rows.put(new JSONObject().put("t",time).put("msg",msg).put("kind",kind));
            JSONArray old = new JSONArray(prefs.getString("events","[]"));
            for (int i=0; i<old.length() && i<99; i++) rows.put(old.get(i));
        } catch (JSONException ignored) {}
        edit.putString("events", rows.toString());
    }
    private Notification.Builder base(String channel, int icon) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, channel).setSmallIcon(icon)
                .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE);
    }
    private Notification status(Reading r) {
        return base(LIVE, r.bad() ? R.drawable.ic_warning : R.drawable.ic_signal)
                .setContentTitle("卡 1 · " + r.summary())
                .setContentText("点按查看检测时间和最近记录")
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE).build();
    }
    private void showAlert(Reading r) {
        String text = "连续两次检测异常，来电或短信可能受影响。点按查看。";
        try {
            notifications.notify(LOSS_ID, base(LOSS, R.drawable.ic_warning)
                    .setContentTitle("卡 1 · " + r.summary()).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true).setCategory(Notification.CATEGORY_STATUS).build());
        } catch (SecurityException ignored) {}
    }
    // adb dumpsys only. Never include identifiers, history or raw diagnostics.
    @Override protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("IMS Watch samples=" + samples + " state=" + prefs.getString("state", "")
                + " voice=" + prefs.getInt("voice",-1) + " sms=" + prefs.getInt("sms",-1)
                + " probe=" + probe.status + " alerts=" + notifications.areNotificationsEnabled()
                + " channels=" + notifications.getNotificationChannels().size()
                + " active=" + notifications.getActiveNotifications().length
                + " changes=" + (changes != null) + " time=" + prefs.getLong("time",0));
    }
}
