package com.mehul.sankalp;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Where the phone is, roughly (about 1 km), so weather, rain, air, sunrise and panchang are for the right place. Mumbai until the phone says otherwise. */
public class Place {
    static boolean coarse(Context c) { return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED; }
    /** The widget updates in the background, so Android needs "Allow all the time". */
    static boolean always(Context c) { return coarse(c) && (Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED); }

    static String query(Context c) { SharedPreferences p = Api.p(c); return "latitude=" + p.getString("plLat", "19.08") + "&longitude=" + p.getString("plLon", "72.88"); }
    static String name(Context c) { return Api.p(c).getString("plName", "Mumbai"); }
    /** " · Falna": the place the saved weather belongs to. */
    static String tag(Context c) { String n = Api.p(c).getString("insPl", ""); if (n.length() > 14) n = n.substring(0, 13).trim() + "…"; return n.isEmpty() ? "" : " · " + n; }

    /** Call off the main thread. If the phone has moved more than 3 km, the saved weather is marked old so it is fetched again. */
    static synchronized void update(Context ctx) {
        if (!coarse(ctx)) return;
        SharedPreferences p = Api.p(ctx);
        try {
            Location l = find(ctx);
            if (l != null) {
                boolean first = !p.contains("plLat"); float[] d = new float[1];
                if (!first) Location.distanceBetween(Double.parseDouble(p.getString("plLat", "0")), Double.parseDouble(p.getString("plLon", "0")), l.getLatitude(), l.getLongitude(), d);
                if (first || d[0] > 3000) {
                    p.edit().putString("plLat", String.format(Locale.US, "%.2f", l.getLatitude())).putString("plLon", String.format(Locale.US, "%.2f", l.getLongitude()))
                            .putString("plName", "").remove("insWxAt").remove("wxAt").apply();
                }
            }
            if (p.contains("plLat") && p.getString("plName", "").isEmpty()) {
                String n = town(ctx, Double.parseDouble(p.getString("plLat", "0")), Double.parseDouble(p.getString("plLon", "0")));
                if (!n.isEmpty()) p.edit().putString("plName", n).remove("insWxAt").apply();
            }
        } catch (Exception ignored) { }
    }

    private static Location find(Context ctx) {
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        for (String pr : lm.getProviders(true)) try { Location l = lm.getLastKnownLocation(pr); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; } catch (SecurityException | IllegalArgumentException ignored) { }
        if (best != null && System.currentTimeMillis() - best.getTime() < 30 * 60000L) return best;
        String pr = null;
        for (String k : new String[] { LocationManager.NETWORK_PROVIDER, "fused" }) if (pr == null && lm.getAllProviders().contains(k) && lm.isProviderEnabled(k)) pr = k;
        if (pr == null) return best;
        final Location[] got = new Location[1]; final CountDownLatch wait = new CountDownLatch(1);
        try {
            if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(pr, null, Runnable::run, l -> { got[0] = l; wait.countDown(); });
            else lm.requestSingleUpdate(pr, new LocationListener() {
                @Override public void onLocationChanged(Location l) { got[0] = l; wait.countDown(); }
                @Override public void onStatusChanged(String s, int i, Bundle b) { }
                @Override public void onProviderEnabled(String s) { }
                @Override public void onProviderDisabled(String s) { }
            }, Looper.getMainLooper());
            wait.await(4, TimeUnit.SECONDS);
        } catch (SecurityException | IllegalArgumentException | InterruptedException ignored) { }
        return got[0] != null ? got[0] : best;
    }

    private static String town(Context ctx, double lat, double lon) {
        try {
            List<Address> a = new Geocoder(ctx, Locale.ENGLISH).getFromLocation(lat, lon, 3);
            if (a == null) return "";
            for (Address x : a) if (x.getLocality() != null) return x.getLocality();
            for (Address x : a) if (x.getSubAdminArea() != null) return x.getSubAdminArea();
        } catch (Exception ignored) { }
        return "";
    }

    /** Everything on the widget that depends on where you are. Call off the main thread. */
    static void refreshAll(Context ctx) {
        update(ctx);
        try { DayWidget.weather(ctx, false); } catch (Exception ignored) { }
        try { Insights.refresh(ctx, false); } catch (Exception ignored) { }
    }
}
