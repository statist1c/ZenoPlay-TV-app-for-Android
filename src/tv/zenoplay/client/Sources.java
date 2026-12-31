package tv.zenoplay.client;

import org.json.*;
import org.jsoup.nodes.*;
import java.util.*;
import java.util.regex.*;
import java.util.concurrent.Callable;
import java.net.URI;
import java.io.IOException;
import static tv.zenoplay.client.ZenoSite.*;
import static tv.zenoplay.client.Catalog.*;

final class Sources {
    private static final Set<String> AD_HOSTS = new HashSet<>(Arrays.asList(
            "acscdn.com","hdbtop.com","llvpn.com","doubleclick.net","googlesyndication.com",
            "adservice.google.com","adnxs.com","popads.net","popcash.net","adsterra.com","exoclick.com",
            "ads-twitter.com","feafree.org","elfishsubduenear.com","periodpennavigation.com",
            "chaliceguzzlerlandlord.com","imasdk.googleapis.com"));

    static boolean adHost(String host) {
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        while (!AD_HOSTS.contains(host)) {
            int dot = host.indexOf('.');
            if (dot < 0) return false;
            host = host.substring(dot+1);
        }
        return true;
    }

    static final class Choice {
        final String title, url, subtitle, quality;
        String moviePage = "";
        int playerNumber;
        final boolean primary;
        final int rank;
        Choice(String name, String url, String group, String quality, boolean primary) {
            String hint = (name + " " + quality).toLowerCase(Locale.ROOT);
            boolean cam = hint.matches(".*\\b(?:hd[ -]?)?(?:cam(?:rip)?|ts|telesync|камера)\\b.*");
            int resolution = hint.matches(".*\\b(4k|2160p?|uhd)\\b.*") ? 4 :
                    hint.matches(".*\\b(1080p?|full ?hd|fhd)\\b.*") ? 3 :
                    hint.matches(".*\\b(720p?|hd)\\b.*") ? 2 : 1;
            rank = cam ? 0 : primary && group.equals("bg") ? 100 : resolution * 2 + (primary ? 1 : 0);
            this.quality = quality.matches("(?i)[0-9a-z -]{1,14}") ? quality : "";
            this.title = name;
            this.url = url;
            this.subtitle = group;
            this.primary = primary;
        }
    }

    static final class Clip {
        final String url;
        String zeno, movieId = "";
        boolean refreshed;
        final List<Choice> extra = new ArrayList<>();
        Clip(String url) { this.url = url; }

        List<Choice> resolve() throws Exception {
            List<Choice> choices = new ArrayList<>();
            if (zeno != null) {
                try {
                    for (Item p : players(zeno)) choices.add(new Choice(p.title,p.url,p.subtitle,p.image,true));
                } catch (Exception e) { if (extra.isEmpty()) throw e; }
            }
            choices.addAll(extra);
            return ranked(choices);
        }
    }

    static List<Choice> ranked(List<Choice> choices) {
        // Keep the original integration for equivalent providers when it is not CAM.
        Set<String> originals = new HashSet<>();
        for (Choice c : choices) if (c.rank > 0 && c.primary) originals.add(key(c.title));
        // Prefer the original VsichkiFilmi page for the same Byse movie embed.
        for (Choice c : choices) if (c.moviePage.startsWith(NINE)) {
            for (Choice other : choices) if (other.url.equals(c.url) && other.moviePage.startsWith(ALL)) {
                c.moviePage = other.moviePage;
                c.playerNumber = other.playerNumber;
                break;
            }
        }
        Collections.sort(choices, (a,b) -> Integer.compare(b.rank,a.rank));
        Set<String> seen = new HashSet<>();
        List<Choice> result = new ArrayList<>();
        for (Choice p : choices) {
            String name = key(p.title.replaceAll("(?i)\\s*\\b(1080p|720p|4k|hd|hdcam|cam)\\b",""));
            if (name.equals("embedm")) name = "embedmaster";
            if (name.equals("abs")) name = "abstream";
            String host = URI.create(p.url).getHost().replaceFirst("^(www|player|embed)\\.","");
            if (host.equals("vidsrc.sh")) name = "vidsrc";
            if (host.startsWith("abstream.")) name = "abstream";
            if (!p.primary && originals.contains(name)) continue;
            String variant = name+"|"+host+"|"+p.subtitle+"|"+p.quality;
            if (seen.contains(variant) || seen.contains(p.url)) continue;
            seen.add(variant);
            seen.add(p.url);
            result.add(p);
        }
        return result;
    }

    final Map<String,Clip> clips = new LinkedHashMap<>();
    final Document page = Document.createShell(ROOT);
    Sources() { page.body().appendElement("main"); }

    private void genre(String title) {
        String url = genreUrl(title);
        if (url != null) page.selectFirst("main").appendElement("a").attr("href",url).text(title);
    }
    String id = "", trailer = "", description = "";
    private final Set<String> visited = new HashSet<>();

    private Clip clip(String number, String url) {
        Clip clip = clips.get(number);
        if (clip == null) clips.put(number,clip = new Clip(url));
        return clip;
    }

    private static int season(String title) {
        Matcher m = SEASON.matcher(title);
        return m.find() ? Integer.parseInt(m.group(1)) : 1;
    }

    static JSONObject payload(Document doc) throws JSONException {
        StringBuilder json = new StringBuilder();
        String marker = "self.__next_f.push([1,";
        for (Element script : doc.select("script")) {
            String data = script.data();
            int start = data.indexOf(marker);
            if (start >= 0) json.append(new JSONTokener(data.substring(start+marker.length())).nextValue());
        }
        Matcher m = Pattern.compile("\"(?:movie|serial)\":\\{\"_id\"").matcher(json);
        while (m.find()) {
            JSONObject obj = (JSONObject)new JSONTokener(json.substring(m.start()+m.group().indexOf('{'))).nextValue();
            if (obj.has("episodes") || obj.has("videoUrl")) {
                int pos = json.indexOf("\"seasons\":[",m.end());
                if (pos >= 0) obj.put("siblings",new JSONTokener(json.substring(pos+10)).nextValue());
                return obj;
            }
        }
        throw new JSONException("No title data");
    }

    private void video(Clip clip, JSONObject video, String quality, String pageUrl) {
        JSONArray list = video.optJSONArray("sources");
        for (int i = -1; i < (list == null ? 0 : list.length()); i++) {
            JSONObject entry = i < 0 ? video : list.optJSONObject(i);
            if (entry == null) continue;
            String url = entry.optString(i < 0 ? "videoUrl" : "url");
            if (i < 0 && list != null) {
                boolean listed=false;
                for (int k=0;k<list.length();k++) if (list.optJSONObject(k)!=null && url.equals(list.optJSONObject(k).optString("url"))) listed=true;
                if (listed) continue;
            }
            if (!https(url) || url.contains("\\") || url.startsWith(ZIP)) continue;
            URI embed = URI.create(url);
            String host = embed.getHost().toLowerCase(Locale.ROOT);
            if (adHost(host)) continue;
            // Accept the provider's embedded player only, not landing pages or redirects.
            if (host.equals("bysekoze.com") || host.endsWith(".bysekoze.com")) {
                if (!host.equals("bysekoze.com") || embed.getPort()!=-1
                        || !embed.getRawPath().matches("/e/[A-Za-z0-9_-]+/?")
                        || embed.getRawQuery()!=null || embed.getRawFragment()!=null) continue;
            }
            if (host.equals("youtu.be") || host.endsWith("youtube.com")) continue;
            String name = i < 0 ? host : entry.optString("name",host);
            if (name.isEmpty()) name = host;
            Choice choice = new Choice(name,url,"",entry.optString("quality",quality),false);
            if (host.equals("bysekoze.com") && external(pageUrl) && movie(pageUrl)
                    && (pageUrl.startsWith(ALL) || pageUrl.startsWith(NINE))) {
                choice.moviePage = pageUrl;
                choice.playerNumber = Math.max(1,i+1);
            }
            clip.extra.add(choice);
        }
    }

    private void next(JSONObject obj, String url) {
        String tmdb = obj.optString("tmdb_id");
        if (!id.isEmpty() && !tmdb.isEmpty() && !id.equals(tmdb)) return;
        if (tmdb.matches("[1-9][0-9]*")) id = tmdb;
        if (description.isEmpty()) description = obj.optString("description");
        JSONArray genres = obj.optJSONArray("genres");
        for (int i=0; genres != null && i<genres.length(); i++) {
            JSONObject entry = genres.optJSONObject(i);
            if (entry != null) genre(entry.optString("name"));
        }
        String quality = obj.optString("quality");
        if (movie(url)) {
            video(clip("",url),obj,quality,url);
            return;
        }
        JSONArray episodes = obj.optJSONArray("episodes");
        int season = season(obj.optString("title"));
        for (int i = 0; episodes != null && i < episodes.length(); i++) {
            JSONObject ep = episodes.optJSONObject(i);
            if (ep == null) continue;
            int n = ep.optInt("episodeNumber",-1);
            if (n > 0) video(clip(season+":"+n,url+"#ep"+n),ep,quality,"");
        }
        JSONArray siblings = obj.optJSONArray("siblings");
        for (int i=0; siblings != null && i<siblings.length(); i++) {
            JSONObject other = siblings.optJSONObject(i);
            if (other == null || !other.optString("slug").matches("[a-z0-9-]+")) continue;
            String link = NINE+"serial/"+other.optString("slug");
            if (visited.add(link)) next(other,link);
        }
    }

    private void zip(Document doc, String url) {
        if (description.isEmpty()) description = text(doc,".page__text");
        trailer = attr(doc,".trailer","value");
        String q = text(doc,".pmovie__quality > div");
        Element tags = doc.selectFirst(".pmovie__header-tags");
        if (tags != null) for (Element a : tags.select("a")) genre(a.text());
        if (movie(url)) {
            for (Element button : doc.select(".pmovie__player-controls [data-link]")) {
                String link = button.attr("data-link");
                if (link.matches("video[0-9]+"))
                    clip("",url).extra.add(new Choice(button.text(),url+"#"+link,"",q,false));
            }
        } else {
            int season = season(text(doc,"h1"));
            for (Element e : doc.select(".tabs-block__series [data-tv_link]")) {
                String n = e.attr("data-tv_link");
                if (!n.matches("[0-9]{1,5}")) continue;
                String[] ids = e.attr("data-source").split(","), names = e.attr("data-abr").split(",");
                for (int i=0; i<Math.min(ids.length,names.length); i++) {
                    if (ids[i].matches("[0-9]+")) clip(season+":"+Integer.parseInt(n),url+"#ep"+Integer.parseInt(n))
                            .extra.add(new Choice(names[i],url+"#video"+ids[i]+"-"+n,"",q,false));
                }
            }
        }
    }

    void include(Document doc) throws Exception {
        String url = doc.location().split("#")[0];
        if (!visited.add(url)) return;
        if (siteUrl(url)) {
            String tmdb = attr(doc,"[data-tmdb-id]","data-tmdb-id");
            if (!id.isEmpty() && !tmdb.isEmpty() && !id.equals(tmdb)) return;
            if (!tmdb.isEmpty()) id = tmdb;
            if (description.isEmpty()) description = attr(doc,"main[data-description]","data-description");
            String image = attr(doc,"meta[property=og:image]","content");
            if (!image.isEmpty()) page.head().appendElement("meta").attr("property","og:image").attr("content",image);
            for (Element genre : doc.select("main a[href*=/genre/]")) page.selectFirst("main").appendChild(genre.clone());
            if (doc.selectFirst("[data-player-panel]") != null && (movie(url) || episode(url)))
                clip("",url).zeno = url;
            for (Element e : doc.select("a.episode-card")) {
                String link = e.absUrl("href");
                if (siteUrl(link) && episode(link))
                    clip(e.attr("data-season-number")+":"+e.attr("data-episode-number"),link).zeno = link;
            }
        } else if (external(url)) {
            if (url.startsWith(ZIP)) zip(doc,url);
            else next(payload(doc),url);
        }
    }

    static List<Document> matches(String search, Item item) throws Exception {
        List<Document> docs = new ArrayList<>();
        String query = key(base(item.title));
        List<String> known = alternatives(item);
        for (String link : known) {
            if (link.equals(item.url) || !URI.create(link).getHost().equals(URI.create(search).getHost())) continue;
            try { docs.add(fetch(link)); } catch (IOException ignored) {}
            if (docs.size() >= (movie(item.url) ? 4 : 8)) break;
        }
        if (!docs.isEmpty() || search.equals(ALL)) return docs;
        for (Item other : parse(fetch(search))) {
            if (movie(item.url) != movie(other.url) || !key(base(other.title)).equals(query)
                    || !item.subtitle.equals(other.subtitle) || item.url.equals(other.url)) continue;
            remember(other);
            try { docs.add(fetch(other.url)); } catch (IOException ignored) {}
            if (docs.size() >= (movie(item.url) ? 4 : 8)) break;
        }
        return docs;
    }

    private static boolean hasSource(Item item, String source) {
        for (String link : alternatives(item)) if (link.startsWith(source)) return true;
        return false;
    }

    private void linkedSeasons(Document doc) throws IOException {
        List<Callable<Document>> jobs = new ArrayList<>();
        for (Element section : doc.select("section.pmovie__related")) {
            if (!text(section,"h2").startsWith("Всички сезони")) continue;
            for (Element a : section.select(".poster > a")) {
                String link = a.absUrl("href");
                if (!link.startsWith(ZIP+"seriali/") || !external(link) || visited.contains(link)) continue;
                if (jobs.size() < 12) jobs.add(() -> fetch(link));
            }
        }
        if (jobs.isEmpty()) return;
        for (Document other : parallel(jobs,4)) {
            if (other != null && external(other.location()) && visited.add(other.location()))
                zip(other,other.location());
        }
    }

    static Sources load(Item item) throws Exception {
        Sources data = new Sources();
        String url = item.url.split("#")[0];
        try {
            Document primary = fetch(url);
            data.include(primary);
            if (!episode(item.url) && url.startsWith(ZIP+"seriali/")) data.linkedSeasons(primary);
        } catch (Exception offline) {
            if (episode(item.url) || year(item.subtitle).isEmpty()) throw offline;
        }
        if (episode(item.url)) {
            if (external(url)) {
                String number = item.url.split("#ep")[1];
                String season = item.subtitle.replaceAll("[^0-9]","");
                Clip chosen = data.clips.get(season+":"+number);
                data.clips.clear();
                if (chosen != null) data.clips.put("",chosen);
            }
        } else if (!year(item.subtitle).isEmpty()) {
            String[] searches = urls(base(item.title),movie(url));
            List<Callable<List<Document>>> jobs = new ArrayList<>();
            if (hasSource(item,ALL)) searches[3]=ALL;
            for (String search : searches) {
                if (search == null) continue;
                if (URI.create(search).getHost().equals(URI.create(url).getHost()) && alternatives(item).size()<2) continue;
                jobs.add(() -> matches(search,item));
            }
            for (List<Document> docs : parallel(jobs,6)) {
                if (docs == null) continue;
                for (Document doc : docs) {
                    try { data.include(doc); } catch (Exception unavailable) { /* Optional source. */ }
                }
            }
        }
        if (data.clips.isEmpty() && data.description.isEmpty()) throw new IOException("No details");
        data.page.selectFirst("main").attr("data-description",data.description);
        return data;
    }
}
