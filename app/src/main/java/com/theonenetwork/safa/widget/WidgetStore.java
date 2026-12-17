package com.theonenetwork.safa.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.theonenetwork.safa.R;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;

/**
 * Keeps the widget's copy of the prayer times that the Safa app calculated.
 *
 * The Safa app opens the website with a private random "device key". While the app runs, it sends its own
 * prayer times (same location, method and madhab) for the next 45 days to the Safa server under that key.
 * The widget fetches them with the same key and keeps them here, so it shows exactly what the app shows
 * and keeps working offline for weeks.
 */
public final class WidgetStore {
    private static final String PREFS = "safa_widget";
    private static final String K_DEVICE = "device_key";
    private static final String K_DATA = "data";
    private static final String K_FETCHED = "fetched_at";

    private WidgetStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The private random key that links this phone's app and widget. Made once, on first use. */
    public static synchronized String deviceKey(Context c) {
        SharedPreferences p = prefs(c);
        String k = p.getString(K_DEVICE, null);
        if (k == null || k.length() < 22) {
            byte[] b = new byte[18];
            new SecureRandom().nextBytes(b);
            k = Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            p.edit().putString(K_DEVICE, k).apply();
        }
        return k;
    }

    /** The last prayer-time data received from the app, or null before the first sync. */
    public static JSONObject data(Context c) {
        String s = prefs(c).getString(K_DATA, null);
        if (s == null) return null;
        try { return new JSONObject(s); } catch (Exception e) { return null; }
    }

    static void save(Context c, String json) {
        prefs(c).edit().putString(K_DATA, json).putLong(K_FETCHED, System.currentTimeMillis()).commit();
    }

    public static long fetchedAt(Context c) {
        return prefs(c).getLong(K_FETCHED, 0);
    }

    /** Fetches the latest data from the Safa server. Blocking: call it off the main thread. */
    public static boolean fetch(Context c) {
        HttpURLConnection con = null;
        try {
            String host = c.getString(R.string.hostName);
            URL url = new URL("https://" + host + "/api/index.php?r=widget_get&dk=" + deviceKey(c));
            con = (HttpURLConnection) url.openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setUseCaches(false);
            con.setRequestProperty("Accept", "application/json");
            int code = con.getResponseCode();
            if (code != 200) {
                if (code == 404) prefs(c).edit().putLong(K_FETCHED, System.currentTimeMillis()).apply(); // not synced yet
                return false;
            }
            InputStream in = con.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 512 * 1024) return false;
            }
            in.close();
            JSONObject res = new JSONObject(out.toString("UTF-8"));
            JSONObject data = res.optJSONObject("data");
            if (data == null || data.optJSONArray("days") == null) return false;
            save(c, data.toString());
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
