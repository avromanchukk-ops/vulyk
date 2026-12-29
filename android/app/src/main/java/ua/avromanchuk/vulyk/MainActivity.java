package ua.avromanchuk.vulyk;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Вулик: гра у WebView на весь екран. Файли гри — у застосунку, оновлені по повітрю — у пам'яті телефону. */
public class MainActivity extends Activity {
    private WebView web;
    private WebViewAssetLoader loader;
    private static final int PICK = 1, SAVE = 2;
    private ValueCallback<Uri[]> picking;   // гра чекає на обраний файл
    private String saving;                  // текст, який збережемо в обране місце
    private long checkedAt;                 // коли востаннє шукали оновлення
    private boolean asking;                 // гравець сам натиснув «Перевірити»: він чекає на будь-яку відповідь

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ota.dropStale(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#2b1a0a"));
        setContentView(web);
        hideBars();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);            // збереження прогресу (localStorage)
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setTextZoom(100);                      // системний масштаб тексту не ламає верстку

        // Одна адреса для вбудованих і оновлених файлів: прогрес не губиться після оновлень
        loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/web/", new OtaPathHandler(this))
                .build();
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            /* гра ніколи не виходить за межі власних файлів */
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"appassets.androidplatform.net".equals(r.getUrl().getHost());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picking != null) picking.onReceiveValue(null);
                picking = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, PICK); return true; }
                catch (Exception e) { picking = null; return false; }
            }
        });
        web.addJavascriptInterface(new Bridge(), "VulykApp");
        if (state != null) web.restoreState(state);
        else web.loadUrl("https://appassets.androidplatform.net/web/index.html");
    }

    /** Шукає оновлення; результат отримує сама гра: ready, none або error. */
    private void checkUpdate(boolean asked) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!asked && checkedAt != 0 && now - checkedAt < 3 * 60_000) return;
        checkedAt = now;
        asking |= asked;
        Ota.checkInBackground(this, r -> runOnUiThread(() -> {
            boolean tell = asking || "ready".equals(r);
            asking = false;
            if (!isFinishing() && tell) web.evaluateJavascript("window.__ota&&window.__ota('" + r + "')", null);
        }));
    }

    /** Те, що гра може попросити в телефона. */
    private final class Bridge {
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public void checkUpdate() { runOnUiThread(() -> MainActivity.this.checkUpdate(true)); }

        /** «Зберегти у файл»: гравець сам обирає теку. */
        @JavascriptInterface public void saveFile(String name, String text) {
            runOnUiThread(() -> {
                saving = text;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE);
                } catch (Exception e) { say("На телефоні немає застосунку для збереження файлів"); }
            });
        }

        /** «Поділитися»: файл іде через системне вікно (Telegram, пошта, Диск). */
        @JavascriptInterface public void share(String name, String text) {
            runOnUiThread(() -> {
                try {
                    File dir = new File(getCacheDir(), "share");
                    dir.mkdirs();
                    File f = new File(dir, new File(name).getName());
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
                    Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                    Intent i = new Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, u)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    i.setClipData(ClipData.newRawUri(name, u));
                    startActivity(Intent.createChooser(i, "Поступ у грі «Вулик»"));
                } catch (Exception e) { say("Не вдалося поділитися файлом"); }
            });
        }
    }

    private void say(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }

    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        Uri u = res == RESULT_OK && data != null ? data.getData() : null;
        if (req == PICK && picking != null) {
            picking.onReceiveValue(u == null ? null : new Uri[]{u});
            picking = null;
        }
        if (req == SAVE) {
            if (u != null && saving != null) try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) {
                o.write(saving.getBytes(StandardCharsets.UTF_8));
                say("Поступ збережено");
            } catch (Exception e) { say("Не вдалося записати файл"); }
            saving = null;
        }
    }

    private void hideBars() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); checkUpdate(false); }

    /** «Назад»: спершу гра (закрити вікно, на мапу, пауза); якщо гра не обробила — вихід. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", res -> {
            if (!"\"1\"".equals(res)) super.onBackPressed();
        });
    }
}
