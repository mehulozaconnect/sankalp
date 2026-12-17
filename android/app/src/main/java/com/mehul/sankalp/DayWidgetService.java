package com.mehul.sankalp;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Rows of the widget's task list. */
public class DayWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Rows(getApplicationContext(), intent.getData() != null && "1".equals(intent.getData().getQueryParameter("c"))); }

    static final class Rows implements RemoteViewsFactory {
        private final Context ctx;
        private List<JSONObject> rows = new ArrayList<>();
        private int upFrom = Integer.MAX_VALUE;

        private final boolean compact;

        Rows(Context c, boolean compact) { ctx = c; this.compact = compact; }

        @Override public void onCreate() { }
        @Override public void onDataSetChanged() {
            rows = DayWidget.todayList(ctx);
            int open = 0; for (JSONObject t : rows) if (!t.optBoolean("done")) open++;
            List<JSONObject> up = DayWidget.upcoming(ctx, open);
            if (compact && up.size() > 2) up = new ArrayList<>(up.subList(0, 2));
            if (compact && open >= 2) up = new ArrayList<>();
            upFrom = Integer.MAX_VALUE;
            if (!up.isEmpty()) { upFrom = rows.size(); rows = new ArrayList<>(rows); if (!compact) rows.add(new JSONObject()); else upFrom--; rows.addAll(up); }
        }
        @Override public void onDestroy() { }
        @Override public int getCount() { return rows.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public long getItemId(int i) { return i == upFrom && !compact ? -1 : i < rows.size() ? rows.get(i).optString("id").hashCode() : i; }
        @Override public boolean hasStableIds() { return false; }

        @Override
        public RemoteViews getViewAt(int i) {
            if (i == upFrom && !compact) return new RemoteViews(ctx.getPackageName(), R.layout.w_head);
            RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.w_task);
            if (i >= rows.size()) return v;
            JSONObject t = rows.get(i);
            boolean peek = i > upFrom;
            if (peek) {
                RemoteViews u = new RemoteViews(ctx.getPackageName(), R.layout.w_up);
                String dd = t.optString("date", "");
                String dn = dayName(dd);
                u.setTextViewText(R.id.uDay, "Tomorrow".equals(dn) ? "TMRW" : dn.toUpperCase(java.util.Locale.getDefault()));
                u.setTextViewText(R.id.uTitle, t.optString("title"));
                String tm = t.optString("time", "");
                u.setTextViewText(R.id.uTime, tm.isEmpty() ? "" : ampm(tm).replace(" AM", "a").replace(" PM", "p"));
                u.setOnClickFillInIntent(R.id.uRow, new Intent().putExtra("id", t.optString("id")).putExtra("do", "open"));
                return u;
            }
            boolean done = t.optBoolean("done");
            String td = DayWidget.today(), date = t.optString("date", "");
            if (done) {
                android.text.SpannableString st = new android.text.SpannableString(t.optString("title"));
                st.setSpan(new android.text.style.StrikethroughSpan(), 0, st.length(), 0);
                v.setTextViewText(R.id.tTitle, st);
            } else v.setTextViewText(R.id.tTitle, t.optString("title"));
            if (compact) v.setInt(R.id.tTitle, "setMaxLines", 1);
            v.setTextColor(R.id.tTitle, done ? 0x80FFFFFF : 0xFFFFFFFF);
            StringBuilder meta = new StringBuilder();
            boolean late = !done && !date.isEmpty() && date.compareTo(td) < 0;
            if (late) meta.append("Overdue");
            if (t.optBoolean("rep")) { if (meta.length() > 0) meta.append(" · "); meta.append("Repeats"); }
            String tag = t.optString("tag", "").replaceAll("[\\s\\p{Cf}]+", "").trim();
            if ("null".equals(tag) || compact) tag = "";
            if (!tag.isEmpty()) { if (meta.length() > 0) meta.append(" · "); meta.append("#").append(tag); }
            v.setTextViewText(R.id.tMeta, meta.toString());
            v.setViewVisibility(R.id.tMeta, meta.length() == 0 ? android.view.View.GONE : android.view.View.VISIBLE);
            v.setTextColor(R.id.tMeta, late ? 0xFFFF9B8F : 0xFFD6C8E2);
            String time = t.optString("time", "");
            v.setTextViewText(R.id.tTime, time.isEmpty() ? "" : ampm(time).replace(" AM", "a").replace(" PM", "p"));
            v.setTextColor(R.id.tTime, late ? 0xFFFF9B8F : 0xFFD6C8E2);
            int pr = t.optInt("p", 4);
            v.setInt(R.id.tRing, "setBackgroundResource", done ? R.drawable.w_tagdone : pr == 1 ? R.drawable.w_tag1 : pr == 2 ? R.drawable.w_tag2 : pr == 3 ? R.drawable.w_tag3 : R.drawable.w_tag4);
            v.setTextViewText(R.id.tRing, done ? "✓" : pr >= 1 && pr <= 3 ? "P" + pr : "");
            v.setTextColor(R.id.tRing, done ? 0xFF13301F : 0xFFFFFFFF);
            v.setViewVisibility(R.id.tRing, peek ? android.view.View.GONE : android.view.View.VISIBLE);
            v.setOnClickFillInIntent(R.id.tRing, new Intent().putExtra("id", t.optString("id")).putExtra("do", "toggle"));
            v.setOnClickFillInIntent(R.id.tText, new Intent().putExtra("id", t.optString("id")).putExtra("do", "open"));
            return v;
        }

        static String dayName(String d) {
            if (d.equals(Sync.day(Sync.midnight(1) + 3600000L))) return "Tomorrow";
            try { return new java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(d)); } catch (Exception e) { return d; }
        }

        static String ampm(String hm) {
            try {
                int h = Integer.parseInt(hm.substring(0, 2)), m = Integer.parseInt(hm.substring(3, 5));
                return (h % 12 == 0 ? 12 : h % 12) + ":" + (m < 10 ? "0" : "") + m + (h < 12 ? " AM" : " PM");
            } catch (Exception e) { return hm; }
        }
    }
}
