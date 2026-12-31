package com.mehul.sankalp;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Locale;

/** The widget's + box. Types like Dayline: "call mom tom 8am p1 @home #family", "gym every mon wed fri 7am".
 *  Uses Dayline's own parser (assets/nlp.js) in a hidden WebView, with tap-to-pick date, priority and project. */
public class QuickAddActivity extends Activity {
    static final int INK = 0xFFFFFFFF, MUTED = 0xFFB9AFCB, ACC = 0xFFFFB45C, CHIP = 0x26FFFFFF, LINE = 0x33FFFFFF, DARK = 0xFF1B1F3A;
    static final int[] PCOL = { 0, 0xFFD9483B, 0xFFF2A33A, 0xFF2F6FED, 0xFF9AA3B2 };

    private WebView js;
    private EditText input;
    private TextView preview;
    private LinearLayout dateRow, dlRow, prioRow, projRow;
    private JSONObject parsed = new JSONObject();
    private int pickDate = -1, pickPrio = 0; // -1 / 0: follow what was typed
    private String pickDl = null; // null: follow what was typed, "": none
    private String pickProj = null, pickProjName = null;
    private boolean ready = false;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable runParse = this::parse;
    private JSONArray projects = new JSONArray();

    private int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private GradientDrawable pill(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(fill);
        if (stroke != 0) g.setStroke(dp(1.5f), stroke);
        return g;
    }

    private TextView chip(String text, boolean on, int tint) {
        TextView c = new TextView(this);
        c.setText(text);
        c.setTextSize(13);
        c.setTypeface(Typeface.DEFAULT_BOLD);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(12), 0, dp(12), 0);
        if (on && !text.trim().startsWith("✓") && !text.contains("Add task")) c.setText("✓ " + text);
        c.setTextColor(on ? DARK : INK);
        c.setBackground(on ? pill(ACC, 0) : pill(CHIP, (tint != 0 && tint != INK) ? (tint & 0x00FFFFFF) | 0xCC000000 : LINE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        lp.setMarginEnd(dp(8));
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout row(LinearLayout parent, String label) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(11);
        l.setTextColor(MUTED);
        l.setTypeface(Typeface.DEFAULT_BOLD);
        l.setPadding(0, dp(12), 0, dp(6));
        parent.addView(l);
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        sv.addView(r);
        parent.addView(sv);
        return r;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        try { projects = new JSONArray(Api.p(this).getString("wProj", "[]")); } catch (Exception ignored) { }
        sortProjects();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1B1F3A, 0xFF3A2346, 0xFF7A3E2E}); bg.setCornerRadius(dp(24));
        root.setBackground(bg);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText("New task");
        t.setTextSize(18); t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(INK);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView hint = new TextView(this);
        hint.setText("Dayline");
        hint.setTextSize(12); hint.setTextColor(ACC); hint.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(hint);
        root.addView(head);

        input = new EditText(this);
        input.setHint("e.g. Call mom tom 8am p1 @home");
        input.setTextSize(17);
        input.setTextColor(INK);
        input.setHintTextColor(0x99FFFFFF);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setBackground(null);
        input.setPadding(0, dp(12), 0, dp(8));
        root.addView(input);
        View line = new View(this); line.setBackgroundColor(ACC);
        root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        preview = new TextView(this);
        preview.setTextSize(13);
        preview.setTextColor(INK);
        preview.setPadding(0, dp(10), 0, 0);
        preview.setText("Type naturally: dates, times, repeats, p1–p4, @project, #tag");
        preview.setTextColor(MUTED);
        root.addView(preview);

        dateRow = row(root, "WHEN");
        dlRow = row(root, "DEADLINE (LAST DAY TO FINISH)");
        prioRow = row(root, "PRIORITY");
        projRow = row(root, "PROJECT");

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        btns.setPadding(0, dp(16), 0, 0);
        TextView cancel = chip("Cancel", false, 0);
        cancel.setBackground(null);
        cancel.setTextColor(MUTED);
        cancel.setOnClickListener(v -> finish());
        TextView add = chip("  Add task  ", true, ACC);
        add.setTextColor(DARK);
        add.setOnClickListener(v -> save());
        btns.addView(cancel); btns.addView(add);
        root.addView(btns);

        setContentView(root);
        getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().setGravity(Gravity.BOTTOM);

        js = new WebView(this);
        js.getSettings().setJavaScriptEnabled(true);
        js.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                js.evaluateJavascript("S.projects=" + projects.toString() + ";", null);
                ready = true; parse();
            }
        });
        js.loadUrl("file:///android_asset/nlp.html");

        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable e) { h.removeCallbacks(runParse); h.postDelayed(runParse, 150); }
        });
        input.setOnEditorActionListener((v, id, e) -> { if (id == EditorInfo.IME_ACTION_DONE) { save(); return true; } return false; });
        input.requestFocus();
        paintRows();
    }

    private void sortProjects() {
        java.util.List<JSONObject> l = new java.util.ArrayList<>();
        for (int i = 0; i < projects.length(); i++) l.add(projects.optJSONObject(i));
        l.sort((a, c) -> Long.compare(c.optLong("at"), a.optLong("at")));
        projects = new JSONArray(l);
    }

    private void parse() {
        if (!ready) return;
        String s = input.getText().toString();
        js.evaluateJavascript("(function(){try{return JSON.stringify(parseTask(" + JSONObject.quote(s) + "))}catch(e){return '{}'}})()", v -> {
            try { parsed = new JSONObject(new JSONObject("{\"v\":" + v + "}").getString("v")); } catch (Exception e) { parsed = new JSONObject(); }
            paintRows();
        });
    }

    private String today(int add) { return Sync.day(Sync.midnight(add) + 3600000L); }

    /** Final fields: what was typed, with taps on top. */
    private JSONObject fields() throws Exception {
        JSONObject f = new JSONObject(parsed.toString());
        if (f.optString("title", "").isEmpty()) f.put("title", input.getText().toString().trim());
        if (pickDate == 0) f.put("date", today(0)).put("someday", false);
        else if (pickDate == 1) f.put("date", today(1)).put("someday", false);
        else if (pickDate == 2) f.put("date", JSONObject.NULL);
        else if (f.isNull("date") && !f.optBoolean("someday") && f.isNull("repeat")) f.put("date", today(0));
        if (pickDl != null) f.put("dl", pickDl.isEmpty() ? JSONObject.NULL : pickDl);
        if (pickPrio > 0) f.put("priority", pickPrio);
        if (pickProj != null) f.put("projectId", pickProj.isEmpty() ? JSONObject.NULL : pickProj).put("newProject", JSONObject.NULL);
        return f;
    }

    private String nice(String d) {
        if (d == null || d.isEmpty() || "null".equals(d)) return "No date";
        if (d.equals(today(0))) return "Today";
        if (d.equals(today(1))) return "Tomorrow";
        try { return new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d)); } catch (Exception e) { return d; }
    }

    private String projName(String id) {
        for (int i = 0; i < projects.length(); i++) { JSONObject p = projects.optJSONObject(i); if (p != null && id.equals(p.optString("id"))) return p.optString("name"); }
        return null;
    }

    private String repeatText(JSONObject r) {
        if (r == null) return null;
        String ty = r.optString("type"); int n = r.optInt("n", 1);
        String[] W = { "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat" };
        switch (ty) {
            case "daily": return n > 1 ? "Every " + n + " days" : "Every day";
            case "weekdays": return "Weekdays";
            case "weekly": return n > 1 ? "Every " + n + " weeks" : "Every week";
            case "monthly": return n > 1 ? "Every " + n + " months" : "Every month";
            case "yearly": return "Every year";
            case "days": { JSONArray d = r.optJSONArray("days"); StringBuilder b = new StringBuilder("Every "); for (int i = 0; d != null && i < d.length(); i++) { if (i > 0) b.append(", "); b.append(W[d.optInt(i) % 7]); } return b.toString(); }
            default: return "Repeats";
        }
    }

    private void paintRows() {
        JSONObject f;
        try { f = fields(); } catch (Exception e) { f = new JSONObject(); }
        String typed = input.getText().toString().trim();
        // preview line
        if (!typed.isEmpty()) {
            StringBuilder b = new StringBuilder();
            b.append("“").append(f.optString("title")).append("”");
            String d = f.isNull("date") ? "" : f.optString("date");
            b.append("   📅 ").append(f.optBoolean("someday") ? "Someday" : nice(d));
            String tm = f.isNull("time") ? "" : f.optString("time");
            if (!tm.isEmpty()) b.append("  ⏰ ").append(DayWidgetService.Rows.ampm(tm));
            if (!f.isNull("dl") && !f.optString("dl").isEmpty()) b.append("  🎯 Deadline ").append(nice(f.optString("dl")));
            String rep = repeatText(f.optJSONObject("repeat"));
            if (rep != null) b.append("  🔁 ").append(rep);
            int pr = f.optInt("priority", 4); if (pr >= 1 && pr <= 3) b.append("  🚩 P").append(pr);
            String pid = f.isNull("projectId") ? "" : f.optString("projectId");
            String pn = pid.isEmpty() ? (f.isNull("newProject") ? "" : f.optString("newProject")) : projName(pid);
            if (pn != null && !pn.isEmpty()) b.append("  @").append(pn).append(pid.isEmpty() ? " (new)" : "");
            JSONArray tg = f.optJSONArray("tags");
            for (int i = 0; tg != null && i < tg.length(); i++) b.append("  #").append(tg.optString(i));
            preview.setText(b.toString());
            preview.setTextColor(INK);
        }
        // when
        dateRow.removeAllViews();
        String d = f.isNull("date") ? "" : f.optString("date");
        String[] labels = { "Today", "Tomorrow", "No date" };
        for (int i = 0; i < 3; i++) {
            boolean on = (i == 0 && d.equals(today(0))) || (i == 1 && d.equals(today(1))) || (i == 2 && d.isEmpty() && !f.optBoolean("someday"));
            final int k = i;
            TextView c = chip(labels[i], on, INK);
            c.setOnClickListener(v -> { pickDate = k; paintRows(); });
            dateRow.addView(c);
        }
        if (!d.isEmpty() && !d.equals(today(0)) && !d.equals(today(1))) dateRow.addView(chip(nice(d), true, INK));
        // deadline
        dlRow.removeAllViews();
        String dl = f.isNull("dl") ? "" : f.optString("dl");
        String[] dn = { "None", "Today", "Tomorrow" }, dv = { "", today(0), today(1) };
        for (int i = 0; i < 3; i++) {
            final String val = dv[i];
            TextView c = chip(dn[i], dl.equals(val), INK);
            c.setOnClickListener(v -> { pickDl = val; paintRows(); });
            dlRow.addView(c);
        }
        boolean other = !dl.isEmpty() && !dl.equals(dv[1]) && !dl.equals(dv[2]);
        TextView pick = chip(other ? nice(dl) : "Pick a date", other, INK);
        pick.setOnClickListener(v -> pickDeadline());
        dlRow.addView(pick);
        // priority
        prioRow.removeAllViews();
        int pr = f.optInt("priority", 4);
        for (int i = 1; i <= 4; i++) {
            final int k = i;
            TextView c = chip(i == 4 ? "None" : "🚩 P" + i, pr == i, PCOL[i]);
            c.setOnClickListener(v -> { pickPrio = k; paintRows(); });
            prioRow.addView(c);
        }
        // project
        projRow.removeAllViews();
        String pid = f.isNull("projectId") ? "" : f.optString("projectId");
        TextView inbox = chip("Inbox", pid.isEmpty(), INK);
        inbox.setOnClickListener(v -> { pickProj = ""; paintRows(); });
        projRow.addView(inbox);
        for (int i = 0; i < projects.length(); i++) {
            JSONObject p = projects.optJSONObject(i);
            if (p == null) continue;
            final String id = p.optString("id");
            int col;
            try { col = android.graphics.Color.parseColor(p.optString("color", "#F2A33A")); } catch (Exception e) { col = ACC; }
            TextView c = chip(p.optString("name"), id.equals(pid), col);
            c.setOnClickListener(v -> { pickProj = id; paintRows(); });
            projRow.addView(c);
        }
    }

    private void pickDeadline() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        android.app.DatePickerDialog d = new android.app.DatePickerDialog(this, (v, y, m, day) -> { pickDl = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, day); paintRows(); },
                c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH));
        d.getDatePicker().setMinDate(Sync.midnight(0));
        d.show();
    }

    private void save() {
        final String typed = input.getText().toString().trim();
        if (typed.isEmpty()) { input.setError("Type a task"); return; }
        if (!Api.linked(this)) { Toast.makeText(this, "Link the phone app to Dayline first", Toast.LENGTH_LONG).show(); return; }
        h.removeCallbacks(runParse);
        final android.content.Context app = getApplicationContext();
        js.evaluateJavascript("(function(){try{return JSON.stringify(parseTask(" + JSONObject.quote(typed) + "))}catch(e){return '{}'}})()", v -> {
            try { parsed = new JSONObject(new JSONObject("{\"v\":" + v + "}").getString("v")); } catch (Exception e) { parsed = new JSONObject(); }
            final JSONObject f;
            try { f = fields(); } catch (Exception e) { finish(); return; }
            new Thread(() -> {
                String msg = "Added to Dayline";
                try { DayWidget.add(app, f); }
                catch (Exception e) { msg = "Could not add: " + e.getMessage(); }
                final String m = msg;
                h.post(() -> Toast.makeText(app, m, Toast.LENGTH_SHORT).show());
            }).start();
            finish();
        });
    }

    @Override
    protected void onDestroy() {
        if (js != null) js.destroy();
        super.onDestroy();
    }
}
