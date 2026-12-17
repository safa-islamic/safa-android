package com.theonenetwork.safa.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Renders the real widget layouts the way a home screen does (RemoteViews.apply enforces the widget rules) and checks the timing logic. */
@RunWith(AndroidJUnit4.class)
public class WidgetRenderTest {
    private static final String TZ = "Australia/Sydney";
    private static final int[][] HM = {{3, 55}, {5, 39}, {12, 52}, {16, 36}, {20, 3}, {21, 41}};

    private Context ctx() { return InstrumentationRegistry.getInstrumentation().getTargetContext(); }

    /** midnight (Sydney) of today + offset days */
    private static long dayStart(int offset) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone(TZ));
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DATE, offset);
        return c.getTimeInMillis();
    }

    private static String data(boolean arabic) throws Exception {
        String[] en = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
        String[] ar = {"الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"};
        JSONObject d = new JSONObject();
        d.put("v", 1).put("city", arabic ? "سيدني" : "Sydney").put("tz", TZ);
        d.put("names", new JSONArray(arabic ? ar : en));
        d.put("s", new JSONObject().put("next", arabic ? "الصلاة القادمة" : "Next Prayer").put("open", "Open Safa to update the prayer times"));
        SimpleDateFormat ymd = new SimpleDateFormat("yyyy-MM-dd", Locale.US); ymd.setTimeZone(TimeZone.getTimeZone(TZ));
        JSONArray days = new JSONArray();
        for (int o = -1; o <= 7; o++) {
            long base = dayStart(o);
            JSONArray t = new JSONArray(), f = new JSONArray(), g = new JSONArray();
            for (int[] hm : HM) {
                Calendar c = Calendar.getInstance(TimeZone.getTimeZone(TZ)); c.setTimeInMillis(base);
                c.set(Calendar.HOUR_OF_DAY, hm[0]); c.set(Calendar.MINUTE, hm[1]);
                t.put(c.getTimeInMillis());
                int h12 = hm[0] % 12 == 0 ? 12 : hm[0] % 12;
                String s = h12 + ":" + (hm[1] < 10 ? "0" : "") + hm[1];
                g.put(s); f.put(s + (hm[0] < 12 ? " AM" : " PM"));
            }
            JSONObject day = new JSONObject().put("d", ymd.format(base + 12 * 3600_000L)).put("h", (8 + o) + " Rajab 1448 AH").put("t", t).put("f", f).put("g", g);
            Calendar wd = Calendar.getInstance(TimeZone.getTimeZone(TZ)); wd.setTimeInMillis(base + 12 * 3600_000L);
            if (wd.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) day.put("jn", arabic ? "الجمعة" : "Jumu‘ah");
            days.put(day);
        }
        d.put("days", days);
        return d.toString();
    }

    private static long at(int dayOffset, int h, int m) {
        return dayStart(dayOffset) + (h * 60L + m) * 60_000L;
    }

    @Test
    public void picksTheRightNextPrayer() throws Exception {
        Context c = ctx();
        WidgetStore.save(c, data(false));
        PrayerWidgetProvider.State s = PrayerWidgetProvider.State.compute(c, at(0, 2, 0));
        assertTrue(s.ok); assertEquals(0, s.nextIdx);                          // before Fajr -> Fajr today
        s = PrayerWidgetProvider.State.compute(c, at(0, 6, 0));
        assertEquals(2, s.nextIdx);                                              // after sunrise -> Dhuhr (sunrise is never "next")
        s = PrayerWidgetProvider.State.compute(c, at(0, 17, 0));
        assertEquals(4, s.nextIdx); assertEquals("8:03 PM", s.fmt[4]);         // afternoon -> Maghrib
        assertTrue(s.passed[3]); assertFalse(s.passed[5]);
        s = PrayerWidgetProvider.State.compute(c, at(0, 22, 30));
        assertEquals(0, s.nextIdx); assertEquals("9 Rajab 1448 AH", s.hijri);  // after Isha -> tomorrow's Fajr
        assertFalse(s.passed[5]);
        assertEquals(s.nextAt + 500, s.nextChange);
    }

    /** days from today (0..6) to the next Friday in Sydney */
    private static int fridayOffset() {
        for (int o = 0; o < 7; o++) {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone(TZ)); c.setTimeInMillis(dayStart(o) + 12 * 3600_000L);
            if (c.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) return o;
        }
        return 0;
    }

    @Test
    public void namesJumuahOnFridays() throws Exception {
        Context c = ctx();
        WidgetStore.save(c, data(false));
        int fri = fridayOffset();
        PrayerWidgetProvider.State s = PrayerWidgetProvider.State.compute(c, at(fri, 10, 0));
        assertTrue(s.ok); assertEquals(2, s.nextIdx); assertTrue(s.friday);
        assertEquals("Jumu‘ah", s.names[2]);                                    // next prayer on a Friday morning is Jumu'ah
        s = PrayerWidgetProvider.State.compute(c, at(fri == 0 ? 1 : fri - 1, 10, 0));
        assertEquals("Dhuhr", s.names[2]); assertFalse(s.friday);               // and the day before it is Dhuhr
        WidgetStore.save(c, data(true));
        s = PrayerWidgetProvider.State.compute(c, at(fri, 10, 0));
        assertEquals("الجمعة", s.names[2]); assertTrue(s.arabicScript);
    }

    @Test
    public void showsAHelpfulMessageWithoutData() throws Exception {
        Context c = ctx();
        WidgetStore.save(c, data(false));
        PrayerWidgetProvider.State s = PrayerWidgetProvider.State.compute(c, at(14, 12, 0)); // beyond the synced days
        assertFalse(s.ok);
        assertTrue(s.message.length() > 0);
    }

    @Test
    public void rendersOnAHomeScreen() throws Throwable {
        final Context c = ctx();
        final File dir = c.getExternalFilesDir(null);
        final Throwable[] err = new Throwable[1];
        final Object[][] cases = {
                {"wide-maghrib", false, false, at(0, 17, 6), 330, 158},
                {"wide-after-isha", false, false, at(0, 22, 30), 330, 158},
                {"wide-tall", false, false, at(0, 9, 30), 330, 200},
                {"wide-arabic", false, true, at(0, 13, 10), 330, 158},
                {"wide-friday", false, false, at(fridayOffset(), 10, 0), 330, 158},
                {"wide-friday-arabic", false, true, at(fridayOffset(), 10, 0), 330, 158},
                {"small", true, false, at(0, 17, 6), 158, 158},
                {"small-arabic", true, true, at(0, 17, 6), 158, 158},
                {"wide-no-data", false, false, at(20, 12, 0), 330, 158},
                {"small-friday", true, false, at(fridayOffset(), 10, 0), 158, 158},
        };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(new Runnable() {
            @Override public void run() {
                try {
                    for (Object[] k : cases) {
                        WidgetStore.save(c, data((Boolean) k[2]));
                        PrayerWidgetProvider.State s = PrayerWidgetProvider.State.compute(c, (Long) k[3]);
                        RemoteViews rv = PrayerWidgetProvider.build(c, (Boolean) k[1], s);
                        FrameLayout parent = new FrameLayout(c);
                        View v = rv.apply(c, parent);
                        int w = dp(c, (Integer) k[4]), h = dp(c, (Integer) k[5]);
                        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                        v.layout(0, 0, w, h);
                        int pad = dp(c, 14);
                        Bitmap bm = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888);
                        Canvas cv = new Canvas(bm);
                        cv.drawColor(0xFF3B4A5A); // a plain wallpaper behind it
                        cv.translate(pad, pad);
                        v.draw(cv);
                        FileOutputStream out = new FileOutputStream(new File(dir, "widget-" + k[0] + ".png"));
                        bm.compress(Bitmap.CompressFormat.PNG, 100, out);
                        out.close();
                    }
                } catch (Throwable t) { err[0] = t; }
            }
        });
        if (err[0] != null) throw err[0];
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }
}
