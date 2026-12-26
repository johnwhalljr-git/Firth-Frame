package com.firth.frame.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches local weather based on the TV's internet connection IP
 * using GeoJS (IP geolocation) + Open-Meteo (free, no API key),
 * cached for 30 minutes to minimize network/memory overhead.
 */
public final class WeatherRepository {

    public interface Callback {
        void onWeather(String formattedWeather, int wmoCode);
    }

    private static final String PREFS_NAME = "firth_frame_weather";
    private static final String KEY_TEXT = "weather_text";
    private static final String KEY_CODE = "weather_code";
    private static final String KEY_TS = "weather_ts";
    private static final long CACHE_TTL_MS = 30L * 60L * 1000L;

    private static volatile WeatherRepository instance;

    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static WeatherRepository getInstance(Context context) {
        if (instance == null) {
            synchronized (WeatherRepository.class) {
                if (instance == null) {
                    instance = new WeatherRepository(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private WeatherRepository(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void getWeatherAsync(Callback callback) {
        String cached = prefs.getString(KEY_TEXT, null);
        int cachedCode = prefs.getInt(KEY_CODE, 0);
        long age = System.currentTimeMillis() - prefs.getLong(KEY_TS, 0L);
        if (cached != null && age < CACHE_TTL_MS) {
            mainHandler.post(() -> callback.onWeather(cached, cachedCode));
            return;
        }
        if (cached != null) {
            // Show stale weather immediately while refreshing quietly
            mainHandler.post(() -> callback.onWeather(cached, cachedCode));
        }
        executor.execute(() -> {
            try {
                JSONObject geo = new JSONObject(fetchJson("https://get.geojs.io/v1/ip/geo.json"));
                String lat = geo.optString("latitude", "");
                String lon = geo.optString("longitude", "");
                String city = geo.optString("city", "").trim();
                if (lat.isEmpty() || lon.isEmpty()) return;

                String weatherUrl = String.format(
                        Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s&current=temperature_2m,weather_code&temperature_unit=fahrenheit",
                        lat, lon
                );
                JSONObject weather = new JSONObject(fetchJson(weatherUrl));
                JSONObject current = weather.getJSONObject("current");
                int tempF = (int) Math.round(current.getDouble("temperature_2m"));
                int code = current.optInt("weather_code", 0);

                String cond = describeWmoCode(code);
                String formatted = city.isEmpty()
                        ? tempF + "°  " + cond
                        : tempF + "°  " + cond + " • " + city;

                prefs.edit()
                        .putString(KEY_TEXT, formatted)
                        .putInt(KEY_CODE, code)
                        .putLong(KEY_TS, System.currentTimeMillis())
                        .apply();

                mainHandler.post(() -> callback.onWeather(formatted, code));
            } catch (Exception ignored) {
                // Keep quiet if offline
            }
        });
    }

    public static String describeWmoCode(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly Cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Foggy";
        if (code >= 51 && code <= 57) return "Drizzle";
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return "Rain";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "Snow";
        if (code >= 95) return "Storms";
        return "Fair";
    }

    private static String fetchJson(String urlString) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", "FirthFrame/1.0");
        try {
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                throw new IllegalStateException("HTTP " + conn.getResponseCode());
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}
