package tv.zenoplay.client;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import static tv.zenoplay.client.ZenoSite.*;

final class Catalog {
    static final String NINE = "https://filmi9.com/", ZIP = "https://filmizip.com/",
            ALL = "https://vsichkifilmi.net/";
    private static final ExecutorService pool = Executors.newFixedThreadPool(8);
    private static final Pattern YEAR = Pattern.compile("\\b(19\\d\\d|20\\d\\d)\\b");
    static final Pattern SEASON = Pattern.compile("(?iu)(?:сезон|season)\\s*(\\d{1,4})");

    // Retain alternate detail links even when the visible card is deduplicated.
    private static final Map<String,String> genreLinks = new ConcurrentHashMap<>();
    private static final Map<String,List<String>> links = new LinkedHashMap<>(512,.75f,true);
    private static String identity(Item item) {
        return (movie(item.url) ? "m" : "s") + item.subtitle + ":" + key(base(item.title));
    }
    static synchronized List<String> alternatives(Item item) {
        List<String> found = links.get(identity(item));
        return found == null ? new ArrayList<>() : new ArrayList<>(found);
    }
    static synchronized void remember(Item item) {
        if (item.subtitle.isEmpty()) return;
        String id = identity(item);
        List<String> found = links.get(id);
        if (found == null) {
            if (links.size() >= 500) links.remove(links.keySet().iterator().next());
            links.put(id,found = new ArrayList<>());
        }
        if (found.size() < 24 && !found.contains(item.url)) found.add(item.url);
    }

    static String genreUrl(String title) {
        return genreLinks.get(key(title));
    }

    static boolean external(String url) {
        if (!https(url)) return false;
        String path = URI.create(url).getPath();
        return url.startsWith(ZIP) ? path.matches("/(?:filmi|seriali)/[0-9]+-[^/]+\\.html")
                : (url.startsWith(NINE) || url.startsWith(ALL)) && path.matches("/(?:film|serial)/[^/]+/?");
    }

    static boolean movie(String url) {
        return URI.create(url).getPath().matches("/(?:movie|film|filmi)/.+");
    }

    static boolean episode(String url) {
        return siteUrl(url) ? URI.create(url).getPath().startsWith("/episode/")
                : external(url) && url.matches(".+#ep[0-9]{1,5}");
    }

    static String key(String title) {
        return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    static String base(String title) {
        return title.split(" / | · ")[0].replaceAll("(?iu)\\s*[-–:]?\\s*(сезон|season)\\s*\\d+.*$", "")
                .replaceAll("(\\s*\\((19|20)\\d\\d\\))+$", "").trim();
    }

    static String year(String text) {
        Matcher m = YEAR.matcher(text);
        return m.find() ? m.group() : "";
    }

    static Document fetch(String url) throws IOException {
        if (siteUrl(url)) return open(url);
        if (!https(url) || !(url.startsWith(NINE) || url.startsWith(ALL) || url.startsWith(ZIP)))
            throw new IOException("Unknown catalog");
        Document doc = Jsoup.connect(url).userAgent(AGENT).timeout(url.startsWith(ALL+"search?") ? 1900 : 5200).maxBodySize(3000000).get();
        if (!https(doc.location()) || !URI.create(url).getHost().equals(URI.create(doc.location()).getHost()))
            throw new IOException("Unexpected redirect");
        return doc;
    }

    static List<Item> parse(Document doc) {
        if (siteUrl(doc.location())) {
            for (Item genre : genres(doc)) genreLinks.put(key(genre.title),genre.url);
            return cards(doc);
        }
        boolean zip = doc.location().startsWith(ZIP);
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element a : doc.select(zip ? "#dle-content .poster > a" : "a[href^=/film/],a[href^=/serial/]")) {
            String url = a.absUrl("href");
            Element img = a.selectFirst("img");
            if (zip && doc.location().startsWith(ZIP+"collections.html") && url.startsWith(ZIP+"collections/") && img != null && seen.add(url)) {
                items.add(new Item(text(a,".poster__title"),url,img.absUrl("src"),"Колекция"));
                continue;
            }
            if (!external(url) || img == null || !seen.add(url)) continue;
            String alt = img.attr("alt").trim().replaceFirst(" - (филм|сериал) онлайн.*$", "");
            String title = zip ? text(a, ".poster__title") : alt;
            Element info = a.selectFirst(".poster__info");
            String date = year(zip && info != null ? info.ownText() : alt.substring(Math.max(0, alt.length()-7)));
            String poster = img.absUrl("data-src");
            if (poster.isEmpty()) poster = img.absUrl("src");
            if (!base(title).isEmpty()) items.add(new Item(base(title), url, poster, date));
        }
        return items;
    }

    static <T> List<T> parallel(List<Callable<T>> jobs, int seconds) throws IOException {
        List<T> result = new ArrayList<>();
        try {
            for (Future<T> task : pool.invokeAll(jobs, seconds, TimeUnit.SECONDS)) {
                try { result.add(task.get()); }
                catch (CancellationException | ExecutionException ignored) { result.add(null); }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
        return result;
    }

    static String[] urls(String query, boolean movies) throws IOException {
        if (query == null) return new String[]{ROOT + (movies ? "movies/" : "tv-shows/"),
                NINE + (movies ? "filmi/1" : "seriali"), ZIP + (movies ? "filmi/" : "seriali/"),
                ALL + (movies ? "movies" : "series")};
        String q = URLEncoder.encode(query, "UTF-8");
        return new String[]{search(query), NINE+"search?term="+q,
                ZIP+"?do=search&subaction=search&story="+q, null};
    }

    static List<Item> home(List<Item> initial) throws IOException {
        List<Callable<Document>> jobs = new ArrayList<>();
        for (String url : new String[]{initial.isEmpty() ? ROOT : null,NINE+"filmi/1",NINE+"seriali",ZIP+"filmi/",ZIP+"seriali/",ALL+"movies",ALL+"series"})
            jobs.add(() -> url == null ? null : fetch(url));
        Page page = new Page(new String[0],null);
        for (Item item : initial) page.add(item);
        for (Document doc : parallel(jobs,8)) {
            if (doc == null) continue;
            int movies = 0, series = 0;
            for (Item item : parse(doc)) {
                if (!siteUrl(item.url) && (movie(item.url) ? movies : series) >= 12) {
                    remember(item);
                    continue;
                }
                int count = page.carry.size();
                page.add(item);
                if (count != page.carry.size()) {
                    if (movie(item.url)) movies++; else series++;
                }
            }
        }
        if (page.carry.isEmpty()) throw new IOException("Catalog unavailable");
        return page.carry;
    }

    static String[] section(String url) {
        if (url.equals(ROOT+"collections/")) return new String[]{url,ZIP+"collections.html"};
        if (url.startsWith(ROOT+"genre/")) {
            String genre = url.substring((ROOT+"genre/").length()).replace("/","");
            for (String line : new String[]{"action ekshun ekshan","crime kriminalen kriminalen","comedy komediya komedia",
                    "drama drama drama","thriller trilur trilar","adventure priklyuchenie prikluchenski",
                    "romance romans romantichen","horror uzhasi uzhasi","fantasy fentuzi fentazi",
                    "animation animaciya animacia","history istoricheski istoricheski","war voenen voenen",
                    "mystery misteriya misteria","science-fiction nauchna-fantastika fantastika"}) {
                String[] parts=line.split(" ");
                if (genre.equals(parts[0])) return new String[]{url,NINE+"genre/"+parts[1],ZIP+parts[2]+"/",ALL+"g/"+parts[1]};
            }
        }
        return new String[]{url};
    }

    static class Page {
        final List<Item> items = new ArrayList<>();
        final List<Item> carry = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final Map<String,Item> posters = new HashMap<>();
        final String[] next;
        Page previous;
        int number = 1;
        final Set<String> visited = new HashSet<>();
        final Set<String> failed = new HashSet<>();
        String year, type;
        Page(String[] urls, Page previous) {
            this.previous = previous;
            next = urls.clone();
            if (previous != null) {
                number = previous.number + 1;
                Page tail = this;
                for (int i=0; i<5 && tail != null; i++) tail=tail.previous;
                if (tail != null) tail.previous=null;
                visited.addAll(previous.visited);
                seen.addAll(previous.seen);
                posters.putAll(previous.posters);
                carry.addAll(previous.carry);
            }
        }
        boolean more() {
            for (String url : next) if (url != null) return true;
            return !carry.isEmpty();
        }
        void add(Item item) {
            if (year != null && (!year.equals(item.subtitle) || movie(item.url) != type.equals("/movie/"))) return;
            remember(item);
            if (item.url.contains("/collections/")) {
                if (seen.add(item.url)) carry.add(item);
                return;
            }
            String prefix = (movie(item.url) ? "m" : "s") + item.subtitle + ":";
            if (!seen.add(item.url)) return;
            // Hosts often resize the same TMDB artwork and change its extension.
            String poster = item.image.substring(item.image.lastIndexOf('/')+1)
                    .replaceFirst("^[0-9]{10}_","").replaceFirst("[.].*$","").toLowerCase(Locale.ROOT);
            if (poster.matches("[a-z0-9]{24,32}") && !item.subtitle.isEmpty()) {
                Item same = posters.get(prefix+poster);
                if (same != null) {
                    remember(new Item(same.title,item.url,item.image,same.subtitle));
                    return;
                }
                posters.put(prefix+poster,item);
            }
            for (String alias : item.title.split(" / "))
                if (seen.contains(prefix + key(alias))) return;
            for (String alias : item.title.split(" / ")) seen.add(prefix + key(alias));
            carry.add(item);
        }
    }

    static Page page(String[] urls, Page previous, int size) throws IOException {
        return page(urls,previous,size,null,null);
    }

    static Page page(String[] urls, Page previous, int size, String year, String type) throws IOException {
        return page(urls,previous,size,year,type,jobs->parallel(jobs,8));
    }
    interface Batch { List<Document> load(List<Callable<Document>> jobs) throws IOException; }

    static Page page(String[] urls, Page previous, int size, String year, String type,Batch loader) throws IOException {
        Page page = new Page(urls, previous);
        page.year=year;
        page.type=type;
        for (int batch = 0; batch < (year == null ? 3 : 8) && page.carry.size() < size && page.more(); batch++) {
            List<Callable<Document>> jobs = new ArrayList<>();
            for (String url : page.next) jobs.add(() -> url == null || page.failed.contains(url) ? null : fetch(url));
            List<Document> docs = loader.load(jobs);
            boolean loaded = false;
            for (int i = 0; i < docs.size(); i++) {
                Document doc = docs.get(i);
                String url = page.next[i];
                if (url == null) continue;
                if (doc == null) {
                    page.failed.add(url);
                    continue;
                }
                page.next[i] = null;
                if (!page.visited.add(url)) continue;
                loaded = true;
                for (Item item : parse(doc)) page.add(item);
                String next = attr(doc, "a.next.page-numbers,a[rel=next],link[rel=next]", "abs:href");
                if (url.startsWith(ZIP+"collections.html")) {
                    int n = url.contains("?p=") ? Integer.parseInt(url.substring(url.indexOf("?p=")+3))+1 : 2;
                    String target = ZIP+"collections.html?p="+n;
                    for (Element a : doc.select("a[href]")) if (target.equals(a.absUrl("href"))) next=target;
                } else if (!siteUrl(url) && next.isEmpty() && !url.contains("search")) {
                    Matcher m = Pattern.compile("(?:page/|page=|filmi/)(\\d+)").matcher(url);
                    int n = (m.find() ? Integer.parseInt(m.group(1)) : 1) + 1;
                    for (Element a : doc.select("a[href]")) {
                        String link = a.absUrl("href");
                        if (link.matches(".+(?:page/|page=|filmi/)" + n + "/?")) { next = link; break; }
                    }
                }
                if (https(next) && !page.visited.contains(next) && URI.create(url).getHost().equals(URI.create(next).getHost()))
                    page.next[i] = next;
            }
            if (!loaded && page.carry.isEmpty() && batch == 0) throw new IOException("Catalog unavailable");
            if (!loaded || Collections.frequency(Arrays.asList(page.next), null) == page.next.length) break;
        }
        if (page.carry.isEmpty() && !page.failed.isEmpty()) throw new IOException("Incomplete catalog");
        int count = Math.min(size, page.carry.size());
        page.items.addAll(page.carry.subList(0, count));
        page.carry.subList(0, count).clear();
        return page;
    }
}
