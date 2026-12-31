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
import java.util.TreeSet;
import java.util.Collections;
import org.jsoup.parser.Parser;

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

    static List<String> years() throws IOException {
        Document sitemap = Jsoup.connect(ROOT + "years-sitemap.xml").userAgent(AGENT)
                .timeout(15000).parser(Parser.xmlParser()).get();
        Set<String> years = new TreeSet<>(Collections.reverseOrder());
        for (Element location : sitemap.select("url > loc")) {
            String url = location.text();
            if (!siteUrl(url)) continue;
            String path = URI.create(url).getPath();
            if (path.matches("/year/[0-9]{4}/")) years.add(path.substring(6, 10));
        }
        if (years.isEmpty()) throw new IOException("Year index unavailable");
        return new ArrayList<>(years);
    }

    static final class YearPage {
        final Catalog.Page page;
        final List<Item> items;
        YearPage(Catalog.Page page) { this.page = page; items = page.items; }
        boolean hasNext() { return page.more(); }
    }

    static YearPage titlesByYear(String year, String type, YearPage previous, int pageSize) throws IOException {
        if (!year.matches("[0-9]{4}")) throw new IOException("Invalid year");
        String[] urls = previous == null ? new String[]{ROOT+"year/"+year+"/", Catalog.ZIP+"year/"+year+"/"} : previous.page.next;
        return new YearPage(Catalog.page(urls,previous == null ? null : previous.page,pageSize,year,type));
    }

    static List<Item> topMovies(String year, int limit) throws IOException {
        if (!year.matches("[0-9]{4}")) throw new IOException("Invalid year");
        java.util.Map<String, Item> byTitle = new java.util.HashMap<>();
        java.util.Map<String, Item> byPoster = new java.util.HashMap<>();
        YearPage batch = null;
        do {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
            batch = titlesByYear(year, "/movie/", batch, 72);
            for (Item item : batch.items) {
                if(!byTitle.containsKey(titleKey(item.title)))byTitle.put(titleKey(item.title),item);
                if (!item.image.isEmpty() && !byPoster.containsKey(posterKey(item.image))) byPoster.put(posterKey(item.image), item);
            }
            if (!batch.page.failed.isEmpty()) break;
        } while (batch.hasNext());
        List<Item> ranked = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int page = 1; page <= 4 && ranked.size() < limit; page++) {
            Document chart = Jsoup.connect("https://www.themoviedb.org/discover/movie/items")
                    .userAgent("ZenoPlayTV").timeout(10000).header("X-Requested-With", "XMLHttpRequest")
                    .data("sort_by", "popularity.desc", "release_date.gte", year + "-01-01",
                            "release_date.lte", year + "-12-31", "vote_average.gte", "6",
                            "vote_count.gte", "30", "language", "bg-BG", "page", Integer.toString(page))
                    .post();
            for (Element card : chart.select(".media-card-list .media-list-results > div[data-object-id]")) {
                String poster = attr(card, "img.poster", "src");
                Item item = poster.isEmpty() ? null : byPoster.get(posterKey(poster));
                if (item == null) item = byTitle.get(titleKey(text(card, "h2")));
                if (item != null && seen.add(item.url)) ranked.add(item);
                if (ranked.size() == limit) break;
            }
            if (chart.selectFirst("a[data-next-page]") == null) break;
        }
        return ranked;
    }

    private static String titleKey(String title) {
        return title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    private static String posterKey(String url) {
        return url.substring(url.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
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

    static String trailer(String movieId) throws IOException {
        if (!movieId.matches("[0-9]{1,12}")) return "";
        Document videos = Jsoup.connect("https://www.themoviedb.org/movie/" + movieId + "/videos?language=en-US")
                .userAgent("ZenoPlayTV/1.0.6").timeout(8000).get();
        String first = "";
        for (Element link : videos.select("a.play_trailer[data-site=YouTube][data-id]")) {
            String id = link.attr("data-id");
            String title = link.attr("data-title").toLowerCase(java.util.Locale.ROOT);
            if (!id.matches("[A-Za-z0-9_-]{11}") || !title.contains("trailer")) continue;
            String url = "https://www.youtube.com/watch?v=" + id;
            if (title.contains("official")) return url;
            if (first.isEmpty()) first = url;
        }
        return first;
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
                players.add(new Item(name, source, provider.optString("quality"), provider.optString("group")));
            }
        }
        java.util.Collections.sort(players,(first, second) -> Boolean.compare(second.subtitle.equals("bg"), first.subtitle.equals("bg")));
        return players;
    }
}
