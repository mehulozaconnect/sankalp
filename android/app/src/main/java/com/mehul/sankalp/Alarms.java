package com.mehul.sankalp;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/** Exact alarms for task and subtask reminders, with Done / Snooze and "remind again until done". */
final class Alarms {
    private Alarms() { }

    static final String SITE = "https://mehulozaconnect.github.io/sankalp/";
    static final String CH = "reminders_ring";
    static final int NAG_MAX = 12;

    static long ts(String date, String hm) {
        String[] d = date.split("-");
        String[] t = (hm == null || hm.isEmpty() ? "09:00" : hm).split(":");
        Calendar c = Calendar.getInstance();
        c.set(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]), Integer.parseInt(t[0]), Integer.parseInt(t[1]), 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String clock(String hm) {
        if (hm == null || hm.isEmpty()) return "";
        String[] t = hm.split(":");
        int h = Integer.parseInt(t[0]);
        String ap = h >= 12 ? "PM" : "AM";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return h12 + ":" + t[1] + " " + ap;
    }

    static String mins(int m) {
        if (m < 60) return m + " min";
        if (m % 60 == 0) return (m / 60) + " h";
        return (m / 60) + " h " + (m % 60) + " min";
    }

    static String body(int m, String time) {
        if (m == 0) return time != null && !time.isEmpty() ? "Now, " + clock(time) : "Due today";
        if (m >= 1440) return (m == 1440 ? "Tomorrow" : "In " + (m / 1440) + " days") + (time != null && !time.isEmpty() ? " at " + clock(time) : "");
        return "In " + mins(m) + ", at " + clock(time == null || time.isEmpty() ? "09:00" : time);
    }

    /** Works out every reminder in the next 48 hours from the task list and (re)schedules them. Returns how many. */
    static int plan(Context ctx, JSONArray tasks, JSONArray dates, JSONObject prefs, JSONObject cal) throws Exception {
        long now = System.currentTimeMillis(), until = now + 48L * 3600000L;
        int nagDef = prefs == null ? 10 : prefs.optInt("nagDef", 10);
        JSONObject next = new JSONObject();
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject it = tasks.getJSONObject(i);
            String name = it.getString("name");
            JSONObject t = it.getJSONObject("d");
            if (t.optBoolean("done", false)) continue;
            String tid = t.optString("id", "");
            String title = t.optString("title", "Task");
            int prio = t.optInt("priority", 4);
            int nag = t.has("nag") && !t.isNull("nag") ? t.optInt("nag", nagDef) : nagDef;
            boolean rep = t.optJSONObject("repeat") != null; // only a real repeat rule (not an empty value)
            String date = t.isNull("date") ? null : t.optString("date", null);
            String time = t.isNull("time") ? null : t.optString("time", null);
            JSONArray rem = t.optJSONArray("reminders");
            if (date != null && date.length() == 10 && rem != null) {
                for (int r = 0; r < rem.length(); r++) {
                    int m = rem.optInt(r, 0);
                    long at = ts(date, time) - m * 60000L;
                    if (at > now && at < until) put(next, tid + "|" + m, at, title, body(m, time), prio, m <= 60 ? nag : 0, name, null, tid, rep);
                }
            }
            long snz = t.optLong("snoozeUntil", 0);
            if (snz > now && snz < until) put(next, tid + "|z", snz, title, "Snoozed reminder", prio, nag, name, null, tid, rep);
            JSONArray subs = t.optJSONArray("subs");
            if (subs != null) for (int s = 0; s < subs.length(); s++) {
                JSONObject c = subs.getJSONObject(s);
                String sat = c.optString("at", "");
                if (c.optBoolean("d", false) || sat.length() < 16) continue;
                long at = ts(sat.substring(0, 10), sat.substring(11, 16));
                if (at > now && at < until) put(next, tid + "|s|" + c.optString("id"), at, c.optString("t", "Subtask"), "Part of " + title, prio, nag, name, c.optString("id"), tid, false);
            }
        }
        if (dates != null) for (int i = 0; i < dates.length(); i++) {
            try { planDate(next, dates.getJSONObject(i).getJSONObject("d"), now, until); } catch (Exception ignored) { }
        }
        int mb = prefs == null ? 10 : prefs.optInt("meetBefore", 10);
        if (cal != null && mb > 0) {
            JSONArray ev = cal.optJSONArray("ev");
            if (ev != null) for (int i = 0; i < ev.length(); i++) {
                JSONArray x = ev.getJSONArray(i);
                if (x.optBoolean(4) || x.optInt(7, 0) == 2 || x.optString(5, "").toLowerCase().matches(".*(holiday|birthday|contacts).*")) continue;
                long st = x.getLong(2), at = st - mb * 60000L;
                if (at <= now || at > until) continue;
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
                String id = "m|" + x.get(0) + "|" + st;
                JSONObject a = new JSONObject().put("id", id).put("at", at).put("title", x.optString(1, "Meeting"))
                        .put("body", "Starts at " + clock(f.format(new java.util.Date(st))) + " (in " + mb + " min)").put("meet", true).put("join", x.optString(6, "")).put("tid", id);
                next.put(id, a);
            }
        }
        JSONObject old = new JSONObject(Api.p(ctx).getString("alarms", "{}"));
        Iterator<String> ks = old.keys();
        while (ks.hasNext()) { String k = ks.next(); if (!next.has(k) || next.getJSONObject(k).getLong("at") != old.getJSONObject(k).getLong("at")) cancel(ctx, k); }
        Iterator<String> nk = next.keys();
        while (nk.hasNext()) { String k = nk.next(); schedule(ctx, next.getJSONObject(k)); }
        Api.p(ctx).edit().putString("alarms", next.toString()).apply();
        return next.length();
    }

    /** Birthdays, anniversaries and events: yearly, monthly or once, reminded N days before at the chosen time. */
    static void planDate(JSONObject next, JSONObject x, long now, long until) throws Exception {
        String md = x.optString("md", ""), rep = x.optString("rep", "yearly"), time = x.optString("time", "09:00"), full = x.isNull("full") ? "" : x.optString("full", "");
        if (md.length() < 5 && full.isEmpty()) return;
        if (time.isEmpty()) time = "09:00";
        JSONArray rem = x.optJSONArray("remind");
        if (rem == null || rem.length() == 0) return;
        java.util.List<String> occs = new java.util.ArrayList<>();
        Calendar c = Calendar.getInstance();
        int y = c.get(Calendar.YEAR), mo = c.get(Calendar.MONTH);
        if ("once".equals(rep)) { if (!full.isEmpty()) occs.add(full); }
        else if ("monthly".equals(rep)) {
            int dd = Integer.parseInt(md.substring(3, 5));
            for (int k = 0; k < 3; k++) { Calendar m = Calendar.getInstance(); m.set(y, mo, 1); m.add(Calendar.MONTH, k); int last = m.getActualMaximum(Calendar.DAY_OF_MONTH); occs.add(String.format(java.util.Locale.US, "%04d-%02d-%02d", m.get(Calendar.YEAR), m.get(Calendar.MONTH) + 1, Math.min(dd, last))); }
        } else {
            int mm = Integer.parseInt(md.substring(0, 2)), dd = Integer.parseInt(md.substring(3, 5));
            for (int k = 0; k < 2; k++) { Calendar m = Calendar.getInstance(); m.set(y + k, mm - 1, 1); int last = m.getActualMaximum(Calendar.DAY_OF_MONTH); occs.add(String.format(java.util.Locale.US, "%04d-%02d-%02d", y + k, mm, Math.min(dd, last))); }
        }
        String kind = x.optString("kind", "event");
        String emoji = "birthday".equals(kind) ? "🎂 " : "anniversary".equals(kind) ? "💍 " : "📌 ";
        String what = "birthday".equals(kind) ? "Birthday" : "anniversary".equals(kind) ? "Anniversary" : "Event";
        for (String occ : occs) for (int r = 0; r < rem.length(); r++) {
            int dd = rem.optInt(r, 0);
            long at = ts(occ, time) - dd * 86400000L;
            if (at <= now || at >= until) continue;
            String id = "d|" + x.optString("id") + "|" + occ + "|" + dd;
            String body = dd == 0 ? what + " today" : what + (dd == 1 ? " tomorrow" : " in " + dd + " days");
            JSONObject a = new JSONObject().put("id", id).put("at", at).put("title", emoji + x.optString("name", what)).put("body", body)
                    .put("meet", true).put("date", true).put("join", "").put("tid", id);
            next.put(id, a);
        }
    }

    static void put(JSONObject map, String id, long at, String title, String body, int prio, int nag, String name, String sub, String tid, boolean rep) throws Exception {
        JSONObject a = new JSONObject();
        a.put("id", id).put("at", at).put("title", title).put("body", body).put("prio", prio).put("nag", nag)
                .put("name", name).put("tid", tid).put("rep", rep).put("n", 0);
        if (sub != null) a.put("sub", sub);
        map.put(id, a);
    }

    static PendingIntent alarmPi(Context ctx, String id, String json) {
        Intent i = new Intent(ctx, AlarmReceiver.class).setData(Uri.parse("sankalp://alarm/" + Uri.encode(id)));
        if (json != null) i.putExtra("a", json);
        return PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context ctx, JSONObject a) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        String id = a.optString("id");
        long at = a.optLong("at");
        PendingIntent pi = alarmPi(ctx, id, a.toString());
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); return; }
        // Alarm-clock alarms ring on the exact minute: Android and phone makers (Realme, OPPO, Xiaomi) never delay them for battery saving.
        try {
            PendingIntent show = PendingIntent.getActivity(ctx, 7, new Intent(ctx, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), pi);
        } catch (Exception e) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static void cancel(Context ctx, String id) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(alarmPi(ctx, id, null));
    }

    /** After a reboot: put back the alarms we had. */
    static void restore(Context ctx) {
        try {
            JSONObject m = new JSONObject(Api.p(ctx).getString("alarms", "{}"));
            long now = System.currentTimeMillis();
            Iterator<String> ks = m.keys();
            while (ks.hasNext()) { JSONObject a = m.getJSONObject(ks.next()); if (a.optLong("at") > now) schedule(ctx, a); }
        } catch (Exception ignored) { }
    }

    static final String CHQ = "rem_card";
    static void channel(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHQ) == null) {
            // used while the reminder card is on screen: the card itself rings, so no second pop-up at the top
            NotificationChannel q = new NotificationChannel(CHQ, "Reminders shown as a card", NotificationManager.IMPORTANCE_LOW);
            q.setSound(null, null); q.enableVibration(false); q.setShowBadge(true);
            nm.createNotificationChannel(q);
        }
        if (nm.getNotificationChannel(CH) == null) {
            // Reminders always make a sound: they play on the alarm volume, so they are heard even when the ringer is on vibrate.
            NotificationChannel ch = new NotificationChannel(CH, "Task reminders", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Reminders for your Sankalp tasks and meetings");
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[] { 0, 300, 150, 300 });
            android.net.Uri snd = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION);
            ch.setSound(snd, new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
            try { nm.deleteNotificationChannel("reminders"); } catch (Exception ignored) { }
        }
    }

    /** Some phones (Realme, OPPO, Xiaomi, Vivo) ignore the lock-screen card; with "Display over other apps" we open it ourselves when the phone is locked or idle. */
    static void openCard(Context ctx, JSONObject a) {
        try {
            if (!android.provider.Settings.canDrawOverlays(ctx)) return;
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            android.app.KeyguardManager km = (android.app.KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            boolean idle = !pm.isInteractive() || (km != null && km.isKeyguardLocked());
            // the card shows every time, also while the phone is in use (overlay permission allows it)
            Intent i = new Intent(ctx, ReminderActivity.class)
                    .setData(Uri.parse("sankalp://card/" + Uri.encode(a.optString("id"))))
                    .putExtra("a", a.toString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            ctx.startActivity(i);
        } catch (Exception ignored) { }
    }

    /** Phone locked or screen off. Only then the big card comes up; while you are using the phone you get just the notification. */
    static boolean idle(Context ctx) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            android.app.KeyguardManager km = (android.app.KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            return !pm.isInteractive() || (km != null && km.isKeyguardLocked());
        } catch (Exception e) { return true; }
    }

    /** Whether Android lets us show the reminder card on the lock screen (Android 14+ asks you once). */
    static boolean cardOn(Context ctx) {
        if (Build.VERSION.SDK_INT < 34) return true;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            return (Boolean) NotificationManager.class.getMethod("canUseFullScreenIntent").invoke(nm);
        } catch (Exception e) { return true; }
    }

    static int notifId(JSONObject a) { return ("n" + a.optString("tid") + a.optString("sub", "")).hashCode(); }

    static void show(Context ctx, JSONObject a) {
        channel(ctx);
        String tid = a.optString("tid");
        int nid = notifId(a);
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(SITE + "?open=" + Uri.encode(tid)));
        PendingIntent openPi = PendingIntent.getActivity(ctx, nid, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent donePi;
        donePi = action(ctx, "done", a, nid + 1); // repeating tasks too: Dayline makes the next one when it next syncs
        Icon ic = Icon.createWithResource(ctx, R.drawable.ic_stat);
        int n = a.optInt("n", 0);
        String text = n > 0 ? "Still not done" : a.optString("body");
        boolean viaCard = !a.optBoolean("hush") && android.provider.Settings.canDrawOverlays(ctx) && !idle(ctx);
        if (viaCard) try { a.put("cardRing", true); } catch (Exception ignored) { }
        Notification.Builder b = new Notification.Builder(ctx, viaCard ? CHQ : CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF2F7BEA)
                .setContentTitle((a.optInt("prio") == 1 ? "P1 · " : "") + a.optString("title"))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openPi)
                .setAutoCancel(true)
;
        try {
            android.widget.RemoteViews rv = new android.widget.RemoteViews(ctx.getPackageName(), R.layout.notif_rem);
            rv.setTextViewText(R.id.n_title, (a.optInt("prio") == 1 ? "P1 · " : "") + a.optString("title"));
            rv.setTextViewText(R.id.n_text, text);
            rv.setOnClickPendingIntent(R.id.n_s10, snoozePi(ctx, a, 10, nid + 10));
            rv.setOnClickPendingIntent(R.id.n_s30, snoozePi(ctx, a, 30, nid + 30));
            rv.setOnClickPendingIntent(R.id.n_s60, snoozePi(ctx, a, 60, nid + 60));
            rv.setOnClickPendingIntent(R.id.n_rs, reschedPi(ctx, a, nid + 5));
            rv.setOnClickPendingIntent(R.id.n_done, donePi);
            b.setStyle(new Notification.DecoratedCustomViewStyle()).setCustomBigContentView(rv).setCustomHeadsUpContentView(rv);
        } catch (Exception e) {
            b.addAction(new Notification.Action.Builder(ic, "Done", donePi).build())
             .addAction(new Notification.Action.Builder(ic, "Reschedule", reschedPi(ctx, a, nid + 4)).build());
        }
        boolean hush = a.optBoolean("hush");
        // "Keep reminding" tasks ring and vibrate again and again until you answer (Done, Snooze, open or swipe), for up to 90 seconds
        boolean ring = !hush && !viaCard && a.optInt("nag", 0) > 0 && !a.optBoolean("meet");
        if (hush) b.setOnlyAlertOnce(true);
        else if (cardOn(ctx) && idle(ctx)) b.setFullScreenIntent(ReminderActivity.pending(ctx, a, nid + 3), true);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification n0 = b.build();
        if (ring) n0.flags |= Notification.FLAG_INSISTENT;
        try { nm.notify(nid, n0); } catch (SecurityException ignored) { }
        if (ring) {
            try {
                JSONObject h = new JSONObject(a.toString());
                h.put("id", baseId(a) + "|h").put("hush", true).put("at", System.currentTimeMillis() + 90000L);
                schedule(ctx, h);
            } catch (Exception ignored) { }
        }
        if (!hush) openCard(ctx, a);
    }

    static void showMeet(Context ctx, JSONObject a) {
        channel(ctx);
        int nid = notifId(a);
        String join = a.optString("join", "");
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(join.isEmpty() ? SITE + "#today" : join));
        PendingIntent pi = PendingIntent.getActivity(ctx, nid, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(ctx, CH)
                .setSmallIcon(R.drawable.ic_stat).setColor(0xFF8B5CF6)
                .setContentTitle(a.optString("title")).setContentText(a.optString("body"))
                .setCategory(Notification.CATEGORY_EVENT).setContentIntent(pi).setAutoCancel(true);
        if (!join.isEmpty()) b.addAction(new Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_stat), "Join", pi).build());
        if (cardOn(ctx) && idle(ctx)) b.setFullScreenIntent(ReminderActivity.pending(ctx, a, nid + 3), true);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        try { nm.notify(nid, b.build()); } catch (SecurityException ignored) { }
        openCard(ctx, a);
    }

    static PendingIntent snoozePi(Context ctx, JSONObject a, int mins, int req) {
        Intent i = new Intent(ctx, ActionReceiver.class).setAction("snooze").setData(Uri.parse("sankalp://act/snooze/" + mins + "/" + Uri.encode(a.optString("id"))));
        i.putExtra("a", a.toString()).putExtra("mins", mins);
        return PendingIntent.getBroadcast(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Opens the reminder card straight into the date and time picker. */
    static PendingIntent reschedPi(Context ctx, JSONObject a, int req) {
        Intent i = new Intent(ctx, ReminderActivity.class)
                .setData(Uri.parse("sankalp://resched/" + Uri.encode(a.optString("id"))))
                .putExtra("a", a.toString()).putExtra("resched", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent action(Context ctx, String act, JSONObject a, int req) {
        Intent i = new Intent(ctx, ActionReceiver.class).setAction(act).setData(Uri.parse("sankalp://act/" + act + "/" + Uri.encode(a.optString("id"))));
        i.putExtra("a", a.toString());
        return PendingIntent.getBroadcast(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** The follow-up alarm for "remind again until done". */
    static void scheduleNag(Context ctx, JSONObject a) {
        try {
            int nag = a.optInt("nag", 0), n = a.optInt("n", 0);
            String base = baseId(a);
            if (nag <= 0 || n >= NAG_MAX) return;
            JSONObject x = new JSONObject(a.toString());
            x.put("id", base + "|n").put("n", n + 1).put("at", System.currentTimeMillis() + nag * 60000L);
            schedule(ctx, x);
        } catch (Exception ignored) { }
    }

    static String baseId(JSONObject a) { return a.optString("id").replaceAll("\\|(n|snz|h)$", ""); }

    static void cancelNag(Context ctx, JSONObject a) {
        String base = baseId(a);
        cancel(ctx, base + "|n");
        cancel(ctx, base + "|snz");
        cancel(ctx, base + "|h");
    }

    /** After 90 seconds of ringing: keep the reminder on screen but go quiet until the next "still not done". */
    static void hush(Context ctx, JSONObject a) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            int nid = notifId(a); boolean showing = false;
            for (android.service.notification.StatusBarNotification sb : nm.getActiveNotifications()) if (sb.getId() == nid) { showing = true; break; }
            if (showing) show(ctx, a);
        } catch (Exception ignored) { }
    }

    /** In a calendar meeting, a phone or video call, or paused in Dayline: when to try again (ms), or 0 when free. */
    static long busyUntil(Context ctx) {
        android.content.SharedPreferences p = Api.p(ctx);
        long now = System.currentTimeMillis(), end = 0;
        if (p.getLong("pauseA", 0) <= now && p.getLong("pauseB", 0) > now) end = p.getLong("pauseB", 0);
        if (!p.getBoolean("meetQuiet", true)) return end;
        try {
            JSONArray ev = new JSONObject(p.getString("pcal", "{}")).optJSONArray("ev");
            for (int pass = 0; ev != null && pass < 4; pass++) for (int i = 0; i < ev.length(); i++) {
                JSONArray x = ev.getJSONArray(i);
                if (x.optBoolean(4) || x.optInt(7, 0) == 2 || x.optString(5, "").toLowerCase().matches(".*(holiday|birthday|contacts).*")) continue;
                long s = x.getLong(2) - 60000L, e = x.getLong(3);
                if (e - s > 6 * 3600000L + 60000L || e <= now || e <= end) continue;
                if (s <= now || (end > 0 && s <= end + 300000L)) end = e;
            }
        } catch (Exception ignored) { }
        if (end > 0) return end + 60000L;
        try {
            int m = ((android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE)).getMode();
            if (m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION) return now + 180000L;
        } catch (Exception ignored) { }
        return 0;
    }

    /** Ring this one later, without changing what it is (kept apart from the planned alarms, so a sync does not cancel it). */
    static void hold(Context ctx, JSONObject a, long at) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = alarmPi(ctx, a.optString("id") + "|hold", a.toString());
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
    }

    static boolean quiet(Context ctx) {
        android.content.SharedPreferences p = Api.p(ctx);
        if (!p.getBoolean("quietOn", false)) return false;
        String qs = p.getString("quietStart", "22:00"), qe = p.getString("quietEnd", "07:30");
        Calendar c = Calendar.getInstance();
        String hm = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        return qs.compareTo(qe) <= 0 ? (hm.compareTo(qs) >= 0 && hm.compareTo(qe) < 0) : (hm.compareTo(qs) >= 0 || hm.compareTo(qe) < 0);
    }

    static Set<String> ids(JSONObject m) { Set<String> s = new HashSet<>(); Iterator<String> k = m.keys(); while (k.hasNext()) s.add(k.next()); return s; }
}
