package com.mahmoud.daftari;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Daily reminders (installments, bills, due dates) — same rules as the web version's service worker. */
public class Rem {
    static final String CH = "daftar_rem";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("rem", Context.MODE_PRIVATE); }

    static void save(Context c, String json) { prefs(c).edit().putString("data", json).apply(); }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Intent i = new Intent(c, RemReceiver.class).setAction("com.mahmoud.daftari.REM");
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, 10);
        t.set(Calendar.MINUTE, 0);
        t.set(Calendar.SECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_MONTH, 1);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    static String ymd(Calendar c) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime()); }

    static Calendar parse(String d) {
        Calendar c = Calendar.getInstance();
        try {
            String[] p = d.split("-");
            c.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2].substring(0, 2)), 12, 0, 0);
        } catch (Exception e) { return null; }
        return c;
    }

    static synchronized void check(Context ctx) {
        try {
            String raw = prefs(ctx).getString("data", null);
            if (raw == null) return;
            JSONObject D = new JSONObject(raw);
            JSONArray sentA = new JSONArray(prefs(ctx).getString("sent", "[]"));
            List<String> sent = new ArrayList<>();
            for (int i = 0; i < sentA.length(); i++) sent.add(sentA.getString(i));

            Calendar now = Calendar.getInstance();
            String today = ymd(now);
            List<Integer> days = new ArrayList<>();
            JSONArray dA = D.optJSONArray("days");
            if (dA != null) for (int i = 0; i < dA.length(); i++) days.add(dA.optInt(i));
            if (days.isEmpty()) days.add(0);
            java.util.Collections.sort(days);

            Calendar t0 = parse(today);
            List<String> lines = new ArrayList<>();
            JSONArray items = D.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String d = it.optString("d", "");
                if (d.length() < 10 || d.compareTo(today) < 0) continue;
                if (it.optInt("on") == 1 && !d.startsWith(today)) continue;   // only on the day itself (monthly report)
                Calendar due = parse(d);
                if (due == null) continue;
                Integer hit = null;
                for (int k : days) {
                    Calendar m = (Calendar) due.clone();
                    m.add(Calendar.DAY_OF_MONTH, -k);
                    if (ymd(m).compareTo(today) <= 0) { hit = k; break; }
                }
                if (hit == null) continue;
                String key = it.optString("id") + "|" + hit;
                if (sent.contains(key)) continue;
                for (int k : days) if (k >= hit) sent.add(it.optString("id") + "|" + k);
                long n = Math.round((due.getTimeInMillis() - t0.getTimeInMillis()) / 86400000.0);
                lines.add(it.optString("t") + " — " + (n == 0 ? "النهارده" : n == 1 ? "بكرة" : "بعد " + n + " يوم"));
            }
            JSONArray owe = D.optJSONArray("owe");
            if (owe != null && owe.length() > 0 && now.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY && !sent.contains("owe|" + today)) {
                sent.add("owe|" + today);
                for (int i = 0; i < owe.length(); i++) lines.add(owe.getString(i));
            }
            if (lines.isEmpty()) return;
            List<String> keep = sent.size() > 400 ? sent.subList(sent.size() - 400, sent.size()) : sent;
            prefs(ctx).edit().putString("sent", new JSONArray(keep).toString()).apply();
            notify(ctx, today, lines);
        } catch (Exception ignored) { }
    }

    static void notify(Context ctx, String today, List<String> lines) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "تنبيهات دفتري", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = lines.size() == 1 ? "دفتري" : "دفتري: عندك " + lines.size() + " تنبيه";
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < Math.min(6, lines.size()); i++) { if (i > 0) body.append('\n'); body.append(lines.get(i)); }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, CH) : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_notification_icon)
                .setColor(0xFF0C3B3A)
                .setContentTitle(title)
                .setContentText(lines.get(0))
                .setStyle(new Notification.BigTextStyle().bigText(body.toString()))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(("daftar-" + today).hashCode(), b.build()); } catch (SecurityException ignored) { }
    }
}
