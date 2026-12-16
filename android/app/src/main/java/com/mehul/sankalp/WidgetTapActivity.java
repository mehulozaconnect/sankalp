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
                new Thread(() -> { try { DayWidget.toggle(app, id); } catch (Exception e) { Api.p(app).edit().putString("lastErr", "Widget: " + e.getMessage()).apply(); } DayWidget.render(app); }).start();
            }
        }
        finish();
    }
}
