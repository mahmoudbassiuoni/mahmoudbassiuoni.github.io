package com.mahmoud.daftari;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Pattern;

/**
 * Reads bank / InstaPay / SMS notifications (only when the user turned the feature on)
 * and queues the ones that look like money movements. Nothing leaves the phone:
 * the app picks the queue up next time it opens and records the transactions.
 */
public class NotiL extends NotificationListenerService {
    // only SMS apps and bank / wallet / InstaPay apps; never chat apps (Claude, WhatsApp...)
    static final Pattern PKG_OK = Pattern.compile("(mms|messag|\\bsms|truecaller|bank|nbe|cib|misr|instapay|wallet|cash|\\bpay|fawry|telda|valu|ahly|alex|qnb|aaib|hsbc|banque|faisal|adib|adcb|emirates|mashreq|agri|saib|baraka|ebank|aibank|midbank|creditagricole|attijari|vodafone|etisalat|orange|khazna|axis|\\.bm\\b|\\babe\\b)", Pattern.CASE_INSENSITIVE);
    static final Pattern PKG_NO = Pattern.compile("(anthropic|claude|whatsapp|telegram|facebook|instagram|messenger|gmail|chatgpt|openai|gemini|discord|snapchat|tiktok|twitter|viber|signal|imo|botim|skype|teams|slack|zoom)", Pattern.CASE_INSENSITIVE);

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("bank", MODE_PRIVATE); }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!prefs(this).getBoolean("on", false)) return;
            alive(this);
            handle(sbn, false);
        } catch (Throwable ignored) { }
    }

    // Android (or the phone's battery saver) can cut this service off: ask to be bound again, then read what is still in the shade.
    @Override
    public void onListenerDisconnected() {
        try { rebind(this); } catch (Throwable ignored) { }
    }

    @Override
    public void onListenerConnected() {
        try {
            long last = prefs(this).getLong("alive", 0), now = System.currentTimeMillis();
            prefs(this).edit().putLong("alive", now).apply();
            if (last == 0 || !prefs(this).getBoolean("on", false)) return;   // never ran before: don't import old messages
            long from = Math.max(last - 60_000, now - 24 * 3600_000L);
            StatusBarNotification[] all = getActiveNotifications();
            if (all == null) return;
            for (StatusBarNotification s : all) if (s.getPostTime() > from) handle(s, true);
        } catch (Throwable ignored) { }
    }

    static void rebind(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 24 && prefs(c).getBoolean("on", false) && granted(c))
            requestRebind(new android.content.ComponentName(c, NotiL.class));
    }

    static void alive(Context c) {
        long now = System.currentTimeMillis();
        if (now - prefs(c).getLong("alive", 0) > 60_000) prefs(c).edit().putLong("alive", now).apply();
    }

    void handle(StatusBarNotification sbn, boolean late) {
        try {
            if (!prefs(this).getBoolean("on", false)) return;
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(getPackageName()) || PKG_NO.matcher(pkg).find()) return;
            if (!PKG_OK.matcher(pkg).find()) {   // e.g. a bank's «E-Wallet» app whose package name says nothing → check the app's name
                String lab = "";
                try { lab = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); } catch (Throwable ignored) { }
                if (!PKG_OK.matcher(lab).find() && !BankFilter.SENDER.matcher(lab).find()) return;
                pkg = pkg + "#" + lab.replaceAll("[^\\p{L}\\p{N} .-]", "").trim();
            }
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            Bundle ex = n.extras;
            if (ex == null) return;
            String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            Parcelable[] msgs = null;
            try { msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES); } catch (Throwable ignored) { }
            if (msgs != null && msgs.length > 0) {
                for (Parcelable p : msgs) {
                    if (p instanceof Bundle) {
                        Bundle b = (Bundle) p;
                        add(pkg, title, str(b.getCharSequence("text")), b.getLong("time", sbn.getPostTime()), true, late);
                    }
                }
                return;
            }
            String body = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (body.isEmpty()) body = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            add(pkg, title, body, n.when > 0 && n.when <= sbn.getPostTime() + 60_000 ? n.when : sbn.getPostTime(), false, late);
        } catch (Throwable ignored) { }
    }

    static String str(CharSequence c) { return c == null ? "" : c.toString().trim(); }

    void add(String pkg, String title, String text, long time, boolean message, boolean late) {
        String why = BankFilter.why(pkg, title, text);
        if (!why.isEmpty()) {
            if (BankFilter.worthShowing(why, pkg, title, text)) miss(this, pkg, title, text, time, why);
            return;
        }
        synchronized (NotiL.class) {
            SharedPreferences p = prefs(this);
            String h = Integer.toHexString(text.hashCode());
            // the same notification gets posted again when it updates; the same words days later are a new movement
            long window = message ? 90_000 : 10 * 60_000;
            String seen = p.getString("seen2", "");
            for (String e : seen.split(",")) {
                int c = e.indexOf(':');
                if (c > 0 && e.substring(0, c).equals(h)) {
                    try { if (Math.abs(Long.parseLong(e.substring(c + 1)) - time) < window) return; } catch (NumberFormatException ignored) { }
                }
            }
            // messages recorded before this version were remembered by their words only (Messages re-posts older ones with a new one)
            long since = p.getLong("since2", 0);
            if (since == 0) { since = System.currentTimeMillis(); p.edit().putLong("since2", since).apply(); }
            if (time < since && ("," + p.getString("seen", "") + ",").contains("," + h + ",")) return;
            seen = seen.isEmpty() ? h + ":" + time : seen + "," + h + ":" + time;
            if (seen.length() > 8000) seen = seen.substring(seen.indexOf(',', seen.length() - 6000) + 1);
            try {
                JSONArray q = new JSONArray(p.getString("q", "[]"));
                JSONObject o = new JSONObject();
                o.put("id", h + "_" + time);
                o.put("pkg", pkg);
                o.put("from", title);
                o.put("text", text);
                o.put("t", time);
                if (late) o.put("late", 1);
                q.put(o);
                while (q.length() > 150) q.remove(0);
                p.edit().putString("q", q.toString()).putString("seen2", seen).apply();
                Runnable r = live;
                if (r != null) r.run();          // app is open → record it right now
                else note(this, q.length(), text);  // app closed → one notification, tap to record
            } catch (Exception ignored) { }
        }
    }

    /** Kept on this phone only, so a message that was left out can be seen and recorded by hand. Codes are never kept. */
    static void miss(Context c, String pkg, String title, String text, long time, String why) {
        synchronized (NotiL.class) {
            try {
                SharedPreferences p = prefs(c);
                JSONArray q = new JSONArray(p.getString("miss", "[]"));
                String kept = BankFilter.mask(text), id = Integer.toHexString(text.hashCode());
                for (int i = 0; i < q.length(); i++) if (id.equals(q.getJSONObject(i).optString("id"))) return;
                JSONObject o = new JSONObject();
                o.put("id", id);
                o.put("pkg", pkg);
                o.put("from", title);
                o.put("text", kept);
                o.put("t", time);
                o.put("why", why);
                q.put(o);
                while (q.length() > 25) q.remove(0);
                p.edit().putString("miss", q.toString()).apply();
            } catch (Exception ignored) { }
        }
    }

    static void dropMiss(Context c, String id) {
        synchronized (NotiL.class) {
            try {
                SharedPreferences p = prefs(c);
                JSONArray q = new JSONArray(p.getString("miss", "[]")), k = new JSONArray();
                for (int i = 0; i < q.length(); i++) if (!q.getJSONObject(i).optString("id").equals(id)) k.put(q.get(i));
                p.edit().putString("miss", id.isEmpty() ? "[]" : k.toString()).apply();
            } catch (Exception ignored) { }
        }
    }

    static volatile Runnable live;
    static final int NOTE_ID = 7302;

    static void note(Context c, int n, String text) {
        try {
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return;
            String ch = "daftari_bank";
            if (android.os.Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ch) == null)
                nm.createNotificationChannel(new android.app.NotificationChannel(ch, "حركات البنك", android.app.NotificationManager.IMPORTANCE_DEFAULT));
            android.content.Intent open = new android.content.Intent(c, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 4, open, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            String first = text.length() > 90 ? text.substring(0, 90) + "…" : text;
            Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, ch) : new Notification.Builder(c);
            b.setSmallIcon(R.drawable.ic_notification_icon).setColor(0xFF0C3B3A)
                    .setContentTitle(n <= 1 ? "حركة جديدة من البنك" : n + " حركات جديدة من البنك")
                    .setContentText("دوس هنا واختار الكارت بتاعها")
                    .setStyle(new Notification.BigTextStyle().bigText(first + "\n\nدوس هنا واختار الكارت بتاعها"))
                    .setContentIntent(pi).setAutoCancel(true).setOnlyAlertOnce(true);
            nm.notify(NOTE_ID, b.build());
        } catch (Throwable ignored) { }
    }

    static void clearNote(Context c) {
        try { c.getSystemService(android.app.NotificationManager.class).cancel(NOTE_ID); } catch (Throwable ignored) { }
    }

    static String take(Context c) {
        synchronized (NotiL.class) {
            SharedPreferences p = prefs(c);
            String q = p.getString("q", "[]");
            p.edit().putString("q", "[]").apply();
            return q;
        }
    }

    static boolean granted(Context c) {
        String s = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName() + "/");
    }
}
