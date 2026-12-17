package com.theonenetwork.safa.widget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import com.theonenetwork.safa.LauncherActivity;
import com.theonenetwork.safa.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Safa's home-screen prayer widget. It shows the prayer times the Safa app itself calculated
 * (see {@link WidgetStore}), the next prayer with a live countdown, the city and the Hijri date,
 * and updates itself at every prayer time.
 */
public class PrayerWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_TICK = "com.theonenetwork.safa.widget.TICK";
    public static final String ACTION_REFRESH = "com.theonenetwork.safa.widget.REFRESH";
    public static final String ACTION_PINNED = "com.theonenetwork.safa.widget.PINNED";

    /** Fajr, Dhuhr, Asr, Maghrib, Isha (index 1 in the data is sunrise). */
    private static final int[] PRAYERS = {0, 2, 3, 4, 5};
    private static final int[] CELL = {R.id.p0, R.id.p1, R.id.p2, R.id.p3, R.id.p4};
    private static final int[] NAME = {R.id.n0, R.id.n1, R.id.n2, R.id.n3, R.id.n4};
    private static final int[] TIME = {R.id.t0, R.id.t1, R.id.t2, R.id.t3, R.id.t4};

    private static final long FETCH_EVERY = 3 * 3600_000L;   // the data covers 45 days; this keeps settings changes flowing in
    private static final long RETRY_UNSYNCED = 20 * 60_000L;  // before the very first sync

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        renderAll(ctx);
        long age = System.currentTimeMillis() - WidgetStore.fetchedAt(ctx);
        boolean synced = WidgetStore.data(ctx) != null;
        if (age > (synced ? FETCH_EVERY : RETRY_UNSYNCED)) fetchAsync(ctx);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr, int id, Bundle opts) {
        renderAll(ctx);
    }

    @Override
    public void onEnabled(Context ctx) {
        fetchAsync(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(ctx));
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        String a = intent.getAction();
        if (a == null) return;
        switch (a) {
            case ACTION_TICK:
            case Intent.ACTION_TIME_CHANGED:
            case Intent.ACTION_TIMEZONE_CHANGED:
            case Intent.ACTION_LOCALE_CHANGED:
                renderAll(ctx);
                break;
            case ACTION_REFRESH:
            case Intent.ACTION_BOOT_COMPLETED:
            case Intent.ACTION_MY_PACKAGE_REPLACED:
                renderAll(ctx);
                fetchAsync(ctx);
                break;
            case ACTION_PINNED:
                Toast.makeText(ctx, R.string.widget_added, Toast.LENGTH_SHORT).show();
                fetchAsync(ctx);
                break;
            default:
                break;
        }
    }

    private void fetchAsync(final Context ctx) {
        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    WidgetStore.fetch(app);
                    renderAll(app);
                } finally {
                    pr.finish();
                }
            }
        }).start();
    }

    /* ------------------------------------------------------------------ drawing */

    public static void renderAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, PrayerWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        State s = State.compute(ctx, System.currentTimeMillis());
        for (int id : ids) {
            try {
                mgr.updateAppWidget(id, build(ctx, mgr, id, s));
            } catch (Exception ignored) {
            }
        }
        schedule(ctx, s.nextChange);
    }

    private static RemoteViews build(Context ctx, AppWidgetManager mgr, int id, State s) {
        Bundle o = mgr.getAppWidgetOptions(id);
        int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        return build(ctx, w > 0 && w < 200, s);
    }

    static RemoteViews build(Context ctx, boolean small, State s) {
        int layout = s.arabicScript
                ? (small ? R.layout.widget_prayer_small_ar : R.layout.widget_prayer_ar)   // Amiri, as in the app
                : (small ? R.layout.widget_prayer_small : R.layout.widget_prayer);
        RemoteViews v = new RemoteViews(ctx.getPackageName(), layout);
        v.setOnClickPendingIntent(R.id.widget_root, openApp(ctx));

        if (!s.ok) {
            v.setViewVisibility(R.id.content, View.GONE);
            v.setViewVisibility(R.id.empty, View.VISIBLE);
            v.setTextViewText(R.id.empty, s.message);
            return v;
        }
        v.setViewVisibility(R.id.content, View.VISIBLE);
        v.setViewVisibility(R.id.empty, View.GONE);

        v.setTextViewText(R.id.city, s.city);
        v.setViewVisibility(R.id.city, s.city.isEmpty() ? View.GONE : View.VISIBLE);
        v.setTextViewText(R.id.next_label, s.nextLabel);
        v.setTextViewText(R.id.next_name, s.names[s.nextIdx]);
        v.setTextViewText(R.id.next_time, s.fmt[s.nextIdx]);

        long left = Math.max(0, s.nextAt - System.currentTimeMillis());
        if (Build.VERSION.SDK_INT >= 24) {
            v.setViewVisibility(R.id.countdown, View.VISIBLE);
            v.setViewVisibility(R.id.countdown_text, View.GONE);
            v.setChronometer(R.id.countdown, SystemClock.elapsedRealtime() + left, null, true);
            v.setChronometerCountDown(R.id.countdown, true);
        } else {
            v.setViewVisibility(R.id.countdown, View.GONE);
            v.setViewVisibility(R.id.countdown_text, View.VISIBLE);
            long m = (left + 59_999) / 60_000;
            v.setTextViewText(R.id.countdown_text, (m >= 60 ? (m / 60) + "h " : "") + (m % 60) + "m");
        }

        if (!small) {
            v.setTextViewText(R.id.hijri, s.hijri);
            for (int i = 0; i < PRAYERS.length; i++) {
                int k = PRAYERS[i];
                boolean next = k == s.nextIdx;
                boolean passed = !next && s.passed[k];
                v.setTextViewText(NAME[i], s.names[k]);
                v.setTextViewText(TIME[i], s.shortFmt[k]);
                v.setInt(CELL[i], "setBackgroundResource", next ? R.drawable.widget_pill : 0);
                int nameColor = next ? 0xFF0B3A2E : passed ? 0x80F6F1E4 : 0xC0F6F1E4;
                int timeColor = next ? 0xFF0B3A2E : passed ? 0x8CF6F1E4 : 0xFFF6F1E4;
                v.setTextColor(NAME[i], nameColor);
                v.setTextColor(TIME[i], timeColor);
            }
        }
        return v;
    }

    private static PendingIntent openApp(Context ctx) {
        Intent i = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://" + ctx.getString(R.string.hostName) + "/?source=widget#prayer"));
        i.setClass(ctx, LauncherActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(ctx, 0, i, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static int immutable(int flags) {
        return Build.VERSION.SDK_INT >= 23 ? flags | PendingIntent.FLAG_IMMUTABLE : flags;
    }

    /* ------------------------------------------------------------------ timing */

    private static PendingIntent tickIntent(Context ctx) {
        Intent i = new Intent(ctx, PrayerWidgetProvider.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(ctx, 1, i, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    /** Wakes the widget at the next prayer time so the next prayer and countdown move on by themselves. */
    private static void schedule(Context ctx, long at) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null || at <= 0) return;
        PendingIntent pi = tickIntent(ctx);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setWindow(AlarmManager.RTC, at, 60_000, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi);
            } else {
                am.setExact(AlarmManager.RTC, at, pi);
            }
        } catch (SecurityException e) {
            am.setWindow(AlarmManager.RTC, at, 60_000, pi);
        }
    }

    /** After the app opens, check a few times for the times it has just sent (new location or settings). */
    public static void scheduleRefreshes(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long[] after = {40_000L, 3 * 60_000L, 12 * 60_000L};
        for (int i = 0; i < after.length; i++) {
            Intent in = new Intent(ctx, PrayerWidgetProvider.class).setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 10 + i, in, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
            am.setWindow(AlarmManager.RTC, System.currentTimeMillis() + after[i], 30_000, pi);
        }
    }

    /* ------------------------------------------------------------------ what to show */

    static final class State {
        boolean ok;
        String message = "";
        String city = "", hijri = "", nextLabel = "";
        String[] names = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
        String[] fmt = new String[6];
        String[] shortFmt = new String[6];
        boolean[] passed = new boolean[6];
        boolean arabicScript;
        boolean friday;
        int nextIdx;
        long nextAt;
        long nextChange;

        static State compute(Context ctx, long now) {
            State s = new State();
            JSONObject d = WidgetStore.data(ctx);
            if (d == null) {
                s.message = ctx.getString(R.string.widget_empty);
                s.nextChange = now + 6 * 3600_000L;
                return s;
            }
            try {
                JSONObject str = d.optJSONObject("s");
                s.nextLabel = str != null ? str.optString("next", ctx.getString(R.string.widget_next)) : ctx.getString(R.string.widget_next);
                String open = str != null ? str.optString("open", ctx.getString(R.string.widget_empty)) : ctx.getString(R.string.widget_empty);
                JSONArray nm = d.optJSONArray("names");
                if (nm != null && nm.length() == 6) for (int i = 0; i < 6; i++) s.names[i] = nm.getString(i);
                s.city = d.optString("city", "");
                s.arabicScript = d.optBoolean("rtl", false) || s.names[0].matches(".*[\\u0600-\\u06FF].*");

                TimeZone tz = TimeZone.getTimeZone(d.optString("tz", TimeZone.getDefault().getID()));
                SimpleDateFormat ymd = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                ymd.setTimeZone(tz);
                String today = ymd.format(new Date(now));
                JSONArray days = d.getJSONArray("days");
                int ti = -1;
                for (int i = 0; i < days.length(); i++) if (today.equals(days.getJSONObject(i).optString("d"))) { ti = i; break; }
                if (ti < 0) { s.message = open; s.nextChange = now + 6 * 3600_000L; return s; }

                int row = ti, nextIdx = -1;
                long[] t = times(days.getJSONObject(ti));
                for (int k : PRAYERS) if (t[k] > now) { nextIdx = k; break; }
                if (nextIdx < 0) { // after Isha: tomorrow's times, Fajr next
                    if (ti + 1 >= days.length()) { s.message = open; s.nextChange = now + 6 * 3600_000L; return s; }
                    row = ti + 1; t = times(days.getJSONObject(row)); nextIdx = 0;
                }
                JSONObject day = days.getJSONObject(row);
                JSONArray f = day.getJSONArray("f");
                JSONArray g = day.optJSONArray("g");
                for (int i = 0; i < 6; i++) {
                    s.fmt[i] = f.getString(i);
                    s.shortFmt[i] = g != null && g.length() == 6 ? g.getString(i) : s.fmt[i];
                    s.passed[i] = t[i] <= now;
                }
                s.hijri = day.optString("h", "");
                // Fridays: the Dhuhr slot is Jumu'ah, named exactly as the app names it
                String jn = day.optString("jn", "");
                if (!jn.isEmpty()) { s.names[2] = jn; s.friday = true; }
                s.nextIdx = nextIdx;
                s.nextAt = t[nextIdx];
                s.nextChange = t[nextIdx] + 500;
                s.ok = true;
            } catch (Exception e) {
                s.ok = false;
                s.message = ctx.getString(R.string.widget_empty);
                s.nextChange = now + 3600_000L;
            }
            return s;
        }

        private static long[] times(JSONObject day) throws Exception {
            JSONArray a = day.getJSONArray("t");
            long[] t = new long[6];
            for (int i = 0; i < 6; i++) t[i] = a.getLong(i);
            return t;
        }
    }
}
