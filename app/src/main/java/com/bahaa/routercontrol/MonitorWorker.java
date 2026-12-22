package com.bahaa.routercontrol;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.BufferedReader;
import java.io.FileReader;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class MonitorWorker extends Worker {
    public MonitorWorker(@NonNull Context ctx, @NonNull WorkerParameters params) {
        super(ctx, params);
    }

    @NonNull @Override public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences prefs = ctx.getSharedPreferences("router_manager", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("monitor_enabled", false)) return Result.success();
        String gateway = "192.168.1.1";
        try {
            if (!InetAddress.getByName(gateway).isReachable(1000)) return Result.success();
        } catch (Exception e) { return Result.success(); }
        String prefix = gateway.substring(0, gateway.lastIndexOf('.') + 1);
        ExecutorService pool = Executors.newFixedThreadPool(32);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 1; i <= 254; i++) {
            final String ip = prefix + i;
            futures.add(pool.submit(() -> {
                try {
                    if (InetAddress.getByName(ip).isReachable(400)) return ip;
                } catch (Exception ignored) {}
                return null;
            }));
        }
        Set<String> foundIps = new HashSet<>();
        for (Future<String> f : futures) {
            try { String ip = f.get(3, TimeUnit.SECONDS); if (ip != null) foundIps.add(ip); }
            catch (Exception ignored) {}
        }
        pool.shutdown();
        Map<String, String> arp = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            String line; br.readLine();
            while ((line = br.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length >= 4 && !"00:00:00:00:00:00".equals(p[3]))
                    arp.put(p[0], p[3].toUpperCase());
            }
        } catch (Exception ignored) {}
        Set<String> current = new HashSet<>();
        for (String ip : foundIps) {
            String mac = arp.get(ip);
            current.add(mac != null ? mac : ip);
        }
        Set<String> known = new HashSet<>(prefs.getStringSet("known_devices", new HashSet<>()));
        for (String e : prefs.getStringSet("mac_entries", new HashSet<>()))
            known.add(e.split("\\|")[0]);
        boolean firstRun = !prefs.getBoolean("monitor_baseline", false);
        if (!firstRun) {
            for (String dev : current) {
                if (!known.contains(dev)) {
                    Notify.show(ctx, dev.hashCode(), "جهاز جديد دخل شبكتك ⚠",
                            "فيه جهاز جديد ظهر على الشبكة: " + dev + ". افتح راوتري وراجع قائمة الأجهزة.");
                }
            }
        }
        known.addAll(current);
        prefs.edit().putStringSet("known_devices", known)
                .putBoolean("monitor_baseline", true).apply();
        return Result.success();
    }
}
