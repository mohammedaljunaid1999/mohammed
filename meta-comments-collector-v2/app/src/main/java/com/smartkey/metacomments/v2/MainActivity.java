package com.smartkey.metacomments.v2;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MainActivity extends Activity {
    private EditText linksInput;
    private TextView statusView;
    private TextView resultsView;
    private WebView webView;
    private final ArrayList<String> links = new ArrayList<>();
    private final ArrayList<CommentRow> comments = new ArrayList<>();
    private int currentIndex = -1;
    private boolean pageLoaded = false;

    private static final String COMMENT_SCRIPT =
            "(function(){"
            + "const nodes=[]; const seen=new Set();"
            + "const selectors=['[data-testid=\"UFI2Comment/root\"]','[data-testid=\"comment\"]','article'];"
            + "document.querySelectorAll(selectors.join(',')).forEach(function(n){"
            + "const t=(n.innerText||'').replace(/\\s+/g,' ').trim();"
            + "if(t.length>2&&t.length<3000&&!seen.has(t)){seen.add(t);nodes.push(t);}"
            + "});"
            + "return JSON.stringify({url:location.href,comments:nodes});"
            + "})()";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildScreen();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(14));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Color.WHITE);

        TextView title = label("جامع تعليقات ميتا", 23, Color.rgb(13, 71, 161));
        root.addView(title);

        TextView subtitle = label(
                "الصق روابط إعلانات Meta Ads Library أو روابط منشورات فيسبوك/إنستغرام، ثم افتح كل رابط والتقط التعليقات.",
                14, Color.DKGRAY);
        subtitle.setPadding(0, dp(6), 0, dp(10));
        root.addView(subtitle);

        linksInput = new EditText(this);
        linksInput.setHint("ألصق هنا — رابط واحد في كل سطر أو الصق أعمدة Excel كاملة");
        linksInput.setGravity(Gravity.TOP | Gravity.RIGHT);
        linksInput.setMinLines(7);
        linksInput.setPadding(dp(10), dp(10), dp(10), dp(10));
        linksInput.setBackgroundColor(Color.rgb(245, 247, 250));
        root.addView(linksInput, new LinearLayout.LayoutParams(-1, dp(150)));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);
        row1.addView(actionButton("استخراج الروابط", v -> parseLinks()), weightParams());
        row1.addView(actionButton("لصق الحافظة", v -> pasteClipboard()), weightParams());
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        row2.addView(actionButton("بدء العمل", v -> startExtraction()), weightParams());
        row2.addView(actionButton("التقاط التعليقات", v -> captureVisibleComments()), weightParams());
        root.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER);
        row3.addView(actionButton("الرابط التالي", v -> nextLink()), weightParams());
        row3.addView(actionButton("تصدير CSV", v -> exportCsv()), weightParams());
        root.addView(row3);

        statusView = label("جاهز. بعد فتح الصفحة سجّل الدخول في WebView إذا طلب فيسبوك أو إنستغرام ذلك.", 14, Color.rgb(55, 71, 79));
        statusView.setPadding(0, dp(12), 0, dp(8));
        root.addView(statusView);

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUserAgentString(settings.getUserAgentString() + " MetaCommentsCollector/1.0");
        CookieManager.getInstance().setAcceptCookie(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        }
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                statusView.setText("تم تحميل الرابط " + (currentIndex + 1) + " من " + links.size()
                        + ". اضغط «التقاط التعليقات» بعد ظهور التعليقات.");
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(-1, dp(420)));

        resultsView = label("النتائج ستظهر هنا.", 13, Color.DKGRAY);
        resultsView.setPadding(0, dp(10), 0, dp(10));
        root.addView(resultsView);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void parseLinks() {
        links.clear();
        String input = linksInput.getText().toString();
        Matcher matcher = Pattern.compile("https?://[^\\s,;\\t\\r\\n]+", Pattern.CASE_INSENSITIVE).matcher(input);
        Set<String> unique = new HashSet<>();
        while (matcher.find()) {
            String url = matcher.group().trim();
            while (url.endsWith("\"") || url.endsWith("'") || url.endsWith(")")
                    || url.endsWith("]") || url.endsWith(">") || url.endsWith(".")) {
                url = url.substring(0, url.length() - 1);
            }
            if (unique.add(url)) {
                links.add(url);
            }
        }
        statusView.setText(links.isEmpty()
                ? "لم يتم العثور على روابط. تأكد أن النص يحتوي على http أو https."
                : "تم العثور على " + links.size() + " رابط.");
        if (!links.isEmpty()) {
            currentIndex = -1;
        }
    }

    private void pasteClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null && clipboard.hasPrimaryClip()) {
            ClipData data = clipboard.getPrimaryClip();
            if (data != null && data.getItemCount() > 0) {
                CharSequence text = data.getItemAt(0).coerceToText(this);
                linksInput.setText(text);
                parseLinks();
            }
        } else {
            Toast.makeText(this, "الحافظة فارغة", Toast.LENGTH_SHORT).show();
        }
    }

    private void startExtraction() {
        if (links.isEmpty()) {
            parseLinks();
        }
        if (links.isEmpty()) {
            Toast.makeText(this, "ألصق الروابط أولًا", Toast.LENGTH_SHORT).show();
            return;
        }
        comments.clear();
        currentIndex = 0;
        loadCurrent();
    }

    private void loadCurrent() {
        if (currentIndex < 0 || currentIndex >= links.size()) {
            return;
        }
        pageLoaded = false;
        statusView.setText("جاري فتح الرابط " + (currentIndex + 1) + " من " + links.size() + "...");
        webView.loadUrl(links.get(currentIndex));
    }

    private void nextLink() {
        if (links.isEmpty()) {
            parseLinks();
        }
        if (links.isEmpty()) {
            return;
        }
        if (currentIndex + 1 >= links.size()) {
            statusView.setText("انتهت الروابط. عدد التعليقات الملتقطة: " + comments.size());
            return;
        }
        currentIndex++;
        loadCurrent();
    }

    private void captureVisibleComments() {
        if (!pageLoaded) {
            Toast.makeText(this, "انتظر تحميل الصفحة أولًا", Toast.LENGTH_SHORT).show();
            return;
        }
        statusView.setText("جاري قراءة التعليقات الظاهرة...");
        webView.evaluateJavascript(COMMENT_SCRIPT, value -> handleJavascriptResult(value));
    }

    private void handleJavascriptResult(String value) {
        try {
            String decoded = value;
            if (value != null && value.startsWith("\"")) {
                JSONObject wrapper = new JSONObject("{\"v\":" + value + "}");
                decoded = wrapper.optString("v", "");
            }
            JSONObject payload = new JSONObject(decoded);
            JSONArray found = payload.optJSONArray("comments");
            int added = 0;
            if (found != null) {
                for (int i = 0; i < found.length(); i++) {
                    String text = found.optString(i, "").trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    String url = links.isEmpty() || currentIndex < 0 ? webView.getUrl() : links.get(currentIndex);
                    if (!containsComment(url, text)) {
                        comments.add(new CommentRow(url, text));
                        added++;
                    }
                }
            }
            resultsView.setText(renderResults());
            statusView.setText("تم التقاط " + added + " تعليق جديد. الإجمالي: " + comments.size()
                    + ". يمكنك الضغط على «الرابط التالي».");
        } catch (Exception error) {
            statusView.setText("تعذر قراءة الصفحة الحالية. جرّب تسجيل الدخول أو تمرير الصفحة حتى تظهر التعليقات.");
        }
    }

    private boolean containsComment(String url, String text) {
        for (CommentRow row : comments) {
            if (row.url.equals(url) && row.text.equals(text)) {
                return true;
            }
        }
        return false;
    }

    private String renderResults() {
        if (comments.isEmpty()) {
            return "لا توجد تعليقات ملتقطة بعد.";
        }
        StringBuilder out = new StringBuilder("التعليقات الملتقطة: ")
                .append(comments.size()).append("\n\n");
        int limit = Math.min(comments.size(), 80);
        for (int i = 0; i < limit; i++) {
            CommentRow row = comments.get(i);
            out.append(i + 1).append(". ").append(row.text).append("\n")
                    .append(row.url).append("\n\n");
        }
        if (comments.size() > limit) {
            out.append("... تم عرض أول ").append(limit).append(" تعليقًا.");
        }
        return out.toString();
    }

    private void exportCsv() {
        if (comments.isEmpty()) {
            Toast.makeText(this, "لا توجد تعليقات لتصديرها", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            if (dir == null) {
                dir = getFilesDir();
            }
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("directory");
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File file = new File(dir, "meta_comments_" + stamp + ".csv");
            OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(file), StandardCharsets.UTF_8);
            writer.write("\uFEFF");
            writer.write("الرابط,التعليق\n");
            for (CommentRow row : comments) {
                writer.write(csv(row.url));
                writer.write(",");
                writer.write(csv(row.text));
                writer.write("\n");
            }
            writer.close();

            StringBuilder shareText = new StringBuilder("الرابط,التعليق\n");
            for (CommentRow row : comments) {
                shareText.append(csv(row.url)).append(",").append(csv(row.text)).append("\n");
            }
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/csv");
            share.putExtra(Intent.EXTRA_SUBJECT, "Meta comments");
            share.putExtra(Intent.EXTRA_TEXT, shareText.toString());
            startActivity(Intent.createChooser(share, "مشاركة ملف التعليقات"));
            statusView.setText("تم إنشاء CSV: " + file.getAbsolutePath());
        } catch (Exception error) {
            Toast.makeText(this, "تعذر إنشاء ملف CSV", Toast.LENGTH_LONG).show();
        }
    }

    private String csv(String value) {
        String safe = value == null ? "" : value.replace("\"", "\"\"");
        return "\"" + safe + "\"";
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.RIGHT);
        return view;
    }

    private Button actionButton(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(12);
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(52), 1f);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class CommentRow {
        final String url;
        final String text;

        CommentRow(String url, String text) {
            this.url = url == null ? "" : url;
            this.text = text == null ? "" : text;
        }
    }
}
