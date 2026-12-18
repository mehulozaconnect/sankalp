package com.mehul.sankalp;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Home screen widget: this month on the left with weather under it, today's Dayline tasks on the right. Tap a ring to mark done, + to add a task. */
public class DayWidget extends AppWidgetProvider {
    static final String ACT_MON = "com.mehul.sankalp.W_MON", ACT_TOGGLE = "com.mehul.sankalp.W_TOGGLE", ACT_REFRESH = "com.mehul.sankalp.W_REFRESH", ACT_NEXT = "com.mehul.sankalp.W_NEXT", ACT_SYNC = "com.mehul.sankalp.W_SYNC";
    static final int INK = 0xFFFFFFFF, PAST = 0xFF7D6E93, WHITE = 0xFF2A1730, RED = 0xFFFF9B8F, ACC = 0xFFFFD7A8;
    // Malad West, Mumbai
    static final String WX_URL = "https://api.open-meteo.com/v1/forecast?latitude=19.187&longitude=72.848&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=Asia%2FKolkata&forecast_days=1";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        render(ctx);
        final Context app = ctx.getApplicationContext();
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { weather(app, false); } catch (Exception ignored) { }
            try { Insights.refresh(app, false); } catch (Exception ignored) { }
            try { if (Api.linked(app)) { cache(app, Api.list(app, "task")); cacheProjects(app); } } catch (Exception ignored) { }
            render(app);
            pr.finish();
        }).start();
    }

    @Override
    public void onReceive(Context ctx, Intent i) {
        super.onReceive(ctx, i);
        if (ACT_REFRESH.equals(i.getAction())) { render(ctx); return; }
        if (ACT_SYNC.equals(i.getAction())) {
            final Context app = ctx.getApplicationContext(); final PendingResult pr = goAsync();
            android.widget.Toast.makeText(app, "Refreshing…", android.widget.Toast.LENGTH_SHORT).show();
            new Thread(() -> { try { if (Api.linked(app)) { cache(app, Api.list(app, "task")); cacheProjects(app); } } catch (Exception ignored) { } render(app); pr.finish(); }).start();
            return;
        }
        if (ACT_NEXT.equals(i.getAction())) { Insights.index(ctx, 1000, true); render(ctx); return; }
        if (ACT_MON.equals(i.getAction())) {
            int d = i.getIntExtra("d", 0);
            SharedPreferences p = Api.p(ctx);
            int off = d == 0 ? 0 : Math.max(-24, Math.min(24, p.getInt("wMonOff", 0) + d));
            p.edit().putInt("wMonOff", off).putLong("wMonAt", System.currentTimeMillis()).apply();
            render(ctx);
            return;
        }
        if (ACT_TOGGLE.equals(i.getAction())) {
            final String id = i.getStringExtra("id");
            if (id == null) return;
            final Context app = ctx.getApplicationContext();
            final PendingResult pr = goAsync();
            new Thread(() -> { try { toggle(app, id); } catch (Exception e) { Api.p(app).edit().putString("lastErr", "Widget: " + e.getMessage()).apply(); } render(app); pr.finish(); }).start();
        }
    }

    static String today() { return Sync.day(System.currentTimeMillis()); }

    /** Keeps a small copy of the tasks the widget needs (open ones with a date, and those done today). Called after every sync. */
    static void cache(Context ctx, JSONArray tasks) {
        try {
            long d0 = Sync.midnight(0);
            JSONArray out = new JSONArray();
            // repeating tasks ticked from a notification leave a note until Dayline moves them on: count those as done here already
            java.util.Map<String, Long> pd = new java.util.HashMap<>();
            try {
                JSONArray m = Api.list(ctx, "pdone");
                for (int i = 0; i < m.length(); i++) { JSONObject v = m.getJSONObject(i).getJSONObject("d"); long at = v.optLong("at", 0); if (System.currentTimeMillis() - at < 2 * 86400000L) pd.put(v.optString("id") + "|" + v.optString("date"), at); }
            } catch (Exception ignored) { }
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject row = tasks.getJSONObject(i), t = row.getJSONObject("d");
                if (t.has("orig") && !t.isNull("orig") && !t.optBoolean("done")) continue;
                String date = t.isNull("date") ? "" : t.optString("date", "");
                boolean done = t.optBoolean("done", false);
                Long pat = pd.get(t.optString("id") + "|" + date);
                if (!done && pat != null) { done = true; t = new JSONObject(t.toString()).put("doneAt", pat); }
                if (done && t.optLong("doneAt", 0) < d0) continue;
                if (!done && date.isEmpty()) continue;
                JSONArray tg = t.optJSONArray("tags");
                out.put(new JSONObject().put("name", row.getString("name")).put("id", t.optString("id")).put("title", t.optString("title"))
                        .put("date", date).put("time", t.isNull("time") ? "" : t.optString("time", "")).put("done", done).put("doneAt", t.optLong("doneAt", 0))
                        .put("rep", !t.isNull("repeat") && t.opt("repeat") != null).put("p", t.optInt("priority", 4))
                        .put("tag", tg != null && tg.length() > 0 ? tg.optString(0) : ""));
            }
            Api.p(ctx).edit().putString("wTasks", out.toString()).apply();
        } catch (Exception ignored) { }
        render(ctx);
    }

    static JSONArray cached(Context ctx) {
        try { return new JSONArray(Api.p(ctx).getString("wTasks", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** Today's list: overdue first, then today's by time, then those done today. */
    static java.util.List<JSONObject> todayList(Context ctx) {
        String td = today();
        java.util.List<JSONObject> open = new java.util.ArrayList<>(), done = new java.util.ArrayList<>();
        JSONArray a = cached(ctx);
        JSONObject ticks = ticks(ctx);
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            if (t == null) continue;
            String d = t.optString("date", "");
            long tk = ticks.optLong(t.optString("id"), 0);
            if (tk > 0 && !t.optBoolean("done")) { try { t = new JSONObject(t.toString()).put("done", true).put("doneAt", tk); } catch (Exception ignored) { } }
            if (t.optBoolean("done")) { if (System.currentTimeMillis() - t.optLong("doneAt", 0) < 3 * 60000L) done.add(t); continue; }
            if (!d.isEmpty() && d.compareTo(td) <= 0) open.add(t);
        }
        open.sort((x, y) -> {
            String dx = x.optString("date"), dy = y.optString("date");
            if (!dx.equals(dy)) return dx.compareTo(dy);
            String tx = x.optString("time"), ty = y.optString("time");
            if (tx.isEmpty() != ty.isEmpty()) return tx.isEmpty() ? 1 : -1;
            int c = tx.compareTo(ty);
            return c != 0 ? c : Integer.compare(x.optInt("p", 4), y.optInt("p", 4));
        });
        open.addAll(done);
        return open;
    }

    /** A peek at the next 3 days when today's list is short: a heading row, then up to 5 tasks. */
    static java.util.List<JSONObject> upcoming(Context ctx, int todayOpen) {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        if (todayOpen >= 3) return out;
        String td = today(), end = Sync.day(Sync.midnight(3) + 3600000L);
        JSONArray a = cached(ctx);
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            if (t == null || t.optBoolean("done")) continue;
            String d = t.optString("date", "");
            if (d.compareTo(td) > 0 && d.compareTo(end) <= 0) out.add(t);
        }
        out.sort((x, y) -> { int c = x.optString("date").compareTo(y.optString("date")); if (c != 0) return c; String tx = x.optString("time"), ty = y.optString("time"); if (tx.isEmpty() != ty.isEmpty()) return tx.isEmpty() ? 1 : -1; return tx.compareTo(ty); });
        int cap = Math.max(1, 3 - todayOpen);
        if (out.size() > cap) out = new java.util.ArrayList<>(out.subList(0, cap));
        return out;
    }

    /** Tasks ticked on the widget today: id -> when. Wins over a cloud copy that has not caught up yet. */
    static JSONObject ticks(Context ctx) {
        try {
            JSONObject j = new JSONObject(Api.p(ctx).getString("wTick", "{}")), out = new JSONObject();
            long cut = System.currentTimeMillis() - 24 * 3600000L;
            java.util.Iterator<String> it = j.keys();
            while (it.hasNext()) { String k = it.next(); if (j.optLong(k) > cut) out.put(k, j.optLong(k)); }
            return out;
        } catch (Exception e) { return new JSONObject(); }
    }

    static void setTick(Context ctx, String id, boolean on) {
        try { JSONObject j = ticks(ctx); if (on) j.put(id, System.currentTimeMillis()); else j.remove(id); Api.p(ctx).edit().putString("wTick", j.toString()).commit(); } catch (Exception ignored) { }
    }

    static void toggle(Context ctx, String id) throws Exception {
        JSONArray a = cached(ctx);
        JSONObject c = null;
        for (int i = 0; i < a.length(); i++) if (id.equals(a.getJSONObject(i).optString("id"))) c = a.getJSONObject(i);
        if (c == null) return;
        boolean nowDone = !c.optBoolean("done");
        long tk = ticks(ctx).optLong(id, 0);
        if (tk > 0 && c.optBoolean("rep")) return; // repeating: undo in Dayline
        if (tk > 0) nowDone = false;
        if (!nowDone && c.optBoolean("rep") && tk == 0) return; // a repeating task already moved on: undo it in Dayline
        c.put("done", nowDone).put("doneAt", nowDone ? System.currentTimeMillis() : 0);
        setTick(ctx, id, nowDone);
        Api.p(ctx).edit().putString("wTasks", a.toString()).apply();
        render(ctx);
        if (nowDone) {
            // redraw once the 3 minutes are up, so the struck-through task leaves the list
            try {
                android.app.AlarmManager am = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                Intent up = new Intent(ctx, DayWidget.class).setAction(ACT_REFRESH);
                am.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 3 * 60000L + 2000, PendingIntent.getBroadcast(ctx, 50, up, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } catch (Exception ignored) { }
        }
        String name = c.getString("name");
        if (nowDone && c.optBoolean("rep")) {
            long now = System.currentTimeMillis();
            String mark = name.substring(0, name.lastIndexOf('/') + 1) + "pdone%3A" + now;
            JSONObject m = new JSONObject().put("id", c.optString("id")).put("date", c.optString("date", "")).put("at", now);
            Api.commit(ctx, new JSONArray().put(Api.write(mark, m.toString(), "pdone")));
        } else {
            JSONObject t = Api.getD(ctx, name);
            if (t == null) return;
            t.put("done", nowDone).put("doneAt", nowDone ? System.currentTimeMillis() : JSONObject.NULL);
            if (nowDone) { t.put("nagAt", 0); t.put("snoozeUntil", 0); }
            Api.commit(ctx, new JSONArray().put(Api.write(name, t.toString(), "task")));
        }
        try { Sync.replan(ctx); } catch (Exception ignored) { }
    }

    /** Adds a task straight to Dayline from the quick-add box. f holds the parsed fields (title, date, time, priority, projectId, tags, repeat, reminders, duration, evening, someday). */
    static void add(Context ctx, JSONObject f) throws Exception {
        long now = System.currentTimeMillis();
        String id = Long.toString(now, 36) + Long.toString((long) (Math.random() * 1e9), 36);
        JSONArray writes = new JSONArray();
        Object proj = f.isNull("projectId") ? JSONObject.NULL : f.opt("projectId");
        String np = f.optString("newProject", "");
        if (proj == JSONObject.NULL && !np.isEmpty() && !"null".equals(np)) {
            String pid = Long.toString(now + 7, 36) + Long.toString((long) (Math.random() * 1e9), 36);
            JSONObject p = new JSONObject().put("id", pid).put("name", np).put("area", "Personal").put("color", "#F2A33A").put("emoji", "").put("at", now);
            writes.put(Api.write(Api.itemName(ctx, "project%3A" + pid), p.toString(), "project"));
            proj = pid;
        }
        String date = f.isNull("date") ? "" : f.optString("date", "");
        String time = f.isNull("time") ? "" : f.optString("time", "");
        JSONObject t = new JSONObject().put("id", id).put("title", f.optString("title")).put("notes", "").put("projectId", proj)
                .put("date", date.isEmpty() ? JSONObject.NULL : date).put("time", time.isEmpty() ? JSONObject.NULL : time)
                .put("evening", f.optBoolean("evening")).put("someday", f.optBoolean("someday"))
                .put("priority", f.optInt("priority", 4) > 0 ? f.optInt("priority", 4) : 4).put("tags", f.optJSONArray("tags") == null ? new JSONArray() : f.optJSONArray("tags"))
                .put("repeat", f.isNull("repeat") ? JSONObject.NULL : f.opt("repeat")).put("reminders", f.optJSONArray("reminders") == null ? new JSONArray() : f.optJSONArray("reminders"))
                .put("duration", f.isNull("duration") ? JSONObject.NULL : f.opt("duration"))
                .put("subs", new JSONArray()).put("pinned", f.optBoolean("pinned")).put("done", false).put("doneAt", JSONObject.NULL).put("createdAt", now)
                .put("pushed", 0).put("firedKeys", new JSONArray()).put("snoozeUntil", 0).put("imgs", new JSONArray()).put("nh", true).put("mt", now);
        if (f.optInt("nag", 0) > 0) t.put("nag", 10);
        String name = Api.itemName(ctx, "task%3A" + id);
        writes.put(Api.write(name, t.toString(), "task"));
        Api.commit(ctx, writes);
        if (!date.isEmpty()) {
            JSONArray a = cached(ctx);
            JSONArray tg = t.optJSONArray("tags");
            a.put(new JSONObject().put("name", name).put("id", id).put("title", t.optString("title")).put("date", date).put("time", time).put("done", false).put("doneAt", 0)
                    .put("rep", !t.isNull("repeat")).put("p", t.optInt("priority", 4)).put("tag", tg != null && tg.length() > 0 ? tg.optString(0) : ""));
            Api.p(ctx).edit().putString("wTasks", a.toString()).apply();
        }
        render(ctx);
        try { if (!time.isEmpty() || !t.isNull("repeat")) Sync.replan(ctx); } catch (Exception ignored) { }
    }

    /** Projects for the quick-add list, newest first. Kept fresh by each sync. */
    static void cacheProjects(Context ctx) {
        try {
            JSONArray a = Api.list(ctx, "project"), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) { JSONObject p = a.getJSONObject(i).getJSONObject("d"); if (p.optBoolean("archived") || p.optBoolean("done")) continue; out.put(new JSONObject().put("id", p.optString("id")).put("name", p.optString("name")).put("color", p.optString("color", "#F2A33A")).put("at", p.optLong("at", 0))); }
            Api.p(ctx).edit().putString("wProj", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    static final String[] LINES = {
            "Small steps, every hour. That is how big days happen.",
            "Do the one you are avoiding first. The rest gets easy.",
            "Progress, not perfection.",
            "Clear one task now. Momentum does the rest.",
            "Focus on the next right thing.",
            "You do not need more time, just the next ten minutes.",
            "Finish strong. Future you will thank you.",
            "One task at a time. You have got this." };

    /** One line of motivation or a small insight, with a bar for today's progress. Keeps a short history of done counts per day. */
    static void pulse(Context ctx, RemoteViews v, Calendar now, int doneN, int left, java.util.List<JSONObject> list) {
        int total = doneN + left, pct = total == 0 ? 0 : Math.round(doneN * 100f / total);
        v.setProgressBar(R.id.wBar, 100, pct, false);
        v.setProgressBar(R.id.wRing, 100, pct, false);
        v.setTextViewText(R.id.wRingT, total == 0 ? "–" : pct + "%");
        v.setTextViewText(R.id.wPct, total == 0 ? "" : pct + "%");
        String td = today();
        JSONObject hist;
        try { hist = new JSONObject(Api.p(ctx).getString("wHist", "{}")); } catch (Exception e) { hist = new JSONObject(); }
        try {
            if (doneN > hist.optInt(td, 0)) hist.put(td, doneN);
            JSONObject keep = new JSONObject();
            for (int i = 0; i < 30; i++) { String d = Sync.day(Sync.midnight(-i) + 3600000L); if (hist.has(d)) keep.put(d, hist.optInt(d)); }
            hist = keep;
            Api.p(ctx).edit().putString("wHist", hist.toString()).apply();
        } catch (Exception ignored) { }
        int best = 0, streak = 0, sum = 0, days = 0;
        for (int i = 1; i <= 7; i++) { String d = Sync.day(Sync.midnight(-i) + 3600000L); int n = hist.optInt(d, 0); best = Math.max(best, n); if (hist.has(d)) { sum += n; days++; } }
        for (int i = 1; i <= 30; i++) { String d = Sync.day(Sync.midnight(-i) + 3600000L); if (hist.optInt(d, 0) > 0) streak++; else break; }
        if (doneN > 0) streak++;
        int overdue = 0;
        for (JSONObject t : list) if (!t.optBoolean("done") && t.optString("date", "").compareTo(td) < 0) overdue++;
        int hr = now.get(Calendar.HOUR_OF_DAY);
        float avg = days == 0 ? 0 : sum / (float) days;
        String line;
        if (total > 0 && left == 0) line = "🎉 All done today: " + doneN + (doneN == 1 ? " task" : " tasks") + ". Well earned rest.";
        else if (doneN >= 3 && doneN > best && days >= 3) line = "🔥 Best day this week: " + doneN + " done and counting.";
        else if (streak >= 3 && doneN > 0) line = "⚡ " + streak + "-day streak. Keep it alive.";
        else if (days >= 3 && doneN > avg + 0.5) line = "📈 Ahead of your usual " + Math.round(avg) + " a day.";
        else if (overdue > 0 && hr >= 10) line = "⏳ " + overdue + " overdue. Clear one now and feel lighter.";
        else if (hr < 11 && doneN == 0 && left > 0) line = "☀️ " + left + " for today. Start with the first one.";
        else if (hr >= 18 && left > 0) line = "🌙 " + left + " left. Pick one to finish before you wind down.";
        else line = "✨ " + LINES[(now.get(Calendar.DAY_OF_YEAR) * 3 + hr / 3) % LINES.length];
        v.setTextViewText(R.id.wLine, line);
    }

    static void weather(Context ctx, boolean force) throws Exception {
        SharedPreferences p = Api.p(ctx);
        if (!force && System.currentTimeMillis() - p.getLong("wxAt", 0) < 45 * 60000L) return;
        JSONObject j = new JSONObject(Api.http("GET", WX_URL, null, null, null));
        JSONObject cur = j.getJSONObject("current"), d = j.getJSONObject("daily");
        p.edit().putString("wx", new JSONObject().put("t", cur.optDouble("temperature_2m")).put("c", cur.optInt("weather_code"))
                .put("hi", d.getJSONArray("temperature_2m_max").optDouble(0)).put("lo", d.getJSONArray("temperature_2m_min").optDouble(0))
                .put("rain", d.getJSONArray("precipitation_probability_max").optInt(0)).toString()).putLong("wxAt", System.currentTimeMillis()).apply();
    }

    static String[] wxLook(int c) {
        if (c == 0) return new String[] { "☀️", "Clear" };
        if (c <= 2) return new String[] { "🌤️", "Partly cloudy" };
        if (c == 3) return new String[] { "☁️", "Cloudy" };
        if (c == 45 || c == 48) return new String[] { "🌫️", "Hazy" };
        if (c >= 95) return new String[] { "⛈️", "Storm" };
        if (c >= 51 && c <= 67 || c >= 80 && c <= 82) return new String[] { "🌧️", "Rain" };
        return new String[] { "🌥️", "Cloudy" };
    }

    static PendingIntent openSite(Context ctx, String hash, int code) {
        Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse(Alarms.SITE + hash));
        return PendingIntent.getActivity(ctx, code, v, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, android.os.Bundle o) { render(ctx); }

    static void render(Context ctx) {
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        int[] ids = m.getAppWidgetIds(new ComponentName(ctx, DayWidget.class));
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            android.os.Bundle o = m.getAppWidgetOptions(id);
            // portrait height is MAX_HEIGHT; under ~200dp the widget is 2 rows tall
            boolean compact = o != null && o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 999) < 200;
            int wdp = o == null ? 320 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320);
            m.updateAppWidget(id, build(ctx, new int[] { id }, compact, wdp));
        }
    }

    static RemoteViews build(Context ctx, int[] ids, boolean compact, int wdp) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), compact ? R.layout.w_day_s : R.layout.w_day);
        Calendar now = Calendar.getInstance();
        Set<String> busy = new HashSet<>();
        JSONArray a = cached(ctx);
        for (int i = 0; i < a.length(); i++) { JSONObject t = a.optJSONObject(i); if (t != null && !t.optBoolean("done")) busy.add(t.optString("date")); }
        if (compact) weekPanel(ctx, v, now, busy); else monthPanel(ctx, v, now, busy);
        v.setOnClickPendingIntent(R.id.wGrid, openSite(ctx, "#plan", 41));
        v.setOnClickPendingIntent(R.id.wHead, monIntent(ctx, 0, 47));
        v.setOnClickPendingIntent(R.id.wPrev, monIntent(ctx, -1, 48));
        v.setOnClickPendingIntent(R.id.wNext, monIntent(ctx, 1, 49));
        // weather
        try {
            JSONObject w = new JSONObject(Api.p(ctx).getString("wx", "{}"));
            if (w.has("t")) {
                String[] look = wxLook(w.optInt("c"));
                if (!compact) v.setTextViewText(R.id.wWxIcon, look[0]);
                v.setTextViewText(R.id.wWxMini, look[0] + Math.round(w.optDouble("t")) + "°");
                if (!compact) v.setTextViewText(R.id.wWxT, Math.round(w.optDouble("t")) + "°");
                int rain = w.optInt("rain");
                if (!compact) v.setTextViewText(R.id.wWxS, compact ? Math.round(w.optDouble("hi")) + "° / " + Math.round(w.optDouble("lo")) + "°" + (rain >= 30 ? " · ☔ " + rain + "%" : "") : look[1] + (rain >= 30 ? " · ☔ " + rain + "%" : "") + "\n" + Math.round(w.optDouble("hi")) + "°/" + Math.round(w.optDouble("lo")) + "°");
            }
        } catch (Exception ignored) { }
        Intent wr = new Intent(ctx, DayWidget.class).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
        if (compact) v.setOnClickPendingIntent(R.id.wWx, PendingIntent.getBroadcast(ctx, 43, wr, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        else {
            // the rotating insight card under the calendar
            java.util.List<Insights.Card> cards = Insights.cards(ctx);
            if (!cards.isEmpty()) {
                int k = Insights.index(ctx, cards.size(), false);
                Insights.Card cd = cards.get(k);
                long se = Api.p(ctx).getLong("insSlotEnd", 0);
                if (se > System.currentTimeMillis()) {
                    android.app.AlarmManager am2 = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                    am2.set(android.app.AlarmManager.RTC, se + 30000, PendingIntent.getBroadcast(ctx, 52, new Intent(ctx, DayWidget.class).setAction(ACT_REFRESH), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
                }
                float dens = ctx.getResources().getDisplayMetrics().density;
                int cw = Math.round((Math.max(250, wdp) * 0.46f - 32) * dens), ch = Math.round(58 * dens);
                v.setTextViewText(R.id.wWxIcon, cd.title);
                v.setTextViewText(R.id.wWxT, (k + 1) + "/" + cards.size());
                v.setTextViewText(R.id.wWxS, cd.sub);
                try { v.setImageViewBitmap(R.id.wChart, Insights.draw(cd, cw, ch, dens)); } catch (Exception ignored) { }
            }
            Intent nx = new Intent(ctx, DayWidget.class).setAction(ACT_NEXT);
            v.setOnClickPendingIntent(R.id.wWx, PendingIntent.getBroadcast(ctx, 51, nx, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        // tasks
        java.util.List<JSONObject> list = todayList(ctx);
        int left = 0, doneN = 0;
        for (JSONObject t : list) if (!t.optBoolean("done")) left++;
        JSONObject tks = ticks(ctx);
        for (int i = 0; i < a.length(); i++) { JSONObject t = a.optJSONObject(i); if (t != null && (t.optBoolean("done") || tks.has(t.optString("id")))) doneN++; }
        int pctAll = doneN + left == 0 ? 0 : Math.round(doneN * 100f / (doneN + left));
        v.setTextViewText(R.id.wTitle, left > 0 ? left + " left · " + pctAll + "%" : doneN > 0 ? "All done 🎉" : "Free day");
        v.setTextViewText(R.id.wSub, new SimpleDateFormat("EEEE · d MMM", Locale.getDefault()).format(now.getTime()).toUpperCase(Locale.getDefault()));
        try { int od = 0; String tdd = today(); for (JSONObject t : list) if (!t.optBoolean("done") && t.optString("date").compareTo(tdd) < 0) od++; JSONObject o = new JSONObject(Api.p(ctx).getString("wOd", "{}")); o.put(tdd, od); Api.p(ctx).edit().putString("wOd", o.toString()).apply(); } catch (Exception ignored) { }
        v.setViewVisibility(R.id.wEmpty, list.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
        v.setViewVisibility(R.id.wList, list.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        pulse(ctx, v, now, doneN, left, list);
        v.setOnClickPendingIntent(R.id.wTitleBox, PendingIntent.getBroadcast(ctx, 45, new Intent(ctx, DayWidget.class).setAction(ACT_SYNC), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)); // tap the count to refresh now
        Intent add = new Intent(ctx, QuickAddActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        v.setOnClickPendingIntent(R.id.wAdd, PendingIntent.getActivity(ctx, 45, add, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        Intent svc = new Intent(ctx, DayWidgetService.class);
        svc.setData(Uri.parse("dayline://widget/list?v=" + (System.currentTimeMillis() / 1000) + (compact ? "&c=1" : "")));
        v.setRemoteAdapter(R.id.wList, svc);
        Intent tog = new Intent(ctx, WidgetTapActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        v.setPendingIntentTemplate(R.id.wList, PendingIntent.getActivity(ctx, 46, tog, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (compact) {
            v.setViewVisibility(R.id.wLine, android.view.View.GONE);
            v.setViewVisibility(R.id.wSub, android.view.View.GONE);
        }
        return v;
    }

    static PendingIntent monIntent(Context ctx, int d, int code) {
        Intent i = new Intent(ctx, DayWidget.class).setAction(ACT_MON).putExtra("d", d);
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The month on show: this one, or one the user moved to with the arrows (back to this month after 10 minutes). */
    static Calendar shown(Context ctx, Calendar now) {
        SharedPreferences p = Api.p(ctx);
        int off = p.getInt("wMonOff", 0);
        if (off != 0 && System.currentTimeMillis() - p.getLong("wMonAt", 0) > 10 * 60000L) { off = 0; p.edit().putInt("wMonOff", 0).apply(); }
        Calendar c = (Calendar) now.clone();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.MONTH, off);
        return c;
    }

    static void monthPanel(Context ctx, RemoteViews v, Calendar now, Set<String> busy) {
        Calendar c = shown(ctx, now);
        v.setTextViewText(R.id.wMonth, new SimpleDateFormat("MMMM", Locale.getDefault()).format(c.getTime()));
        v.setTextViewText(R.id.wYear, String.valueOf(c.get(Calendar.YEAR)));
        String ym = new SimpleDateFormat("yyyy-MM-", Locale.US).format(c.getTime()), td = today();
        boolean cur = td.startsWith(ym);
        int lead = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7, days = c.getActualMaximum(Calendar.DAY_OF_MONTH), todayN = cur ? now.get(Calendar.DAY_OF_MONTH) : -1;
        for (int i = 0; i < 42; i++) {
            int n = i - lead + 1;
            int nid = ctx.getResources().getIdentifier("n" + i, "id", ctx.getPackageName());
            int did = ctx.getResources().getIdentifier("d" + i, "id", ctx.getPackageName());
            boolean in = n >= 1 && n <= days;
            v.setTextViewText(nid, in ? String.valueOf(n) : "");
            if (in) v.setOnClickPendingIntent(ctx.getResources().getIdentifier("c" + i, "id", ctx.getPackageName()), openSite(ctx, "?day=" + ym + (n < 10 ? "0" : "") + n + "#calendar", 1000 + i));
            boolean isT = in && n == todayN;
            v.setInt(nid, "setBackgroundResource", isT ? R.drawable.w_today : 0);
            String key = ym + (n < 10 ? "0" : "") + n;
            boolean past = key.compareTo(td) < 0;
            v.setTextColor(nid, isT ? WHITE : in && past ? PAST : in && busy.contains(key) ? ACC : INK);
            v.setViewVisibility(did, in && !past && busy.contains(key) ? android.view.View.VISIBLE : android.view.View.INVISIBLE);
            v.setInt(did, "setBackgroundColor", ACC);
        }
        int rows = (lead + days + 6) / 7;
        for (int r = 0; r < 6; r++) v.setViewVisibility(ctx.getResources().getIdentifier("r" + r, "id", ctx.getPackageName()), r < rows ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    /** Small size: big date with weather beside the weekday, then the whole month in tight rows. */
    static void weekPanel(Context ctx, RemoteViews v, Calendar now, Set<String> busy) {
        v.setTextViewText(R.id.wBig, String.valueOf(now.get(Calendar.DAY_OF_MONTH)));
        v.setTextViewText(R.id.wDow, new SimpleDateFormat("EEEE", Locale.getDefault()).format(now.getTime()).toUpperCase(Locale.getDefault()));
        Calendar c = shown(ctx, now);
        String ym = new SimpleDateFormat("yyyy-MM-", Locale.US).format(c.getTime()), td = today();
        boolean cur = td.startsWith(ym);
        v.setTextViewText(R.id.wMonS, new SimpleDateFormat(cur || c.get(Calendar.YEAR) == now.get(Calendar.YEAR) ? "MMMM" : "MMM yyyy", Locale.getDefault()).format(c.getTime()));
        int lead = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7, days = c.getActualMaximum(Calendar.DAY_OF_MONTH), todayN = cur ? now.get(Calendar.DAY_OF_MONTH) : -1;
        for (int i = 0; i < 42; i++) {
            int n = i - lead + 1;
            int nid = ctx.getResources().getIdentifier("s" + i, "id", ctx.getPackageName());
            boolean in = n >= 1 && n <= days, isT = in && n == todayN;
            String key = ym + (n < 10 ? "0" : "") + n;
            if (in && !isT && key.compareTo(td) >= 0 && busy.contains(key)) {
                android.text.SpannableString u = new android.text.SpannableString(String.valueOf(n));
                u.setSpan(new android.text.style.UnderlineSpan(), 0, u.length(), 0);
                v.setTextViewText(nid, u);
            } else v.setTextViewText(nid, in ? String.valueOf(n) : "");
            if (in) v.setOnClickPendingIntent(nid, openSite(ctx, "?day=" + key + "#calendar", 1100 + i));
            v.setInt(nid, "setBackgroundResource", isT ? R.drawable.w_today : 0);
            // busy future days in orange instead of a dot, to save room
            v.setTextColor(nid, isT ? WHITE : !in ? INK : key.compareTo(td) < 0 ? PAST : busy.contains(key) ? ACC : INK);
        }
        int rows = (lead + days + 6) / 7;
        for (int r = 0; r < 6; r++) v.setViewVisibility(ctx.getResources().getIdentifier("sr" + r, "id", ctx.getPackageName()), r < rows ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
}
