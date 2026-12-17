package com.mehul.sankalp;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** A tap on a widget row: the ring marks the task done (or undoes it), the words open it in Dayline. */
public class WidgetTapActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        final String id = i == null ? null : i.getStringExtra("id");
        if (id != null) {
            if ("open".equals(i.getStringExtra("do"))) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Alarms.SITE + "?open=" + Uri.encode(id))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
            } else {
                final android.content.Context app = getApplicationContext();
                String title = "";
                try { org.json.JSONArray a = DayWidget.cached(app); for (int k = 0; k < a.length(); k++) if (id.equals(a.getJSONObject(k).optString("id"))) title = a.getJSONObject(k).optString("title"); } catch (Exception ignored) { }
                if (!title.isEmpty()) android.widget.Toast.makeText(app, "✓ " + title + " · tap again to undo", android.widget.Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    String err = null;
                    try { DayWidget.toggle(app, id); } catch (Exception e) { err = e.getMessage(); Api.p(app).edit().putString("lastErr", "Widget: " + err).apply(); }
                    DayWidget.render(app);
                    if (err != null) { final String m = err; new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(app, "Could not mark done: " + m, android.widget.Toast.LENGTH_LONG).show()); }
                }).start();
            }
        }
        finish();
    }
}
