package com.mahmoud.daftari;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Checks for a new version every few hours (even when the app is closed) and shows a notification. */
public class UpdJob extends JobService {
    static final int JOB_ID = 7301;
    static final String CH = "daftari_updates";
    static final long PERIOD = 60 * 60 * 1000L; // every hour (Android may stretch it a bit to save battery)

    static void ensure(Context c) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null) return;
            JobInfo old = Build.VERSION.SDK_INT >= 24 ? js.getPendingJob(JOB_ID) : null;
            if (old != null && old.getIntervalMillis() == PERIOD) return;
            JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Throwable ignored) { }
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { check(getApplicationContext()); } catch (Throwable ignored) { }
            jobFinished(p, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) { return true; }

    static long myCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    static void check(Context c) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(c.getString(R.string.upd_json) + "?t=" + System.currentTimeMillis()).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(10000);
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) return;
            InputStream in = h.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            String body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            JSONObject j = new JSONObject(body);
            long code = j.optLong("code", 0);
            if (code <= 0 || code <= myCode(c)) return;
            SharedPreferences sp = c.getSharedPreferences("app", MODE_PRIVATE);
            sp.edit().putString("upd", body).apply();          // the app shows the update screen as soon as it opens
            if (sp.getLong("updNotified", 0) == code) return;  // one notification per version
            sp.edit().putLong("updNotified", code).apply();
            notifyUpdate(c, j.optString("name", ""), j.optString("notes", ""));
        } finally {
            h.disconnect();
        }
    }

    static void channel(Context c) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm != null && Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
                nm.createNotificationChannel(new NotificationChannel(CH, "تحديثات دفتري", NotificationManager.IMPORTANCE_HIGH));
        } catch (Throwable ignored) { }
    }

    static volatile Runnable live; // set while the app is on screen → show the update screen right away

    static void notifyRaw(Context c, String title, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        channel(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 5, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notification_icon).setColor(0xFF0C3B3A).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true);
        try { nm.notify(JOB_ID + 1, b.build()); } catch (SecurityException ignored) { }
    }

    static void notifyUpdate(Context c, String name, String notes) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        channel(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = "تحديث جديد لدفتري" + (name.isEmpty() ? "" : " (" + name + ")");
        String text = notes.isEmpty() ? "افتح دفتري ونزّل التحديث" : notes;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notification_icon)
                .setColor(0xFF0C3B3A)
                .setContentTitle(title)
                .setContentText(text.split("\n")[0].replace("• ", ""))
                .setStyle(new Notification.BigTextStyle().bigText(text + "\n\nدوس هنا عشان تحدّث"))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(JOB_ID, b.build()); } catch (SecurityException ignored) { }
    }
}
