package com.bahaa.routercontrol;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SpeedWorker extends Worker {
    public SpeedWorker(@NonNull Context ctx, @NonNull WorkerParameters params) {
        super(ctx, params);
    }

    @NonNull @Override public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences prefs = ctx.getSharedPreferences("router_manager", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("auto_speed_enabled", false)) return Result.success();
        try {
            int bytes = 10_000_000;
            HttpURLConnection conn = (HttpURLConnection) new URL(
                    "https://speed.cloudflare.com/__down?bytes=" + bytes).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            long start = System.currentTimeMillis();
            InputStream in = conn.getInputStream();
            byte[] buf = new byte[65536];
            long total = 0; int n;
            while ((n = in.read(buf)) > 0) total += n;
            double secs = Math.max(0.1, (System.currentTimeMillis() - start) / 1000.0);
            double mbps = total * 8.0 / secs / 1_000_000.0;
            String when = new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
            String entry = when + " — " + String.format(Locale.US, "%.1f", mbps) + " Mbps (تلقائي)";
            String history = prefs.getString("speed_history", "");
            String[] lines = history.isEmpty() ? new String[0] : history.split("\n");
            StringBuilder sb = new StringBuilder(entry);
            for (int i = 0; i < Math.min(lines.length, 9); i++) sb.append("\n").append(lines[i]);
            prefs.edit().putString("speed_history", sb.toString()).apply();
            Notify.show(ctx, 777, "اختبار السرعة اليومي",
                    "سرعة التحميل دلوقتي " + String.format(Locale.US, "%.1f", mbps) + " Mbps");
            return Result.success();
        } catch (Exception e) {
            return Result.retry();
        }
    }
}
