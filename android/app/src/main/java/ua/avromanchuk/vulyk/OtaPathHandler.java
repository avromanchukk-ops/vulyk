package ua.avromanchuk.vulyk;

import android.content.Context;
import android.webkit.WebResourceResponse;
import androidx.webkit.WebViewAssetLoader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URLConnection;

/** Спершу шукає файл серед оновлених по повітрю (files/ota/web), інакше бере вбудований (assets/web). */
class OtaPathHandler implements WebViewAssetLoader.PathHandler {
    private final Context ctx;
    OtaPathHandler(Context c) { ctx = c; }

    @Override public WebResourceResponse handle(String path) {
        if (path.isEmpty()) path = "index.html";
        if (path.contains("..")) return null;
        try {
            File f = new File(Ota.webDir(ctx), path);
            InputStream in = f.isFile() ? new FileInputStream(f) : ctx.getAssets().open("web/" + path);
            return new WebResourceResponse(mime(path), mime(path).startsWith("text") ? "utf-8" : null, in);
        } catch (Exception e) {
            return null;
        }
    }

    static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".woff2")) return "font/woff2";
        String g = URLConnection.guessContentTypeFromName(p);
        return g != null ? g : "application/octet-stream";
    }
}
