package ua.avromanchuk.vulyk;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Оновлення по повітрю: лише файли гри (HTML, картинки), без встановлення APK.
 * На сервері лежить manifest.json {version, files:{шлях: sha1}}. Застосунок качає тільки змінені файли.
 */
final class Ota {
    private Ota() {}
    static File webDir(Context c) { return new File(c.getFilesDir(), "ota/web"); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("ota", Context.MODE_PRIVATE); }

    interface Done { void result(String state); }
    private static final AtomicBoolean busy = new AtomicBoolean();

    /** Новий APK несе свіжіші файли, ніж старе оновлення по повітрю: прибираємо старе, щоб воно їх не заступало. */
    static void dropStale(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt("apk", 0) == BuildConfig.VERSION_CODE) return;
        deleteTree(new File(c.getFilesDir(), "ota"));
        p.edit().clear().putInt("apk", BuildConfig.VERSION_CODE).apply();
    }

    static void checkInBackground(Context a, Done done) {
        final String base = BuildConfig.OTA_BASE;
        if (base == null || base.isEmpty()) { done.result("none"); return; }
        if (!busy.compareAndSet(false, true)) return;   // уже шукаємо: відповідь прийде з першого пошуку
        new Thread(() -> {
            String state = "none";
            try {
                JSONObject remote = new JSONObject(get(base + "manifest.json"));
                int ver = remote.getInt("version");
                SharedPreferences p = prefs(a);
                if (ver <= p.getInt("version", 0)) return;
                JSONObject files = remote.getJSONObject("files");
                JSONObject local = new JSONObject(p.getString("files", "{}"));
                JSONObject bundled = bundledManifest(a);
                File tmp = new File(a.getFilesDir(), "ota/tmp");
                deleteTree(tmp); tmp.mkdirs();
                int changed = 0;
                for (Iterator<String> it = files.keys(); it.hasNext(); ) {
                    String path = it.next(), sha = files.getString(path);
                    if (sha.equals(local.optString(path, bundled.optString(path)))) continue;
                    File out = new File(tmp, path);
                    out.getParentFile().mkdirs();
                    download(base + path, out);
                    if (!sha.equals(sha1(out))) throw new Exception("checksum " + path);
                    changed++;
                }
                // Переносимо одним кроком: або все нове, або нічого
                File web = webDir(a);
                moveTree(tmp, web);
                p.edit().putInt("version", ver).putString("files", files.toString()).apply();
                if (changed > 0) state = "ready";
            } catch (Exception e) {
                state = "error";   // немає мережі чи сервер недоступний — граємо в те, що є
            } finally {
                busy.set(false);
                done.result(state);
            }
        }).start();
    }

    private static JSONObject bundledManifest(Context c) {
        try (InputStream in = c.getAssets().open("web/manifest.json")) {
            return new JSONObject(read(in)).getJSONObject("files");
        } catch (Exception e) { return new JSONObject(); }
    }

    private static String get(String u) throws Exception {
        HttpURLConnection c = open(u);
        try (InputStream in = c.getInputStream()) { return read(in); } finally { c.disconnect(); }
    }

    private static void download(String u, File out) throws Exception {
        HttpURLConnection c = open(u);
        try (InputStream in = c.getInputStream(); FileOutputStream o = new FileOutputStream(out)) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        } finally { c.disconnect(); }
    }

    private static HttpURLConnection open(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u.replace(" ", "%20")).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(20000); c.setUseCaches(false);
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return c;
    }

    private static String read(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String l; while ((l = r.readLine()) != null) sb.append(l).append('\n');
        return sb.toString();
    }

    static String sha1(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static void moveTree(File from, File to) {
        File[] list = from.listFiles();
        if (list == null) return;
        for (File f : list) {
            File t = new File(to, f.getName());
            if (f.isDirectory()) { t.mkdirs(); moveTree(f, t); }
            else { t.getParentFile().mkdirs(); t.delete(); f.renameTo(t); }
        }
        deleteTree(from);
    }

    private static void deleteTree(File f) {
        File[] list = f.listFiles();
        if (list != null) for (File x : list) deleteTree(x);
        f.delete();
    }
}
