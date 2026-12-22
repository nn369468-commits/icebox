package com.abdullah.icebox;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Watches apps opened from the freezer. An app is frozen again once it has been out of
 * the foreground for a while and no longer holds a process (or after a hard cap).
 */
public class KeepService extends Service {

    static final int NOTIF_ID = 7301;
    static final String CHANNEL = "icebox_watch";

    private static final long POLL_MS = 5000L;
    private static final long GRACE_MS = 12000L;
    private static final long OUT_MIN_MS = 15000L;
    private static final long OUT_MAX_WITH_PROCESS_MS = 75000L;
    private static final long MAX_OPEN_MS = 30L * 60L * 1000L;

    private Handler ui;
    private ExecutorService worker;
    private boolean running = false;
    private boolean busy = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            List<String> list = Store.temp(KeepService.this);
            if (list.isEmpty()) {
                stopEverything();
                return;
            }
            if (!busy) {
                check(list);
            }
            ui.postDelayed(tick, POLL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        ui = new Handler(Looper.getMainLooper());
        worker = Executors.newSingleThreadExecutor();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotification(summary(Store.temp(this))));
        Watcher.serviceRunning = true;
        if (!running) {
            running = true;
            ui.postDelayed(tick, 2500);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        Watcher.serviceRunning = false;
        ui.removeCallbacks(tick);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private String summary(List<String> list) {
        if (list.isEmpty()) {
            return "مفيش تطبيقات مفتوحة مؤقتًا";
        }
        return "مراقبة " + list.size() + " تطبيق — هيتجمّد بعد الاستخدام";
    }

    private void check(final List<String> list) {
        busy = true;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    StringBuilder b = new StringBuilder();
                    b.append("echo \"##ACT\"\n");
                    b.append("/system/bin/dumpsys activity activities 2>/dev/null"
                            + " | /system/bin/grep -m3 -E \"mResumedActivity|ResumedActivity\"\n");
                    b.append("echo \"##PS\"\n");
                    b.append("/system/bin/ps -A 2>/dev/null\n");
                    RootShell.Out o = RootShell.run(b.toString());
                    String act = section(o.text, "##ACT", "##PS");
                    String ps = section(o.text, "##PS", null);
                    Watcher.lastCheckMs = System.currentTimeMillis();
                    Watcher.lastNote = o.started ? "" : "الأوامر مش راجعة";

                    long now = System.currentTimeMillis();
                    for (int i = 0; i < list.size(); i++) {
                        String entry = list.get(i);
                        int sep = entry.indexOf(':');
                        if (sep <= 0) {
                            continue;
                        }
                        String pkg = entry.substring(0, sep);
                        long launched;
                        try {
                            launched = Long.parseLong(entry.substring(sep + 1));
                        } catch (Exception e) {
                            launched = now;
                        }
                        if (now - launched < GRACE_MS) {
                            continue;
                        }
                        String mode = Store.freezeMode(KeepService.this);
                        int sep2 = entry.indexOf(':', sep + 1);
                        if (sep2 > sep) {
                            String stored = entry.substring(sep2 + 1).trim();
                            if (stored.length() > 0) {
                                mode = stored;
                            }
                        }
                        boolean light = Freezer.M_LIGHT.equals(mode);
                        boolean tooOld = now - launched >= MAX_OPEN_MS;
                        if (!tooOld) {
                            if (act.contains(pkg)) {
                                Store.clearOut(KeepService.this, pkg);
                                continue;
                            }
                            Store.markOut(KeepService.this, pkg);
                            long outFor = now - Store.outSince(KeepService.this, pkg);
                            if (outFor < OUT_MIN_MS) {
                                continue;
                            }
                            boolean hasProcess = ps.contains(pkg);
                            if (!light && hasProcess && outFor < OUT_MAX_WITH_PROCESS_MS) {
                                continue;
                            }
                        } else if (act.contains(pkg)) {
                            continue;
                        }
                        Freezer.Res r = Freezer.setFrozen(KeepService.this, pkg, true, mode);
                        Store.setLastFreeze(KeepService.this, pkg, r.ok);
                        Store.clearOut(KeepService.this, pkg);
                        if (r.ok) {
                            Store.removeTemp(KeepService.this, pkg);
                        }
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            List<String> left = Store.temp(KeepService.this);
                            if (left.isEmpty()) {
                                stopEverything();
                            } else {
                                NotificationManager nm = (NotificationManager)
                                        getSystemService(Context.NOTIFICATION_SERVICE);
                                nm.notify(NOTIF_ID, buildNotification(summary(left)));
                            }
                        }
                    });
                } finally {
                    busy = false;
                }
            }
        });
    }

    private String section(String text, String start, String end) {
        int a = text.indexOf(start);
        if (a < 0) {
            return "";
        }
        a += start.length();
        int b = end == null ? text.length() : text.indexOf(end, a);
        if (b < 0) {
            b = text.length();
        }
        return text.substring(a, b);
    }

    private void stopEverything() {
        running = false;
        Watcher.serviceRunning = false;
        ui.removeCallbacks(tick);
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        stopSelf();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "مراقبة التجميد بعد الاستخدام",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification(String text) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setContentTitle("أداة التجميد")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_fg)
                .setOngoing(true)
                .setContentIntent(pi)
                .setPriority(Notification.PRIORITY_LOW);
        return b.build();
    }
}
