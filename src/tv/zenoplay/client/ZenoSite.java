package tv.zenoplay.client;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ZenoSite {
    static final String ROOT = "https://zenoplay.to/";
    static final String AGENT = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

    static final class Item {
        final String title, url, image, subtitle;
        Item(String title, String url, String image, String subtitle) {
            this.title = title;
            this.url = url;
            this.image = image;
            this.subtitle = subtitle;
        }
    }

    static String text(Element parent, String selector) {
        Element node = parent.selectFirst(selector);
        return node == null ? "" : node.text();
    }

    static String attr(Element parent, String selector, String name) {
        Element node = parent.selectFirst(selector);
        return node == null ? "" : node.attr(name);
    }

    static boolean https(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    static boolean siteUrl(String url) {
        return https(url) && "zenoplay.to".equalsIgnoreCase(URI.create(url).getHost());
    }

    static String search(String query) throws IOException {
        return ROOT + "?s=" + URLEncoder.encode(query, "UTF-8");
    }

    static Document open(String url) throws IOException {
        return open(Jsoup.newSession().userAgent(AGENT).timeout(15000), url);
    }

    private static Document open(Connection session, String url) throws IOException {
        if (!siteUrl(url)) throw new IOException("Invalid catalog URL");
        Document page = session.newRequest(url).get();
        if (!siteUrl(page.location()) || page.selectFirst("main") == null) {
            throw new IOException("Catalog page unavailable");
        }
        return page;
    }

    static List<Item> cards(Element scope) {
        List<Item> cards = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element link : scope.select("a.media-card, a.collection-card")) {
            String url = link.absUrl("href");
            String title = text(link, ".media-title, .collection-card-title");
            if (!siteUrl(url) || title.isEmpty() || !seen.add(url)) continue;
            String picture = attr(link, "img", "abs:src");
            String subtitle = text(link, ".media-year, .collection-card-meta");
            cards.add(new Item(title, url, picture, subtitle));
        }
        return cards;
    }

    static List<Item> genres(Document page) {
        List<Item> genres = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element link : page.select("a[href*=/genre/]")) {
            String url = link.absUrl("href");
            if (siteUrl(url) && !link.text().isEmpty() && seen.add(url)) {
                genres.add(new Item(link.text(), url, "", ""));
            }
        }
        return genres;
    }

    static List<Item> players(String url) throws Exception {
        Connection session = Jsoup.newSession().userAgent(AGENT).timeout(15000);
        Document page = open(session, url);
        Element panel = page.selectFirst("[data-player-panel]");
        List<Item> players = new ArrayList<>();
        if (panel == null) return players;
        String json = session.newRequest(ROOT + "wp-admin/admin-ajax.php")
                .referrer(url).header("Origin", "https://zenoplay.to")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Sec-Fetch-Site", "same-origin").header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty").ignoreContentType(true)
                .data("action", "zenoplay_player_sources")
                .data("post_id", panel.attr("data-post-id"))
                .data("token", panel.attr("data-player-token"))
                .method(Connection.Method.POST).execute().body();
        JSONObject response = new JSONObject(json);
        if (!response.optBoolean("success")) throw new IOException("Player service unavailable");
        JSONObject data = response.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("providers");
        if (list == null) return players;
        boolean movie = panel.attr("data-media-type").equals("movie");
        for (int i = 0; i < list.length(); i++) {
            JSONObject provider = list.optJSONObject(i);
            if (provider == null || !provider.optBoolean("enabled", true)) continue;
            String name = provider.optString("name");
            String source = provider.optString("url");
            if (source.isEmpty()) {
                source = provider.optString(movie ? "movie" : "tv")
                        .replace("{tmdb_id}", panel.attr("data-tmdb-id"))
                        .replace("{season}", panel.attr("data-season-number"))
                        .replace("{episode}", panel.attr("data-episode-number"));
            }
            if (!name.isEmpty() && https(source)) {
                players.add(new Item(name, source, "", provider.optString("group")));
            }
        }
        players.sort((first, second) -> Boolean.compare(second.subtitle.equals("bg"), first.subtitle.equals("bg")));
        return players;
    }
}
