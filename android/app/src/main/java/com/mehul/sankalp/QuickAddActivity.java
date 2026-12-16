package com.mehul.sankalp;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

/** Small pop-up from the widget's + button: type a task, pick Today / Tomorrow / No date, Add. Saved straight to Dayline. */
public class QuickAddActivity extends Activity {
    private int when = 0; // 0 today, 1 tomorrow, 2 no date
    private TextView[] chips;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.a_quick);
        getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        final EditText title = findViewById(R.id.qTitle);
        chips = new TextView[] { findViewById(R.id.qToday), findViewById(R.id.qTom), findViewById(R.id.qNone) };
        for (int i = 0; i < 3; i++) { final int k = i; chips[i].setOnClickListener(v -> { when = k; paint(); }); }
        paint();
        findViewById(R.id.qCancel).setOnClickListener(v -> finish());
        findViewById(R.id.qAdd).setOnClickListener(v -> save(title));
        title.setOnEditorActionListener((v, id, e) -> { if (id == EditorInfo.IME_ACTION_DONE) { save(title); return true; } return false; });
        title.requestFocus();
    }

    private void paint() {
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(60);
            boolean on = i == when;
            g.setColor(on ? 0xFF2F6FED : 0xFFEEF2F8);
            chips[i].setBackground(g);
            chips[i].setTextColor(on ? 0xFFFFFFFF : 0xFF0D1B3E);
        }
    }

    private void save(EditText title) {
        final String t = title.getText().toString().trim();
        if (t.isEmpty()) { title.setError("Type a task"); return; }
        if (!Api.linked(this)) { Toast.makeText(this, "Link the phone app to Dayline first", Toast.LENGTH_LONG).show(); return; }
        final String date = when == 2 ? "" : Sync.day(Sync.midnight(when) + 3600000L);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String msg = "Added to Dayline";
            try { DayWidget.add(app, t, date); }
            catch (Exception e) { msg = "Could not add: " + e.getMessage(); }
            final String m = msg;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> Toast.makeText(app, m, Toast.LENGTH_SHORT).show());
        }).start();
        finish();
    }
}
