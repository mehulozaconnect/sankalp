package com.mehul.sankalp;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** The rotating insight card under the widget calendar: weather, air, UV, daylight, forecast, your tasks and the rupee. */
public class Insights {
    /** One card: a title line, a corner note, the series to draw, its labels, a takeaway line. */
    static final class Card {
        String title, sub; String[] lines; double[] v; String[] labels; int now = -1; boolean bars; int color; Double lo, hi;
        Card(String title, String sub, double[] v, String[] labels, int now, boolean bars, int color) { this.title = title; this.sub = sub; this.v = v; this.labels = labels; this.now = now; this.bars = bars; this.color = color; }
    }

    // ---------- fetching (about every 45 minutes; the rupee every 6 hours) ----------
    static void refresh(Context ctx, boolean force) {
        SharedPreferences p = Api.p(ctx);
        long now = System.currentTimeMillis();
        if (force || now - p.getLong("insWxAt", 0) > 45 * 60000L) {
            try {
                String u = "https://api.open-meteo.com/v1/forecast?" + Place.query(ctx)
                        + "&current=temperature_2m,weather_code&hourly=temperature_2m,precipitation_probability,uv_index"
                        + "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max&timezone=Asia%2FKolkata&forecast_days=7";
                String s = Api.http("GET", u, null, null, null);
                new JSONObject(s);
                String pl = Place.name(ctx);
                if (!pl.equals(p.getString("insPl", ""))) p.edit().remove("insAq").apply(); // never show the last town's air here
                p.edit().putString("insWx", s).putString("insPl", pl).putLong("insWxAt", now).apply();
            } catch (Exception ignored) { }
            try {
                String u = "https://air-quality-api.open-meteo.com/v1/air-quality?" + Place.query(ctx) + "&hourly=us_aqi&timezone=Asia%2FKolkata&forecast_days=1";
                String s = Api.http("GET", u, null, null, null);
                new JSONObject(s);
                p.edit().putString("insAq", s).apply();
            } catch (Exception ignored) { }
        }
        if (force || now - p.getLong("insMtAt", 0) > 2 * 3600000L) {
            try {
                double au = new JSONObject(Api.http("GET", "https://api.gold-api.com/price/XAU", null, null, null)).getDouble("price");
                double ag = new JSONObject(Api.http("GET", "https://api.gold-api.com/price/XAG", null, null, null)).getDouble("price");
                String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
                JSONObject h = json(ctx, "insMt");
                h.put(day, new JSONArray().put(au).put(ag));
                java.util.List<String> ks = new ArrayList<>(); java.util.Iterator<String> it = h.keys(); while (it.hasNext()) ks.add(it.next());
                java.util.Collections.sort(ks);
                for (int i = 0; i < ks.size() - 30; i++) h.remove(ks.get(i));
                p.edit().putString("insMt", h.toString()).putLong("insMtAt", now).apply();
            } catch (Exception ignored) { }
        }
        if (force || now - p.getLong("insFxAt", 0) > 6 * 3600000L) {
            try {
                Calendar c = Calendar.getInstance(); c.add(Calendar.DAY_OF_MONTH, -32);
                String from = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
                String s = Api.http("GET", "https://api.frankfurter.app/" + from + "..?from=USD&to=INR", null, null, null);
                new JSONObject(s);
                p.edit().putString("insFx", s).putLong("insFxAt", now).apply();
            } catch (Exception ignored) { }
        }
    }

    static JSONObject json(Context ctx, String key) { try { return new JSONObject(Api.p(ctx).getString(key, "{}")); } catch (Exception e) { return new JSONObject(); } }

    static String hh(int h) { int x = h % 12 == 0 ? 12 : h % 12; return x + (h < 12 || h == 24 ? " am" : " pm"); }
    static String hs(int h) { int x = h % 12 == 0 ? 12 : h % 12; return x + (h < 12 || h == 24 ? "a" : "p"); }

    // ---------- the cards ----------
    static List<Card> cards(Context ctx) {
        List<Card> out = new ArrayList<>();
        Calendar now = Calendar.getInstance();
        int hr = now.get(Calendar.HOUR_OF_DAY);
        JSONObject wx = json(ctx, "insWx");
        JSONObject hourly = wx.optJSONObject("hourly"), daily = wx.optJSONObject("daily"), cur = wx.optJSONObject("current");
        try {
            if (hourly != null && cur != null) {
                JSONArray T = hourly.getJSONArray("temperature_2m"), P = hourly.getJSONArray("precipitation_probability"), U = hourly.getJSONArray("uv_index");
                // 1. temperature 6 am to midnight
                double[] t = new double[19]; int peakH = 6; double peak = -99;
                for (int i = 0; i < 19; i++) { t[i] = T.optDouble(6 + i); if (t[i] > peak) { peak = t[i]; peakH = 6 + i; } }
                String[] look = DayWidget.wxLook(cur.optInt("weather_code"));
                double tl = t[18];
                Card c1 = new Card(look[0] + " " + Math.round(cur.optDouble("temperature_2m")) + "° " + look[1] + Place.tag(ctx),
                        "Peaks " + Math.round(peak) + "° at " + hh(peakH) + " · " + Math.round(tl) + "° by midnight", t, new String[] { "6a", "12p", "6p", "12a" }, clamp(hr - 6, 0, 18), false, 0xFFFFB45C);
                out.add(c1);
                // 2. rain by hour
                double[] r = new double[19]; int maxH = 6; double mx = 0;
                for (int i = 0; i < 19; i++) { r[i] = P.optDouble(6 + i, 0); if (r[i] > mx) { mx = r[i]; maxH = 6 + i; } }
                Card c2 = new Card("☔ Rain" + Place.tag(ctx), mx < 15 ? "Dry day — no umbrella needed" : Math.round(mx) + "% chance around " + hh(maxH) + (mx >= 40 ? " — carry an umbrella" : ""), r, new String[] { "6a", "12p", "6p", "12a" }, clamp(hr - 6, 0, 18), true, 0xFF7FB4FF);
                c2.lo = 0.0; c2.hi = 100.0;
                out.add(c2);
                // 4. UV 7 am to 6 pm
                double[] uv = new double[12]; int hs = -1, he = -1; double umax = 0;
                for (int i = 0; i < 12; i++) { uv[i] = U.optDouble(7 + i, 0); umax = Math.max(umax, uv[i]); if (uv[i] >= 6) { if (hs < 0) hs = 7 + i; he = 7 + i; } }
                int uNow = (int) Math.round(U.optDouble(hr, 0));
                Card c4 = new Card("🔆 UV index · " + uNow, hs < 0 ? "Low today · peak " + Math.round(umax) : "High from " + hh(hs) + " to " + hh(he + 1) + " — sunscreen if outside", uv, new String[] { "7a", "10a", "1p", "5p" }, clamp(hr - 7, 0, 11), false, 0xFFFFD36B);
                c4.lo = 0.0;
                out.add(c4);
            }
        } catch (Exception ignored) { }
        // 3. air quality
        try {
            JSONArray A = json(ctx, "insAq").getJSONObject("hourly").getJSONArray("us_aqi");
            double[] a = new double[24]; int best = 6; double bv = 999;
            for (int i = 0; i < 24; i++) { a[i] = A.optDouble(i, 0); if (i >= 6 && i <= 21 && a[i] < bv) { bv = a[i]; best = i; } }
            int an = (int) Math.round(a[hr]);
            String lvl = an <= 50 ? "Good" : an <= 100 ? "Moderate" : an <= 150 ? "Unhealthy for sensitive" : an <= 200 ? "Unhealthy" : "Very unhealthy";
            out.add(new Card("🌫️ Air · " + an + Place.tag(ctx), lvl + " · cleanest around " + hh(best), a, new String[] { "12a", "6a", "12p", "6p" }, hr, false, 0xFFC9A3FF));
        } catch (Exception ignored) { }
        // 5. daylight and 6. week forecast
        try {
            if (daily != null) {
                String sr = daily.getJSONArray("sunrise").optString(0), ss = daily.getJSONArray("sunset").optString(0);
                int srm = mins(sr), ssm = mins(ss), nm = hr * 60 + now.get(Calendar.MINUTE);
                double[] arc = new double[13]; for (int i = 0; i < 13; i++) arc[i] = Math.sin(Math.PI * i / 12.0);
                int left = Math.max(0, ssm - nm);
                String sub = nm < srm ? "Sunrise " + clock(srm) + " · sunset " + clock(ssm) : left > 0 ? "Sunset " + clock(ssm) + " · " + (left / 60) + " h " + (left % 60) + " m of light left" : "Sun set at " + clock(ssm) + " · rises " + clock(mins(daily.getJSONArray("sunrise").optString(1)));
                int pos = clamp((int) Math.round(12.0 * (nm - srm) / Math.max(1, ssm - srm)), 0, 12);
                Card c5 = new Card("🌅 Daylight" + Place.tag(ctx), sub, arc, new String[] { clock(srm), "noon", clock(ssm) }, pos, false, 0xFFFF9F7A);
                c5.lo = 0.0;
                out.add(c5);
                JSONArray mx = daily.getJSONArray("temperature_2m_max"), mn = daily.getJSONArray("temperature_2m_min"), tm = daily.getJSONArray("time");
                double[] f = new double[7]; String[] lab = new String[] { "", "", "" };
                int hiI = 0, loI = 0;
                for (int i = 0; i < 7; i++) { f[i] = mx.optDouble(i); if (f[i] > f[hiI]) hiI = i; if (mn.optDouble(i) < mn.optDouble(loI)) loI = i; }
                lab[0] = dayShort(tm.optString(0)); lab[1] = dayShort(tm.optString(3)); lab[2] = dayShort(tm.optString(6));
                out.add(new Card("🌙 7-day forecast", "Warmest " + dayShort(tm.optString(hiI)) + " " + Math.round(f[hiI]) + "° · coolest night " + dayShort(tm.optString(loI)) + " " + Math.round(mn.optDouble(loI)) + "°", f, lab, 0, false, 0xFFFFB45C));
            }
        } catch (Exception ignored) { }
        // 7. week ahead from Dayline
        try {
            JSONArray a = DayWidget.cached(ctx);
            double[] wk = new double[7]; String[] names = new String[7];
            SimpleDateFormat k = new SimpleDateFormat("yyyy-MM-dd", Locale.US), d = new SimpleDateFormat("EEE", Locale.getDefault());
            Calendar c = Calendar.getInstance();
            for (int i = 0; i < 7; i++) {
                String key = k.format(c.getTime()); names[i] = i == 0 ? "Today" : d.format(c.getTime());
                for (int j = 0; j < a.length(); j++) { JSONObject t = a.optJSONObject(j); if (t != null && !t.optBoolean("done") && key.equals(t.optString("date"))) wk[i]++; }
                c.add(Calendar.DAY_OF_MONTH, 1);
            }
            int bi = 0; for (int i = 1; i < 7; i++) if (wk[i] > wk[bi]) bi = i;
            double sum = 0; for (double x : wk) sum += x;
            Card c7 = new Card("📅 Week ahead · " + Math.round(sum) + " tasks", wk[bi] == 0 ? "Nothing planned yet this week" : (bi == 0 ? "Today" : names[bi]) + " is your busiest — " + Math.round(wk[bi]) + " tasks", wk, new String[] { names[0], names[3], names[6] }, 0, true, 0xFFFFB45C);
            c7.lo = 0.0;
            out.add(c7);
        } catch (Exception ignored) { }
        // 8. done per day, last 14 days, and 9. overdue trend
        try {
            JSONObject h = new JSONObject(Api.p(ctx).getString("wHist", "{}")), od = new JSONObject(Api.p(ctx).getString("wOd", "{}"));
            double[] dn = new double[14], ov = new double[7]; int have = 0, haveO = 0; double s7 = 0, p7 = 0;
            for (int i = 0; i < 14; i++) { String key = Sync.day(Sync.midnight(i - 13) + 3600000L); if (h.has(key)) have++; dn[i] = h.optInt(key, 0); if (i >= 7) s7 += dn[i]; else p7 += dn[i]; }
            for (int i = 0; i < 7; i++) { String key = Sync.day(Sync.midnight(i - 6) + 3600000L); if (od.has(key)) haveO++; ov[i] = od.optInt(key, 0); }
            if (have >= 3) {
                String trend = p7 == 0 ? "" : " · " + (s7 >= p7 ? "up " : "down ") + Math.round(Math.abs(s7 - p7) * 100 / p7) + "% on last week";
                Card c8 = new Card("✅ Done, last 14 days", "Avg " + Math.round(s7 / 7.0) + " a day" + trend, dn, new String[] { "2 wk", "1 wk", "today" }, 13, false, 0xFF5BD39A);
                c8.lo = 0.0; out.add(c8);
            }
            if (haveO >= 3) {
                Card c9 = new Card("⏳ Overdue · " + Math.round(ov[6]), ov[6] < ov[0] ? "Down from " + Math.round(ov[0]) + " a week ago — keep going" : ov[6] > ov[0] ? "Up from " + Math.round(ov[0]) + " a week ago — clear one today" : "Steady this week", ov, new String[] { "7d", "today" }, 6, false, 0xFFFF8A80);
                c9.lo = 0.0; out.add(c9);
            }
        } catch (Exception ignored) { }
        // 10. USD to INR
        try {
            JSONObject rates = json(ctx, "insFx").getJSONObject("rates");
            List<String> days = new ArrayList<>(); java.util.Iterator<String> it = rates.keys(); while (it.hasNext()) days.add(it.next());
            java.util.Collections.sort(days);
            if (days.size() >= 5) {
                double[] fx = new double[days.size()]; int lo = 0, hi = 0;
                for (int i = 0; i < fx.length; i++) { fx[i] = rates.getJSONObject(days.get(i)).optDouble("INR"); if (fx[i] < fx[lo]) lo = i; if (fx[i] > fx[hi]) hi = i; }
                double last = fx[fx.length - 1], first = fx[0];
                String sub = (last >= first ? "Up " : "Down ") + String.format(Locale.US, "%.2f", Math.abs(last - first)) + " in 30 days · high " + String.format(Locale.US, "%.2f", fx[hi]);
                out.add(new Card("💱 USD → INR · " + String.format(Locale.US, "%.2f", last), sub, fx, new String[] { "30d", "15d", "today" }, fx.length - 1, false, 0xFF8FD3FF));
            }
        } catch (Exception ignored) { }
        // 11-12. Gold and silver (India estimate: world price + 6% duty + 3% GST)
        try {
            JSONObject h = json(ctx, "insMt");
            JSONObject rates = json(ctx, "insFx").optJSONObject("rates");
            double inr = 0;
            if (rates != null) { List<String> d = new ArrayList<>(); java.util.Iterator<String> it = rates.keys(); while (it.hasNext()) d.add(it.next()); java.util.Collections.sort(d); if (!d.isEmpty()) inr = rates.getJSONObject(d.get(d.size() - 1)).optDouble("INR"); }
            List<String> ks = new ArrayList<>(); java.util.Iterator<String> it = h.keys(); while (it.hasNext()) ks.add(it.next()); java.util.Collections.sort(ks);
            if (inr > 0 && !ks.isEmpty()) {
                double k = inr / 31.1035 * 1.06 * 1.03;
                for (int m = 0; m < 2; m++) {
                    double unit = m == 0 ? 10 : 1000;
                    int n = Math.max(2, ks.size());
                    double[] v = new double[n];
                    for (int i = 0; i < n; i++) v[i] = h.getJSONArray(ks.get(Math.min(i, ks.size() - 1))).getDouble(m) * k * unit;
                    double last = v[n - 1], first = v[0];
                    String price = "₹" + String.format(new Locale("en", "IN"), "%,d", Math.round(last));
                    String sub = ks.size() < 2 ? (m == 0 ? "24K per 10 g" : "per kg") + " · India estimate · trend builds daily"
                            : (last >= first ? "Up " : "Down ") + "₹" + String.format(new Locale("en", "IN"), "%,d", Math.round(Math.abs(last - first))) + " in " + (ks.size() - 1) + " days · " + (m == 0 ? "24K, 10 g" : "1 kg");
                    out.add(new Card(m == 0 ? "🪙 Gold · " + price : "🥈 Silver · " + price, sub, v, new String[] { ks.size() + "d", "today" }, n - 1, false, m == 0 ? 0xFFFFD36B : 0xFFD9DEE8));
                }
            }
        } catch (Exception ignored) { }
        // 13. Panchang: day tithi + choghadiya (👹 Rahu Kaal, ❌ Vaar Vela / Kaal Vela)
        try {
            JSONObject dl = json(ctx, "insWx").getJSONObject("daily");
            JSONArray sr = dl.getJSONArray("sunrise"), ss = dl.getJSONArray("sunset");
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            iso.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
            long tNowMs = System.currentTimeMillis(), day = 86400000L;
            long rise = iso.parse(sr.getString(0)).getTime(), set = iso.parse(ss.getString(0)).getTime(), rise2 = iso.parse(sr.getString(1)).getTime();
            long a, b; boolean night; int wd;
            java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
            if (tNowMs < rise) { a = set - day; b = rise; night = true; cal.setTimeInMillis(rise - day); }
            else if (tNowMs < set) { a = rise; b = set; night = false; cal.setTimeInMillis(rise); }
            else { a = set; b = rise2; night = true; cal.setTimeInMillis(rise); }
            wd = cal.get(java.util.Calendar.DAY_OF_WEEK) - 1; // 0 = Sunday
            String[] CN = { "Udveg", "Char", "Labh", "Amrit", "Kaal", "Shubh", "Rog" };
            String[] CQ = { "Bad", "Neutral", "Gain", "Best", "Loss", "Good", "Evil" };
            int[] dayStart = { 0, 3, 6, 2, 5, 1, 4 };          // Sun Udveg, Mon Amrit, Tue Rog, Wed Labh, Thu Shubh, Fri Char, Sat Kaal
            int[] nOrder = { 5, 3, 1, 6, 4, 2, 0 };             // Shubh Amrit Char Rog Kaal Labh Udveg
            int[] nStart = { 0, 2, 4, 6, 1, 3, 5 };             // index into nOrder: Sun Shubh, Mon Char, Tue Kaal, Wed Udveg, Thu Amrit, Fri Rog, Sat Labh
            int[] rahu = { 8, 2, 7, 5, 6, 4, 3 }, kaalV = { 5, 2, 6, 3, 7, 4, 1 }, vaarV = { 4, 7, 2, 5, 8, 3, 6 };
            double len = (b - a) / 8.0;
            int cg = (int) Math.min(7, Math.max(0, (tNowMs - a) / len));
            SimpleDateFormat hm = new SimpleDateFormat("h:mm", Locale.ENGLISH), ap = new SimpleDateFormat("h:mm a", Locale.ENGLISH);
            List<String> L = new ArrayList<>();
            for (int i = cg; i < 8 && L.size() < 1; i++) {
                int ci = night ? nOrder[(nStart[wd] + i) % 7] : (dayStart[wd] + i) % 7;
                long s0 = a + Math.round(i * len), s1 = a + Math.round((i + 1) * len);
                String mark = "";
                if (!night && i + 1 == rahu[wd]) mark += " 👹";
                if (!night && (i + 1 == kaalV[wd] || i + 1 == vaarV[wd])) mark += " ❌";
                String tt = hm.format(new java.util.Date(s0)) + (ap.format(new java.util.Date(s0)).endsWith("AM") ? "a" : "p");
                if (i == cg) Api.p(ctx).edit().putLong("insSlotEnd", s1).apply();
                L.add(CN[ci] + " · " + CQ[ci] + "|" + "till " + hm.format(new java.util.Date(s1)) + (ap.format(new java.util.Date(s1)).endsWith("AM") ? " am" : " pm") + mark);
            }
            int ti = pidx(rise, 0);
            String[] TN = { "Pratipada", "Dwitiya", "Tritiya", "Chaturthi", "Panchami", "Shashthi", "Saptami", "Ashtami", "Navami", "Dashami", "Ekadashi", "Dwadashi", "Trayodashi", "Chaturdashi" };
            String tn = ti == 14 ? "Purnima" : ti == 29 ? "Amavasya" : (ti < 15 ? "Shukla " : "Krishna ") + TN[ti % 15];
            int tNow = pidx(tNowMs, 0);
            String sub = tNow == ti ? "Tithi till " + pend(tNowMs, 0) : (tNowMs > 0 ? "" : "") + (tNow == 14 ? "Purnima" : tNow == 29 ? "Amavasya" : TN[tNow % 15]) + " now · " + (night ? "night" : "day");
            String fest = festival(rise, ti);
            if (fest != null) sub = "✨ " + fest + " · " + sub;
            Card c = new Card("🪔 " + tn, sub, new double[] { 0, 0 }, new String[0], -1, false, 0xFFFFFFFF);
            c.lines = L.toArray(new String[0]); out.add(0, c);
        } catch (Exception ignored) { }
        return out;
    }

    /** Sun, moon (tropical) and Lahiri ayanamsa in degrees. Low-precision series; a 9-minute offset matches Drik Panchang. */
    static double[] lon(long ms) {
        double d = (ms - 9 * 60000L) / 86400000.0 + 2440587.5 - 2451545.0, r = Math.PI / 180;
        double L = 280.460 + 0.9856474 * d, M = (357.528 + 0.9856003 * d) * r;
        double ls = L + 1.915 * Math.sin(M) + 0.020 * Math.sin(2 * M);
        double Lm = 218.316 + 13.176396 * d, Mm = (134.963 + 13.064993 * d) * r, D = (297.850 + 12.190749 * d) * r, F = (93.272 + 13.229350 * d) * r;
        double lm = Lm + 6.289 * Math.sin(Mm) + 1.274 * Math.sin(2 * D - Mm) + 0.658 * Math.sin(2 * D) + 0.214 * Math.sin(2 * Mm) - 0.186 * Math.sin(M)
                - 0.059 * Math.sin(2 * D - 2 * Mm) - 0.057 * Math.sin(2 * D - M - Mm) + 0.053 * Math.sin(2 * D + Mm) + 0.046 * Math.sin(2 * D - M)
                + 0.041 * Math.sin(Mm - M) - 0.035 * Math.sin(D) - 0.031 * Math.sin(M + Mm) - 0.015 * Math.sin(2 * F - 2 * D) + 0.011 * Math.sin(Mm - 4 * D);
        return new double[] { nd(ls), nd(lm), 23.853 + d / 365.25 * 0.013969 };
    }
    /** Amanta month 0 = Chaitra ... 11 = Phalguna, from the sun's sidereal sign at the new moon that began it. */
    static int month(long t) {
        long x = t; double prev = nd(lon(x)[1] - lon(x)[0]);
        for (int h = 0; h < 32 * 24; h++) { x -= 3600000L; double e = nd(lon(x)[1] - lon(x)[0]); if (e > prev + 180) break; prev = e; }
        double[] a = lon(x); int sign = (int) (nd(a[0] - a[2]) / 30);
        return (sign + 1) % 12;
    }
    static String festival(long rise, int ti) {
        int m = month(rise);
        String[][] F = { { "0", "8", "Ram Navami" }, { "1", "2", "Akshaya Tritiya" }, { "3", "14", "Guru Purnima" }, { "4", "14", "Raksha Bandhan" },
            { "4", "22", "Janmashtami" }, { "5", "3", "Ganesh Chaturthi" }, { "6", "0", "Navratri begins" }, { "6", "9", "Dussehra" },
            { "6", "27", "Dhanteras" }, { "6", "29", "Diwali" }, { "7", "0", "Govardhan Puja" }, { "7", "1", "Bhai Dooj" },
            { "10", "4", "Vasant Panchami" }, { "10", "28", "Maha Shivratri" }, { "11", "14", "Holika Dahan" }, { "11", "15", "Holi" } };
        int eve = pidx(rise + 11 * 3600000L, 0);
        if (m == 6 && eve == 29 && ti != 29) return "Diwali";
        if (m == 11 && eve == 14 && ti != 14) return "Holika Dahan";
        for (String[] f : F) if (Integer.parseInt(f[0]) == m && Integer.parseInt(f[1]) == ti) return f[2];
        if (ti == 10 || ti == 25) return "Ekadashi";
        if (ti == 14) return "Purnima";
        if (ti == 29) return "Amavasya";
        if (ti == 18) return "Sankashti Chaturthi";
        if (ti == 12 || ti == 27) return "Pradosh";
        return null;
    }
    static double nd(double x) { x %= 360; return x < 0 ? x + 360 : x; }
    /** 0 tithi (0-29), 1 nakshatra, 2 yoga (0-26), 3 karana (0-59). */
    static int pidx(long t, int k) {
        double[] a = lon(t);
        if (k == 0) return (int) (nd(a[1] - a[0]) / 12);
        if (k == 1) return (int) (nd(a[1] - a[2]) / (360 / 27.0));
        if (k == 2) return (int) (nd(a[0] + a[1] - 2 * a[2]) / (360 / 27.0));
        return (int) (nd(a[1] - a[0]) / 6);
    }
    static String pend(long t0, int k) {
        int i = pidx(t0, k); long e = t0;
        while (e - t0 < 3 * 86400000L && pidx(e, k) == i) e += 10 * 60000L;
        e -= 10 * 60000L; while (pidx(e, k) == i) e += 60000L;
        java.util.Calendar a = java.util.Calendar.getInstance(), b = java.util.Calendar.getInstance(); b.setTimeInMillis(e);
        String tm = new SimpleDateFormat("h:mm a", Locale.ENGLISH).format(b.getTime()).toLowerCase(Locale.ENGLISH);
        return a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR) ? tm : tm + " " + new SimpleDateFormat("EEE", Locale.ENGLISH).format(b.getTime());
    }

    static int clamp(int v, int a, int b) { return Math.max(a, Math.min(b, v)); }
    static int mins(String iso) { try { String t = iso.substring(iso.indexOf('T') + 1); return Integer.parseInt(t.substring(0, 2)) * 60 + Integer.parseInt(t.substring(3, 5)); } catch (Exception e) { return 0; } }
    static String clock(int m) { int h = m / 60, mm = m % 60; return (h % 12 == 0 ? 12 : h % 12) + ":" + (mm < 10 ? "0" : "") + mm + (h < 12 ? "a" : "p"); }
    static String dayShort(String ymd) { try { return new SimpleDateFormat("EEE", Locale.getDefault()).format(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(ymd)); } catch (Exception e) { return ""; } }

    /** Which card to show: moves on every 30 minutes, or when tapped. */
    static int index(Context ctx, int n, boolean next) {
        SharedPreferences p = Api.p(ctx);
        int i = p.getInt("insIdx2", 0);
        if (next) { i = (i + 1) % Math.max(1, n); p.edit().putInt("insIdx2", i).apply(); }
        return n == 0 ? 0 : i % n;
    }

    // ---------- drawing ----------
    static Bitmap draw(Card c, int wpx, int hpx, float dens) {
        Bitmap b = Bitmap.createBitmap(Math.max(60, wpx), Math.max(30, hpx), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        if (c.lines != null && c.lines.length == 1) {
            String[] pr = c.lines[0].split("\\|", 2);
            Paint l = new Paint(Paint.ANTI_ALIAS_FLAG); l.setTextSize(17 * dens); l.setFakeBoldText(true); l.setColor(0xFFFFB45C);
            Paint r = new Paint(Paint.ANTI_ALIAS_FLAG); r.setTextSize(14 * dens); r.setColor(0xFFFFFFFF);
            float gap = 6 * dens, h1 = 17 * dens, h2 = 14 * dens, y1 = (hpx - h1 - h2 - gap) / 2f + h1 * 0.85f, y2 = y1 + gap + h2;
            cv.drawText(android.text.TextUtils.ellipsize(pr[0], new android.text.TextPaint(l), wpx - 4 * dens, android.text.TextUtils.TruncateAt.END).toString(), 0, y1, l);
            if (pr.length > 1) cv.drawText(android.text.TextUtils.ellipsize(pr[1], new android.text.TextPaint(r), wpx - 4 * dens, android.text.TextUtils.TruncateAt.END).toString(), 0, y2, r);
            return b;
        }
        if (c.lines != null) {
            float lh = c.lines.length == 1 ? hpx : hpx / (float) Math.max(3, c.lines.length);
            for (int i = 0; i < c.lines.length; i++) {
                String[] pr = c.lines[i].split("\\|", 2);
                Paint l = new Paint(Paint.ANTI_ALIAS_FLAG), r = new Paint(Paint.ANTI_ALIAS_FLAG);
                float ts = (c.lines.length == 1 ? 18f : i == 0 ? 13f : 12f) * dens;
                l.setTextSize(ts); r.setTextSize(ts);
                l.setColor(i == 0 ? 0xFFFFB45C : 0xFFCFC4DE); r.setColor(i == 0 ? 0xFFFFFFFF : 0xFFCFC4DE);
                if (i == 0) { l.setFakeBoldText(true); r.setFakeBoldText(true); }
                float y = c.lines.length == 1 ? hpx / 2f + ts * 0.35f : lh * i + lh * 0.72f;
                String rt = pr.length > 1 ? pr[1] : "";
                r.setTextAlign(Paint.Align.RIGHT);
                cv.drawText(rt, wpx - 2 * dens, y, r);
                float room = wpx - 2 * dens - r.measureText(rt) - 8 * dens;
                cv.drawText(android.text.TextUtils.ellipsize(pr[0], new android.text.TextPaint(l), room, android.text.TextUtils.TruncateAt.END).toString(), 0, y, l);
            }
            return b;
        }
        float lab = 11 * dens, top = 6 * dens, bot = hpx - lab - 4 * dens, left = 4 * dens, right = wpx - 6 * dens;
        int n = c.v.length;
        double lo = c.lo != null ? c.lo : Double.MAX_VALUE, hi = c.hi != null ? c.hi : -Double.MAX_VALUE;
        for (double x : c.v) { if (c.lo == null) lo = Math.min(lo, x); if (c.hi == null) hi = Math.max(hi, x); }
        if (hi - lo < 1e-6) hi = lo + 1;
        if (c.lo == null) { double pad = (hi - lo) * 0.15; lo -= pad; hi += pad; }
        float[] xs = new float[n], ys = new float[n];
        for (int i = 0; i < n; i++) { xs[i] = left + (right - left) * (n == 1 ? 0.5f : i / (float) (n - 1)); ys[i] = (float) (top + (hi - c.v[i]) / (hi - lo) * (bot - top)); }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (c.bars) {
            float bw = Math.min(14 * dens, (right - left) / n * 0.6f);
            for (int i = 0; i < n; i++) {
                p.setColor(c.color); p.setAlpha(i == c.now ? 255 : 110);
                float y = Math.min(ys[i], bot - 3 * dens);
                cv.drawRoundRect(new RectF(xs[i] - bw / 2, y, xs[i] + bw / 2, bot), 4 * dens, 4 * dens, p);
            }
        } else {
            Path line = new Path();
            line.moveTo(xs[0], ys[0]);
            for (int i = 1; i < n; i++) { float cx = (xs[i - 1] + xs[i]) / 2; line.cubicTo(cx, ys[i - 1], cx, ys[i], xs[i], ys[i]); }
            Path area = new Path(line); area.lineTo(xs[n - 1], bot); area.lineTo(xs[0], bot); area.close();
            p.setShader(new LinearGradient(0, top, 0, bot, (c.color & 0x00FFFFFF) | 0x66000000, c.color & 0x00FFFFFF, Shader.TileMode.CLAMP));
            cv.drawPath(area, p);
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.4f * dens); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(c.color);
            cv.drawPath(line, p);
            if (c.now >= 0 && c.now < n) {
                p.setStyle(Paint.Style.STROKE); p.setColor(0x55FFFFFF); p.setStrokeWidth(1 * dens);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[] { 2 * dens, 3 * dens }, 0));
                cv.drawLine(xs[c.now], top - 2 * dens, xs[c.now], bot, p);
                p.setPathEffect(null);
                p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); cv.drawCircle(xs[c.now], ys[c.now], 4 * dens, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f * dens); p.setColor(c.color); cv.drawCircle(xs[c.now], ys[c.now], 4 * dens, p);
            }
        }
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG); t.setColor(0xFFA898BA); t.setTextSize(9.5f * dens);
        int L = c.labels.length;
        for (int i = 0; i < L; i++) {
            float x = left + (right - left) * (L == 1 ? 0 : i / (float) (L - 1));
            t.setTextAlign(i == 0 ? Paint.Align.LEFT : i == L - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            cv.drawText(c.labels[i], i == L - 1 ? right : x, hpx - 2 * dens, t);
        }
        return b;
    }
}
