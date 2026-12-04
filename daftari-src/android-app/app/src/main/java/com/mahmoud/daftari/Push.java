package com.mahmoud.daftari;

import android.content.Context;

import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/** Instant "new version" notifications sent from Firebase to the "updates" topic. */
public class Push extends FirebaseMessagingService {
    static void subscribe(Context c) {
        try { FirebaseMessaging.getInstance().subscribeToTopic("updates"); } catch (Throwable ignored) { } // phones without Google services
    }

    @Override
    public void onMessageReceived(RemoteMessage m) {
        // app open or data message: show our own notification (when the app is in the background Android shows it by itself)
        try {
            String t = m.getNotification() != null ? m.getNotification().getTitle() : m.getData().get("title");
            String b = m.getNotification() != null ? m.getNotification().getBody() : m.getData().get("body");
            String code = m.getData().get("code");
            if ("0".equals(code)) { UpdJob.notifyRaw(this, t == null ? "دفتري" : t, b == null ? "" : b); return; } // test message: show it even if the app is open
            if (code != null && Long.parseLong(code) <= UpdJob.myCode(this)) return; // already up to date
            UpdJob.notifyUpdate(this, t == null ? "" : t.replace("تحديث جديد لدفتري", "").replace("(", "").replace(")", "").trim(), b == null ? "" : b);
            new Thread(() -> { try { UpdJob.check(getApplicationContext()); } catch (Throwable ignored) { } Runnable r = UpdJob.live; if (r != null) r.run(); }).start();
        } catch (Throwable ignored) { }
    }

    @Override
    public void onNewToken(String token) { subscribe(this); }
}
