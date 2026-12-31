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
        check(ordered.size()==6 && ordered.get(0).primary);
        check(ordered.get(1).title.equals("Movie 4K") && ordered.get(2).title.equals("Full"));
        check(ordered.get(3).title.equals("Movie") && ordered.get(4).title.equals("VidSrc") && ordered.get(5).rank==0);

        // A primary video can also be the first member of the sources array.
        String voe="https://voe.sx/e/demo", byse="https://bysekoze.com/e/demo2";
        org.json.JSONArray variants=new org.json.JSONArray();
        for(String url:new String[]{voe,byse,"https://bysekoze.com/go/ad","https://ads.bysekoze.com/e/ad",
                "https://bysekoze.com/e/id?redirect=ad","https://doubleclick.net/e/ad"})
            variants.put(new org.json.JSONObject().put("url",url));
        String json="{\"movie\":{\"_id\":\"demo\",\"videoUrl\":\""+voe+"\",\"sources\":"+variants+"}}";
        String htmlData="<script>self.__next_f.push([1,"+org.json.JSONObject.quote(json)+"])</script>";
        Sources combined=new Sources();
        for(String site:new String[]{NINE,ALL})combined.include(Jsoup.parse(htmlData,site+"film/demo"));
        List<Choice> merged=combined.clips.get("").resolve();
        check(merged.size()==2 && merged.get(0).url.equals(voe) && merged.get(1).url.equals(byse));
        check(merged.get(0).moviePage.isEmpty());
        check(merged.get(1).moviePage.equals(ALL+"film/demo") && merged.get(1).playerNumber==2);
        check(Evidence.error(voe,byse,404,true,false)==0);
        Page different=new Page(new String[0],null);
        different.add(new Item("Avengers: Doomsday",ALL+"film/demo","","2026"));
        different.add(new Item("Doomsday Avengers",ZIP+"filmi/2-other.html","","2026"));
        check(different.carry.size()==2);

        Sources series = new Sources();
        series.include(Jsoup.parse("<main><a class=episode-card href=/episode/a/ data-season-number=2 data-episode-number=3></a></main>",ROOT+"tv-show/test/"));
        series.include(Jsoup.parse("<h1>Тест Сезон 2</h1><div class=tabs-block__series>"
                +"<span data-tv_link=3 data-source='1,2' data-abr='One,Two'></span></div>",ZIP+"seriali/1-test.html"));
        check(series.clips.size()==1 && series.clips.get("2:3").extra.size()==2);
        check(series.clips.get("2:3").extra.get(0).url.endsWith("#video1-3"));
        check(series.clips.get("2:3").zeno.equals(ROOT+"episode/a/"));
        String embed = "https://voe.sx/e/fixture";
        for(int code:new int[]{404,410}){
            check(Evidence.error(embed,embed,code,true,false)==2);
            check(Evidence.error(embed,embed,code,false,false)==0);
            check(Evidence.error(embed,embed+"/pixel",code,true,false)==0);
            check(Evidence.error(embed,embed,code,true,true)==0);
        }
        for(int code:new int[]{401,403,429,500,-8}) check(Evidence.error(embed,embed,code,true,false)==1);
        check(Evidence.availability(-50,49)==1 && Evidence.availability(50,49)==2 && Evidence.availability(50,50)==0);
        Choice p=new Choice("Voe",embed,"","",false);
        check(!Evidence.entry("a",p).equals(Evidence.entry("b",p)));
        check(!Evidence.entry("a",p).equals(Evidence.entry("a",new Choice("Voe",embed+"?id=2","","",false))));
        Evidence r=Evidence.read("bad");
        r.add(new Evidence.Session(1),5);
        check(r.count==0);
        for(int i=1;i<=3;i++){
            Evidence.Session s=new Evidence.Session(0);
            s.playing(1000,62000,1080);
            r.add(s,i);
            if(i<3)check(r.score(i)==-1);
        }
        r=Evidence.read(r.encode());
        check(r.count==3 && r.stableSamples==3 && r.watched==186000 && r.score(4)>=90);
        Evidence.Session missing=new Evidence.Session(4);
        missing.missing++;
        r.add(missing,5);
        check(r.failed==1 && r.score(5)<90 && r.score(100*Evidence.DAY)==-1);
        check(Evidence.relevance("ekshan","Екшън")==100 && Evidence.relevance("Avengers","Avengrs")>0);
        Page archive=new Page(new String[0],null);
        archive.year="2025";archive.type="/movie/";
        archive.add(first);archive.add(new Item("Other",ALL+"serial/a","","2025"));
        archive.add(new Item("Other",ALL+"film/b","","2023"));
        Page next=new Page(new String[0],archive);
        next.add(first);
        check(next.number==2 && next.carry.size()==1 && next.more());
        check(section(ROOT+"genre/action/").length==4);
        check(parse(Jsoup.parse("<div id=dle-content><div class=poster><a href=/collections/a><img src=/x><div class=poster__title>A</div></a></div></div>",ZIP+"collections.html")).size()==1);
        String one=ROOT+"year/2026/",two=one+"page/2/";
        StringBuilder html=new StringBuilder("<a rel=next href='"+two+"'>next</a>");
        for(int i=0;i<48;i++)html.append("<a class=media-card href='/movie/test"+i+"/'><span class=media-title>Demo "+i+"</span><span class=media-year>2026</span></a>");
        for(int size:new int[]{24,36,48}){
            Page batch=page(new String[]{one,ZIP},null,size,"2026","/movie/",jobs->
                    java.util.Arrays.asList(Jsoup.parse(html.toString(),one),null));
            check(batch.items.size()==size && batch.failed.contains(ZIP) && batch.more());
            Page remainder=page(batch.next,batch,size,"2026","/movie/",jobs->
                    java.util.Arrays.asList(Jsoup.parse("<a rel=next href='"+one+"'>loop</a>",two),Jsoup.parse("",ZIP)));
            check(remainder.items.size()==48-size && remainder.number==2 && remainder.more()==(size==24));
        }
        try{
            page(new String[]{one},null,36,null,null,jobs->java.util.Collections.singletonList(null));
            throw new AssertionError("Timeout treated as exhaustion");
        }catch(java.io.IOException expected){}
        System.out.println("Catalog, player health and reliability tests passed");
    }
}
