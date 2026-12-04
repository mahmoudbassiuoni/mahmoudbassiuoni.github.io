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
    static final Pattern CUR = Pattern.compile("(EGP|E\\.G\\.P|L\\.?E\\b|جنيه|ج\\.م|جم\\b|pounds?)", Pattern.CASE_INSENSITIVE);
    static final Pattern DIG = Pattern.compile("[0-9٠-٩]");
    static final Pattern MOVE = Pattern.compile("(خصم|سحب|إضافة|اضافة|إيداع|ايداع|تحويل|شراء|سداد|دفع|استلام|debited|credited|transfer|withdraw|purchase|transaction|received|sent|payment|paid|deposit)", Pattern.CASE_INSENSITIVE);
    static final Pattern PROMO = Pattern.compile("(%|عرض|عروض|اشترك|اربح|هدية|كوبون|offer|promo|discount|win\\b)", Pattern.CASE_INSENSITIVE);
    static final Pattern SMS = Pattern.compile("(mms|messag|\\bsms)", Pattern.CASE_INSENSITIVE);
    static final Pattern SENDER = Pattern.compile("(bank|ahly|nbe|cib|misr|qnb|agri|insta|wallet|cash|fawry|valu|telda|khazna|axis|alex|aaib|hsbc|faisal|adib|adcb|emirates|enbd|mashreq|saib|baraka|aibank|midbank|attijari|البنك|بنك|محفظ|كاش|فوري|انستا|إنستا)", Pattern.CASE_INSENSITIVE);
    static final Pattern OTP = Pattern.compile("(OTP|one.?time|verification|password|passcode|كود|رمز|كلمة ?(المرور|السر)|التحقق|لا ?تشارك|do not share)", Pattern.CASE_INSENSITIVE);

    // only SMS apps and bank / wallet / InstaPay apps; never chat apps (Claude, WhatsApp...)
    static final Pattern PKG_OK = Pattern.compile("(mms|messag|\\bsms|bank|nbe|cib|misr|instapay|wallet|cash|\\bpay|fawry|telda|valu|ahly|alex|qnb|aaib|hsbc|banque|faisal|adib|adcb|emirates|mashreq|agri|saib|baraka|ebank|aibank|midbank|creditagricole|attijari|vodafone|etisalat|orange|khazna|axis|\\.bm\\b|\\babe\\b)", Pattern.CASE_INSENSITIVE);
    static final Pattern PKG_NO = Pattern.compile("(anthropic|claude|whatsapp|telegram|facebook|instagram|messenger|gmail|chatgpt|openai|gemini|discord|snapchat|tiktok|twitter|viber|signal|imo|botim|skype|teams|slack|zoom)", Pattern.CASE_INSENSITIVE);

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("bank", MODE_PRIVATE); }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!prefs(this).getBoolean("on", false)) return;
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(getPackageName()) || PKG_NO.matcher(pkg).find()) return;
            if (!PKG_OK.matcher(pkg).find()) {   // e.g. a bank's «E-Wallet» app whose package name says nothing → check the app's name
                String lab = "";
                try { lab = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); } catch (Throwable ignored) { }
                if (!PKG_OK.matcher(lab).find() && !SENDER.matcher(lab).find()) return;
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
                        add(pkg, title, str(b.getCharSequence("text")), b.getLong("time", sbn.getPostTime()));
                    }
                }
                return;
            }
            String body = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (body.isEmpty()) body = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            add(pkg, title, body, sbn.getPostTime());
        } catch (Throwable ignored) { }
    }

    static String str(CharSequence c) { return c == null ? "" : c.toString().trim(); }

    void add(String pkg, String title, String text, long time) {
        if (text == null || text.length() < 12 || text.length() > 1200) return;
        if (!CUR.matcher(text).find() || !DIG.matcher(text).find() || OTP.matcher(text).find()) return;
        String nt = text.replaceAll("[أإآ]", "ا");   // «إستلام» / «أيداع» spelled with hamza
        if (!MOVE.matcher(nt).find() || PROMO.matcher(text).find()) return;          // offers, ads, OTPs → ignore
        if (SMS.matcher(pkg).find() && !SENDER.matcher(title == null ? "" : title).find()) return;  // SMS from people → ignore
        synchronized (NotiL.class) {
            SharedPreferences p = prefs(this);
            String h = Integer.toHexString(text.hashCode());
            String seen = p.getString("seen", "");
            if (("," + seen + ",").contains("," + h + ",")) return;
            seen = seen.isEmpty() ? h : seen + "," + h;
            if (seen.length() > 4000) seen = seen.substring(seen.indexOf(',', seen.length() - 3000) + 1);
            try {
                JSONArray q = new JSONArray(p.getString("q", "[]"));
                JSONObject o = new JSONObject();
                o.put("id", h + "_" + time);
                o.put("pkg", pkg);
                o.put("from", title);
                o.put("text", text);
                o.put("t", time);
                q.put(o);
                while (q.length() > 150) q.remove(0);
                p.edit().putString("q", q.toString()).putString("seen", seen).apply();
                Runnable r = live;
                if (r != null) r.run();          // app is open → record it right now
                else note(this, q.length(), text);  // app closed → one notification, tap to record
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
