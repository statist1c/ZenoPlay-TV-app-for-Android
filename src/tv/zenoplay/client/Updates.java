package tv.zenoplay.client;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Updates {
    private static final String REPO = "statist1c/ZenoPlay-TV-app-for-Android";
    private static final String GITHUB = "https://github.com/" + REPO;
    private static final int MAX_APK_BYTES = 64 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile(
            "(?i)^v?(\\d{1,6})\\.(\\d{1,6})(?:\\.(\\d{1,6}))?(?:-([0-9a-z.-]+))?(?:\\+[0-9a-z.-]+)?$");
    private final MainActivity activity;
    private final ExecutorService network;
    private final SharedPreferences preferences;
    private boolean busy;
    private String prompted;

    Updates(MainActivity activity, ExecutorService network) {
        this.activity = activity;
        this.network = network;
        preferences = activity.getSharedPreferences("updates", 0);
    }

    void settings() {
        new AlertDialog.Builder(activity).setTitle("Обновявания")
                .setMultiChoiceItems(new String[]{"Проверка при стартиране", "Включи предварителни версии"},
                        new boolean[]{preferences.getBoolean("automatic", true), preferences.getBoolean("preview", false)},
                        (dialog, index, enabled) -> preferences.edit().putBoolean(index == 0 ? "automatic" : "preview", enabled).apply())
                .setNegativeButton("Затвори", null)
                .setPositiveButton("Провери сега", (dialog, which) -> check(true)).show();
    }

    void check(boolean manual) {
        if (busy || (!manual && !preferences.getBoolean("automatic", true))) return;
        busy = true;
        boolean preview = preferences.getBoolean("preview", false);
        network.execute(() -> {
            try {
                String installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
                Release release = latest(installed, preview);
                activity.runOnUiThread(() -> {
                    busy = false;
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (release == null) {
                        if (manual) message("Няма по-нова версия с APK.");
                    } else if (manual || !release.version.equals(prompted)) {
                        prompted = release.version;
                        new AlertDialog.Builder(activity).setTitle("Нова версия " + release.version)
                                .setMessage("Искаш ли да изтеглиш и инсталираш обновяването от GitHub?")
                                .setNegativeButton("По-късно", null)
                                .setPositiveButton("Обнови", (dialog, which) -> download(release)).show();
                    }
                });
            } catch (Exception failure) {
                finish("Проверката за обновяване е недостъпна.", manual);
            }
        });
    }

    private static Release latest(String installed, boolean preview) throws Exception {
        String data = Jsoup.connect("https://api.github.com/repos/" + REPO + "/releases?per_page=50")
                .ignoreContentType(true).timeout(12000).execute().body();
        JSONArray releases = new JSONArray(data);
        Release best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            if (release.optBoolean("draft") || (!preview && release.optBoolean("prerelease"))) continue;
            String version = release.optString("tag_name");
            if (!VERSION.matcher(version).matches() || compare(version, installed) <= 0
                    || (best != null && compare(version, best.version) <= 0)) continue;
            JSONArray assets = release.optJSONArray("assets");
            if (assets == null) continue;
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String name = asset.optString("name").toLowerCase(Locale.ROOT);
                String url = asset.optString("browser_download_url");
                if (name.endsWith(".apk") && url.startsWith(GITHUB + "/releases/download/")) {
                    best = new Release(version, url);
                    if (name.equals("zenoplay-tv.apk")) break;
                }
            }
        }
        return best;
    }

    static int compare(String a, String b) {
        Matcher left = VERSION.matcher(a);
        Matcher right = VERSION.matcher(b);
        if (!left.matches() || !right.matches()) return 0;
        for (int i = 1; i <= 3; i++) {
            int comparison = Integer.compare(number(left.group(i)), number(right.group(i)));
            if (comparison != 0) return comparison;
        }
        String x = left.group(4), y = right.group(4);
        if (x == null || y == null) return Boolean.compare(x == null, y == null);
        String[] first = x.split("\\.");
        String[] second = y.split("\\.");
        for (int i = 0; i < Math.min(first.length, second.length); i++) {
            boolean xNumber = first[i].matches("[0-9]+");
            boolean yNumber = second[i].matches("[0-9]+");
            int comparison;
            if (xNumber && yNumber) {
                comparison = new java.math.BigInteger(first[i]).compareTo(new java.math.BigInteger(second[i]));
            } else if (xNumber != yNumber) {
                comparison = xNumber ? -1 : 1;
            } else {
                comparison = first[i].compareTo(second[i]);
            }
            if (comparison != 0) return comparison;
        }
        return Integer.compare(first.length, second.length);
    }

    private static int number(String value) { return value == null ? 0 : Integer.parseInt(value); }

    private void download(Release release) {
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                message("Разреши инсталиране за ZenoPlay TV и провери отново в „Обновявания“.");
            } catch (Exception failure) {
                message("Телевизорът не позволява инсталиране от приложението.");
            }
            return;
        }
        busy = true;
        message("Изтегляне на обновяването…");
        network.execute(() -> {
            File folder = new File(activity.getCacheDir(), "updates");
            File file = new File(folder, "ZenoPlay-TV-" + release.version + ".apk");
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Update directory unavailable");
                fetchApk(release.url, file);
                verifyApk(file);
                activity.runOnUiThread(() -> {
                    busy = false;
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    try {
                        Uri apk = FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", file);
                        activity.startActivity(new Intent(Intent.ACTION_VIEW)
                                .setDataAndType(apk, "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    } catch (Exception failure) {
                        message("Инсталирането не можа да се стартира.");
                    }
                });
            } catch (Exception failure) {
                file.delete();
                android.util.Log.w("ZenoPlay", "Update failed", failure);
                finish("APK файлът не можа да бъде изтеглен или проверен.", true);
            }
        });
    }

    private static void fetchApk(String address, File file) throws IOException {
        URL url = new URL(address);
        for (int redirect = 0; redirect < 6; redirect++) {
            String host = url.getHost().toLowerCase(Locale.ROOT);
            if (!url.getProtocol().equals("https") || (!host.equals("github.com") && !host.endsWith(".githubusercontent.com"))) {
                throw new IOException("Unexpected update host");
            }
            HttpURLConnection request = (HttpURLConnection) url.openConnection();
            request.setInstanceFollowRedirects(false);
            request.setConnectTimeout(12000);
            request.setReadTimeout(15000);
            try {
                int code = request.getResponseCode();
                if (code >= 300 && code < 400 && request.getHeaderField("Location") != null) {
                    url = new URL(url, request.getHeaderField("Location"));
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                try (InputStream input = request.getInputStream(); FileOutputStream output = new FileOutputStream(file)) {
                    byte[] buffer = new byte[8192];
                    int total = 0;
                    for (int read; (read = input.read(buffer)) != -1;) {
                        total += read;
                        if (total > MAX_APK_BYTES) throw new IOException("Update is too large");
                        output.write(buffer, 0, read);
                    }
                }
                return;
            } finally {
                request.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    @SuppressWarnings("deprecation")
    private void verifyApk(File file) throws Exception {
        PackageManager manager = activity.getPackageManager();
        boolean modern = Build.VERSION.SDK_INT >= 28;
        int flags = modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = manager.getPackageInfo(activity.getPackageName(), flags);
        PackageInfo apk = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (apk == null || !installed.packageName.equals(apk.packageName)
                || (modern ? apk.getLongVersionCode() <= installed.getLongVersionCode() : apk.versionCode <= installed.versionCode)
                || (modern ? apk.signingInfo == null || !Arrays.equals(apk.signingInfo.getApkContentsSigners(),
                        installed.signingInfo.getApkContentsSigners())
                        : apk.signatures == null || !Arrays.equals(apk.signatures, installed.signatures))) {
            throw new IOException("Update package, version or signing certificate mismatch");
        }
    }

    private void finish(String text, boolean show) {
        activity.runOnUiThread(() -> {
            busy = false;
            if (show && !activity.isFinishing() && !activity.isDestroyed()) message(text);
        });
    }

    private void message(String text) { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }

    private static final class Release {
        final String version, url;
        Release(String version, String url) { this.version = version; this.url = url; }
    }
}
