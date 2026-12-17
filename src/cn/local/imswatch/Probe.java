package cn.local.imswatch;

import android.content.Context;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** One fixed, read-only command. No shell, file output, arbitrary intents or arguments. */
final class Probe {
    private volatile Process active;
    private volatile boolean closed;
    volatile String status = "idle";

    void close() {
        closed = true;
        Process p = active;
        if (p != null) p.destroyForcibly();
    }
    Reading read(Context context) {
        status = "checking";
        try {
            if (!Watch.permissions(context)) return new Reading("permission");
            if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1)
                return new Reading("airplane");
            TelephonyManager tm = context.getSystemService(TelephonyManager.class);
            if (tm != null && tm.getSimState(0) == TelephonyManager.SIM_STATE_ABSENT)
                return new Reading("nosim");
        } catch (RuntimeException ignored) { /* diagnostic service still authoritative */ }

        Reading.Parser parser = new Reading.Parser();
        try {
            if (closed) return new Reading("unknown");
            Process p = new ProcessBuilder("/system/bin/dumpsys", "-t", "5", "activity",
                    "service", "com.android.phone/.TelephonyDebugService")
                    .redirectErrorStream(true).start();
            active = p;
            if (closed) return new Reading("unknown");
            // Avoid keeping a dump in memory or on disk. Drain the tail to avoid a broken pipe.
            status = "reading";
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8), 16384)) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (parser.accept(line)) {
                        char[] discard = new char[16384];
                        while (in.read(discard) != -1) { /* discard */ }
                        break;
                    }
                }
            }
            if (!p.waitFor(1, TimeUnit.SECONDS)) {
                status = "timeout";
                return new Reading("unknown");
            }
            status = "exit-" + p.exitValue();
            return parser.result();
        } catch (IOException | RuntimeException e) {
            status = e.getClass().getSimpleName();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            status = "stopped";
        } finally {
            Process p = active;
            if (p != null) p.destroyForcibly();
            active = null;
        }
        return new Reading("unknown");
    }
}
