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
    public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Rows(getApplicationContext()); }

    static final class Rows implements RemoteViewsFactory {
        private final Context ctx;
        private List<JSONObject> rows = new ArrayList<>();

        Rows(Context c) { ctx = c; }

        @Override public void onCreate() { }
        @Override public void onDataSetChanged() { rows = DayWidget.todayList(ctx); }
        @Override public void onDestroy() { }
        @Override public int getCount() { return rows.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int i) { return i < rows.size() ? rows.get(i).optString("id").hashCode() : i; }
        @Override public boolean hasStableIds() { return true; }

        @Override
        public RemoteViews getViewAt(int i) {
            RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.w_task);
            if (i >= rows.size()) return v;
            JSONObject t = rows.get(i);
            boolean done = t.optBoolean("done");
            String td = DayWidget.today(), date = t.optString("date", "");
            v.setTextViewText(R.id.tTitle, t.optString("title"));
            v.setTextColor(R.id.tTitle, done ? 0xFF9AA8C2 : 0xFF0D1B3E);
            StringBuilder meta = new StringBuilder();
            boolean late = !done && !date.isEmpty() && date.compareTo(td) < 0;
            if (late) meta.append("Overdue");
            String time = t.optString("time", "");
            if (!time.isEmpty()) { if (meta.length() > 0) meta.append(" · "); meta.append(ampm(time)); }
            if (t.optBoolean("rep")) { if (meta.length() > 0) meta.append(" · "); meta.append("Repeats"); }
            String tag = t.optString("tag", "");
            if (!tag.isEmpty()) { if (meta.length() > 0) meta.append(" · "); meta.append("#").append(tag); }
            v.setTextViewText(R.id.tMeta, meta.toString());
            v.setViewVisibility(R.id.tMeta, meta.length() == 0 ? android.view.View.GONE : android.view.View.VISIBLE);
            v.setTextColor(R.id.tMeta, late ? DayWidget.RED : 0xFF7A88A6);
            int pr = t.optInt("p", 4);
            v.setInt(R.id.tRing, "setBackgroundResource", done ? R.drawable.w_ring_done : pr == 1 ? R.drawable.w_ring_p1 : pr == 2 ? R.drawable.w_ring_p2 : pr == 3 ? R.drawable.w_ring_p3 : R.drawable.w_ring_p4);
            v.setImageViewResource(R.id.tRing, done ? R.drawable.w_check : 0);
            v.setOnClickFillInIntent(R.id.tRing, new Intent().putExtra("id", t.optString("id")).putExtra("do", "toggle"));
            v.setOnClickFillInIntent(R.id.tText, new Intent().putExtra("id", t.optString("id")).putExtra("do", "open"));
            return v;
        }

        static String ampm(String hm) {
            try {
                int h = Integer.parseInt(hm.substring(0, 2)), m = Integer.parseInt(hm.substring(3, 5));
                return (h % 12 == 0 ? 12 : h % 12) + ":" + (m < 10 ? "0" : "") + m + (h < 12 ? " AM" : " PM");
            } catch (Exception e) { return hm; }
        }
    }
}
