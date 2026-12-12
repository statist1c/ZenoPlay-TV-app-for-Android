package tv.zenoplay.client;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class BulgarianSubtitleSites {
    static final String UNACS = "https://subsunacs.net";
    static final String SAB = "http://subs.sab.bz";
    private static final int MAX_FILE = 512 * 1024;
    private static final int MAX_ARCHIVE = 2 * 1024 * 1024;

    static List<MovieSubtitles.Track> unacs(String title, int year, String imdb) throws IOException {
        List<MovieSubtitles.Track> tracks = new ArrayList<>();
        Document results = session().newRequest(UNACS + "/search_ajax.php?m="
                + URLEncoder.encode(title, "UTF-8") + "&l=0&y=" + year).get();
        int checked = 0;
        for (Element link : results.select("a[href^=/subtitles/]")) {
            String path = link.attr("href");
            if (!path.matches("/subtitles/[^/?#]+-[0-9]+/")) continue;
            if (++checked > 6) break;
            Document details = session().newRequest(UNACS + path).get();
            if (!details.select("a[href$=/title/" + imdb + "/], a[href$=/title/" + imdb + "]").isEmpty()) {
                for (Element entry : details.select("a[href^=/getentry.php?]")) {
                    if (!entry.attr("href").matches("/getentry\\.php\\?id=[0-9]+&ei=[0-9]+")
                            || !entry.text().toLowerCase(Locale.ROOT).endsWith(".srt")) continue;
                    tracks.add(new MovieSubtitles.Track(UNACS + entry.attr("href"), "SubsUnacs · " + entry.text()));
                    if (tracks.size() == 10) return tracks;
                }
            }
        }
        return tracks;
    }

    static List<MovieSubtitles.Track> sab(String title, int year, String imdb) throws IOException {
        List<MovieSubtitles.Track> tracks = new ArrayList<>();
        Connection session = session();
        Document page = session.newRequest(SAB + "/?act=search").get();
        Element form = page.selectFirst("#search-adv");
        if (form == null || !form.absUrl("action").startsWith(SAB + "/index.php?")) return tracks;
        Document results = session.newRequest(form.absUrl("action")).referrer(page.location())
                .data("act", "search", "movie", title, "select-language", "2", "yr", Integer.toString(year)).post();
        int checked = 0;
        for (Element link : results.select("a[href*=act=download][href*=attach_id]")) {
            String url = link.absUrl("href");
            if (!url.matches("http://subs\\.sab\\.bz/index\\.php\\?act=download&attach_id=[0-9]+")) continue;
            if (++checked > 6) break;
            Document details = session.newRequest(url).get();
            if (!details.select("img[src$=/" + imdb + ".jpg], a[href$=/title/" + imdb + "/]").isEmpty()) {
                String attachment = url.substring(url.lastIndexOf('=') + 1);
                tracks.add(new MovieSubtitles.Track(url, "SAB · " + link.text() + " · #" + attachment));
            }
        }
        return tracks;
    }

    static String download(String url) throws IOException {
        Connection session = session();
        if (url.startsWith(UNACS + "/getentry.php?")) {
            return subtitleText(binary(session.newRequest(url), MAX_FILE));
        }
        Document page = session.newRequest(url).get();
        Element link = page.selectFirst("a.submit.btnd[href*=attach_id]");
        if (link == null || !link.absUrl("href").startsWith(SAB + "/index.php?")) {
            throw new IOException("SAB download link missing");
        }
        byte[] archive = binary(session.newRequest(link.absUrl("href")).referrer(url), MAX_ARCHIVE);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), Charset.forName("CP437"))) {
            int inspected = 0;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null && ++inspected <= 30;) {
                if (!entry.isDirectory() && entry.getName().toLowerCase(Locale.ROOT).endsWith(".srt")) {
                    return subtitleText(readSubtitleEntry(zip));
                }
                readSubtitleEntry(zip);
            }
        }
        throw new IOException("SAB archive did not contain a supported SRT");
    }

    private static byte[] readSubtitleEntry(ZipInputStream zip) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = zip.read(buffer)) != -1;) {
            if (data.size() + count >= MAX_FILE) throw new IOException("Subtitle archive entry too large");
            data.write(buffer, 0, count);
        }
        return data.toByteArray();
    }

    private static String subtitleText(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException invalidUtf8) {
            return new String(bytes, Charset.forName("windows-1251"));
        }
    }

    private static byte[] binary(Connection request, int limit) throws IOException {
        byte[] bytes = request.ignoreContentType(true).maxBodySize(limit).execute().bodyAsBytes();
        if (bytes.length >= limit) throw new IOException("Subtitle download too large");
        return bytes;
    }

    private static Connection session() {
        return Jsoup.newSession().userAgent(ZenoSite.AGENT).timeout(5000)
                .followRedirects(false).maxBodySize(MAX_ARCHIVE);
    }
}
