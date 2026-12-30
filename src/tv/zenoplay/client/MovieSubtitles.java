package tv.zenoplay.client;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class MovieSubtitles {
    private static final String API = "https://api.thesubtitledb.org";

    static final class Track {
        final String url;
        final String label;

        Track(String url, String label) {
            this.url = url;
            this.label = label;
        }
    }

    static List<Track> find(String movieUrl, String matchedId) throws Exception {
        if (!matchedId.isEmpty()) return findByTmdb(matchedId);
        if (Catalog.external(movieUrl)) {
            if (movieUrl.startsWith(Catalog.ZIP)) return new ArrayList<>();
            return findByTmdb(Sources.payload(Catalog.fetch(movieUrl)).optString("tmdb_id"));
        }
        Element panel = ZenoSite.open(movieUrl).selectFirst("[data-player-panel]");
        List<Track> tracks = new ArrayList<>();
        if (panel == null || !panel.attr("data-media-type").equals("movie")) return tracks;
        String id = panel.attr("data-tmdb-id");
        return findByTmdb(id);
    }

    private static List<Track> findByTmdb(String id) throws Exception {
        List<Track> tracks = new ArrayList<>();
        if (!id.matches("[1-9][0-9]{0,9}")) return tracks;
        String json = fetch(API + "/v1/by-tmdb/movie/" + id + "?lang=bg&limit=20");
        if (json == null) return tracks;
        JSONObject result = new JSONObject(json);
        JSONArray items = result.getJSONObject("subtitles").getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            long fileId = item.optLong("id");
            if (fileId <= 0 || !item.optString("language").equals("bg")) continue;
            String label = item.optString("release_name").trim();
            if (label.isEmpty()) label = "Български субтитри #" + fileId;
            tracks.add(new Track(API + "/get/" + fileId + "?format=vtt", "SubtitleDB · " + label));
        }
        JSONObject title = result.optJSONObject("title");
        String imdb = title == null ? "" : title.optString("imdb");
        if (imdb.matches("tt[0-9]{7,10}")) {
            String original = title.optString("name");
            int year = title.optInt("year");
            try {
                tracks.addAll(findSubsBg(imdb));
            } catch (Exception failure) {
                android.util.Log.w("ZenoPlay", "SubsBG lookup unavailable");
            }
            if (!original.isEmpty() && year > 0) {
                String search = original.replace("*", "").trim();
                try {
                    tracks.addAll(0, BulgarianSubtitleSites.unacs(search, year, imdb));
                } catch (IOException failure) {
                    android.util.Log.w("ZenoPlay", "SubsUnacs lookup unavailable");
                }
                try {
                    tracks.addAll(0, BulgarianSubtitleSites.sab(search, year, imdb));
                } catch (IOException failure) {
                    android.util.Log.w("ZenoPlay", "SAB lookup unavailable");
                }
            }
        }
        return tracks;
    }

    static List<Track> findSubsBg(String imdb) throws Exception {
        if (!imdb.matches("tt[0-9]{7,10}")) throw new IllegalArgumentException("Invalid IMDb ID");
        List<Track> tracks = new ArrayList<>();
        String json = fetch("https://subsbg.com/stremio/subtitles/movie/" + imdb + ".json");
        if (json == null) return tracks;
        JSONArray items = new JSONObject(json).getJSONArray("subtitles");
        for (int i = 0; i < Math.min(items.length(), 20); i++) {
            JSONObject item = items.getJSONObject(i);
            String url = item.optString("url");
            if (!item.optString("lang").equals("bul")
                    || !url.matches("https://subsbg\\.com/stremio/file/[0-9]+\\.srt")) continue;
            tracks.add(new Track(url, item.optString("label", "Български · SubsBG")));
        }
        return tracks;
    }

    static String download(Track track) throws IOException {
        boolean legacy = track.url.startsWith(BulgarianSubtitleSites.SAB + "/")
                || track.url.startsWith(BulgarianSubtitleSites.UNACS + "/");
        String vtt = legacy ? BulgarianSubtitleSites.download(track.url) : fetch(track.url);
        if (vtt != null && (legacy || track.url.endsWith(".srt"))) {
            vtt = "WEBVTT\n\n" + vtt.replaceFirst("^\\uFEFF", "")
                    .replaceAll("(?m)([0-9]{2}:[0-9]{2}:[0-9]{2}),([0-9]{3})(?= --> |[ \\t]*\\r?$)", "$1.$2");
        }
        if (vtt == null || !vtt.startsWith("WEBVTT") || !vtt.contains("-->")) {
            throw new IOException("Invalid subtitle file");
        }
        return vtt;
    }

    private static String fetch(String url) throws IOException {
        org.jsoup.Connection.Response response = request(url);
        if (url.startsWith(API + "/get/") && response.statusCode() == 302) {
            String location = response.header("Location");
            if (location != null && location.startsWith("https://files.thesubtitledb.org/get/")
                    && "files.thesubtitledb.org".equals(java.net.URI.create(location).getHost())) {
                response = request(location);
            }
        }
        if (response.statusCode() == 404) return null;
        if (response.statusCode() != 200 || response.bodyAsBytes().length >= 512 * 1024) {
            throw new IOException("Subtitle service returned " + response.statusCode());
        }
        return response.charset("UTF-8").body();
    }

    private static org.jsoup.Connection.Response request(String url) throws IOException {
        return Jsoup.connect(url).userAgent("ZenoPlayTV").followRedirects(false)
                .timeout(12000).maxBodySize(512 * 1024).ignoreContentType(true)
                .ignoreHttpErrors(true).execute();
    }
}
