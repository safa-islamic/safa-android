package com.theonenetwork.safa.widget;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import com.theonenetwork.safa.R;

/**
 * Opened by the Safa app's "Add widget" button (safa://widget/pin): asks the home screen to place the
 * prayer widget, then closes straight away so the person stays in Safa.
 */
public class WidgetActionActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri u = getIntent() != null ? getIntent().getData() : null;
        String path = u != null && u.getPath() != null ? u.getPath() : "";
        if (path.startsWith("/pin")) pin();
        // in every case, pick up the newest times from the app
        sendBroadcast(new Intent(this, PrayerWidgetProvider.class).setAction(PrayerWidgetProvider.ACTION_REFRESH));
        finish();
    }

    private void pin() {
        ComponentName widget = new ComponentName(this, PrayerWidgetProvider.class);
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        if (mgr.getAppWidgetIds(widget).length > 0 && Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, R.string.widget_already, Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && mgr.isRequestPinAppWidgetSupported()) {
            Intent done = new Intent(this, PrayerWidgetProvider.class).setAction(PrayerWidgetProvider.ACTION_PINNED);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent cb = PendingIntent.getBroadcast(this, 2, done, flags);
            mgr.requestPinAppWidget(widget, null, cb);
        } else {
            Toast.makeText(this, R.string.widget_pin_hint, Toast.LENGTH_LONG).show();
        }
    }
}
