package com.mahmoud.daftari;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Home-screen widget: the balance as the app last showed it, and one-tap «صرفت» / «دخل». */
public class BalanceWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, views(c));
    }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, BalanceWidget.class));
            for (int id : ids) m.updateAppWidget(id, views(c));
        } catch (Throwable ignored) { }
    }

    static RemoteViews views(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_balance);
        try {
            String raw = c.getSharedPreferences("widget", Context.MODE_PRIVATE).getString("data", null);
            if (raw != null) {
                JSONObject o = new JSONObject(raw);
                v.setTextViewText(R.id.w_bal, o.optString("bal", "—"));
                String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                v.setTextViewText(R.id.w_sub, "صرفت النهارده " + (today.equals(o.optString("date")) ? o.optString("spent", "٠") : "٠"));
            }
        } catch (Exception ignored) { }
        v.setOnClickPendingIntent(R.id.w_root, open(c, null, 20));
        v.setOnClickPendingIntent(R.id.w_spend, open(c, "spend", 21));
        v.setOnClickPendingIntent(R.id.w_income, open(c, "income", 22));
        return v;
    }

    static PendingIntent open(Context c, String kind, int code) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (kind != null) i.setAction("com.mahmoud.daftari.SHORTCUT").putExtra("kind", kind);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
