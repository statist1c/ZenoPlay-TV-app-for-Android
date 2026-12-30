package tv.zenoplay.client;

import org.jsoup.Jsoup;
import java.util.ArrayList;
import java.util.List;
import static tv.zenoplay.client.Catalog.*;
import static tv.zenoplay.client.ZenoSite.*;
import tv.zenoplay.client.Sources.Choice;

/** Offline regression checks. Run with jsoup and org.json on the JVM classpath. */
public final class CatalogTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        Page page = new Page(new String[0],null);
        Item first = new Item("Заглавие / Алтернатива", ROOT+"movie/a/", "", "2025");
        page.add(first);
        page.add(new Item("Заглавие!", NINE+"film/b", "", "2025"));
        page.add(new Item("Заглавие", ALL+"film/c", "", "2024"));
        page.add(new Item("Заглавие", ALL+"serial/d", "", "2025"));
        check(page.carry.size()==3 && alternatives(first).size()==2);
        check(page.carry.get(0)==first);
        check(!external("https://filmizip.com.evil.example/filmi/2-a.html"));
        check(!external("http://filmi9.com/serial/a"));
        check(Sources.adHost("sub.doubleclick.net") && !Sources.adHost("notdoubleclick.net"));

        List<Choice> choices = new ArrayList<>();
        choices.add(new Choice("Camera","https://cam.example/","","HD-CAM 1080p",false));
        choices.add(new Choice("BG Player","https://bg.example/","bg","",true));
        choices.add(new Choice("Movie","https://movie.example/","","HD",false));
        choices.add(new Choice("Movie 4K","https://other.example/","","",false));
        choices.add(new Choice("Copy","https://other.example/","","",false));
        choices.add(new Choice("VidSrc","https://vidsrc.sh/watch/1","en","",true));
        choices.add(new Choice("vidsrc.sh","https://vidsrc.sh/embed/1","","HD",false));
        choices.add(new Choice("Full","https://full.example/","","1080p",false));
        List<Choice> ordered = Sources.ranked(choices);
        check(ordered.size()==5 && ordered.get(0).primary);
        check(ordered.get(1).title.equals("Movie 4K") && ordered.get(2).title.equals("Full"));
        check(ordered.get(3).title.equals("VidSrc") && ordered.get(4).rank==0);

        Sources series = new Sources();
        series.include(Jsoup.parse("<main><a class=episode-card href=/episode/a/ data-season-number=2 data-episode-number=3></a></main>",ROOT+"tv-show/test/"));
        series.include(Jsoup.parse("<h1>Тест Сезон 2</h1><div class=tabs-block__series>"
                +"<span data-tv_link=3 data-source='1,2' data-abr='One,Two'></span></div>",ZIP+"seriali/1-test.html"));
        check(series.clips.size()==1 && series.clips.get("2:3").extra.size()==2);
        check(series.clips.get("2:3").extra.get(0).url.endsWith("#video1-3"));
        check(series.clips.get("2:3").zeno.equals(ROOT+"episode/a/"));
        System.out.println("Catalog tests passed");
    }
}
