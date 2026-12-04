package com.mahmoud.daftari;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires once a day (and after the phone restarts / the app updates) to show due reminders. */
public class RemReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) Rem.schedule(c);
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { Rem.check(c.getApplicationContext()); } finally { pr.finish(); }
        }).start();
    }
}
