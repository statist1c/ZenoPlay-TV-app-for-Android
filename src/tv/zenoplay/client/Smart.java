package tv.zenoplay.client;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import static tv.zenoplay.client.Evidence.*;

final class Smart {
    enum Feature {
        HEALTH(0,true,"Интелигентна надеждност на плеърите","Запомня стартове, прекъсвания и грешки при достъпни данни за видеото."),
        RATE(0,false,"Оценяване на плеърите","Пита след гледане и пази личните ви оценки за качеството."),
        ORDER(0,false,"Адаптивно подреждане на плеърите","Използва местни оценки и надеждност при следващия избор. CAM остава последен."),
        RESUME(0,false,"Интелигентно продължаване","Отбелязва последния работещ плеър и завършените заглавия. Запазва избора откъде да започнете."),
        RECOVER(0,false,"Адаптивно възстановяване","Предлага друг плеър при повторно блокиране. Не сменя автоматично."),
        QUALITY(0,false,"Адаптивно видео качество","Препоръчва измерена стабилна резолюция след две сходни сесии с включена надеждност. Не сменя качеството."),
        AUDIO(0,false,"Предпочитан аудио език","Помни ръчния избор при достъпни HTML аудиописти. Без автоматична смяна."),
        TASTE(1,false,"Профил на филмовия вкус","Учи от гледания над минута по жанр, година и тип. Не използва оценките на плеъра."),
        SEARCH(1,false,"Интелигентно търсене","Добавя местни съвпадения по заглавие, транслитерация, правопис, година и налични описания."),
        RECOMMEND(1,false,"Персонализирани препоръки","Използва запомнените предпочитания и наличните заглавия. Нужен е натрупан профил."),
        TIME(1,false,"Препоръки според часа и деня","Сравнява типа на гледаните заглавия в същата част от деня след поне три гледания."),
        HOME(1,false,"Персонализиран начален екран","Добавя незавършени заглавия от историята при следващо отваряне на Начало."),
        MATCH(2,false,"Интелигентен подбор на субтитри","Отбелязва използваната българска писта за същия филм, плеър и времетраене. Не я зарежда автоматично."),
        STYLE(2,false,"Запомняне на предпочитанията за субтитри","Размер, цвят, фон и позиция за външни субтитри."),
        SKIP(2,false,"Пропускане на интро и финални надписи","Предлага ръчен скок след три близки отбелязвания в различни епизоди от сезона. Изисква превъртане."),
        MASK(3,false,"Маскиране на вградени субтитри","Ръчна лента върху видеото под външните субтитри. Скрива и част от картината. Без разпознаване на текст."),
        OFFSET(3,false,"Запомняне на синхронизацията","Прилага ръчна корекция само за същата външна писта, плеър и продължителност. Не анализира речта."),
        VOICE(3,false,"Озвучаване на български субтитри","Чете заредените външни субтитри с инсталиран офлайн български глас. Без превод или промяна на оригиналния звук."),
        PERFORMANCE(4,true,"Адаптивна производителност","Намалява кеша и едновременните зареждания на постери при малко памет."),
        DIAG(4,true,"Интелигентна самодиагностика","Пази последните 30 събития и време за зареждане локално. Без адреси и автоматично изпращане.");
        final int group;
        final boolean initial;
        final String title,info;
        Feature(int group,boolean initial,String title,String info) {
            this.group=group;this.initial=initial;this.title=title;this.info=info;
        }
        String description() {
            String impact = this==VOICE ? "Ниско до средно · синтез при всяка реплика" :
                    this==SEARCH || group==3 || this==PERFORMANCE ? "Ниско · кратка обработка или екранен слой" :
                    "Минимално · локални записи без анализ на видео";
            return (group==3?"Експериментално\n":"")+info+"\nОчаквано натоварване · "+impact+".\nБез изтегляне на модели.";
        }
    }
    final SharedPreferences options, stats, ratings, learned, profile, events, health;
    interface Storage { SharedPreferences open(String key); }
    Smart(Context c) {this(key->c.getSharedPreferences("smart1_"+key,0));}
    Smart(Storage storage) {
        options=storage.open("settings"); stats=storage.open("stats"); ratings=storage.open("stars");
        learned=storage.open("memory"); profile=storage.open("taste"); events=storage.open("events"); health=storage.open("availability");
    }
    void reset(int n){
        SharedPreferences[] stores={stats,ratings,learned,profile,events,options};
        for(int j=0;j<stores.length;j++)if(j==n || n==6)stores[j].edit().clear().apply();
        if(n==6 || n==0)health.edit().clear().apply();
        if(n==6 || n==2){known.clear();descriptions.clear();}
    }
    boolean on(Feature f) {return options.getBoolean(f.name(),f.initial);}
    boolean on(Feature f,String title) {
        return on(f) && (title==null || options.getBoolean(f.name()+id(title),!options.getBoolean("local"+f.name(),false)));
    }
    void toggle(Feature f,String title) {
        SharedPreferences.Editor edit=options.edit();
        boolean global=on(f),enable=!on(f,title);
        if (title==null || !on(f)) edit.putBoolean(f.name(),enable);
        if(title==null)edit.remove("local"+f.name());
        else if(!global)edit.putBoolean("local"+f.name(),true);
        if (title!=null) edit.putBoolean(f.name()+id(title),enable);
        edit.apply();
    }
    int setting(String key,String title,int fallback) {
        int global=options.getInt(key,fallback);
        return title==null ? global : options.getInt(key+id(title),global);
    }
    int availability(String k) {return Evidence.availability(health.getLong(k,0),System.currentTimeMillis());}
    void failed(String k,int type) {
        SharedPreferences.Editor edit=health.edit();
        long t=System.currentTimeMillis();
        for(Map.Entry<String,?> entry:health.getAll().entrySet())
            if(Math.abs((Long)entry.getValue())<=t)edit.remove(entry.getKey());
        edit.putLong(k,type==2?t+DAY/4:-(t+120000)).apply();
    }
    Evidence record(String k){return Evidence.read(stats.getString(k,null));}
    void finish(String title,Sources.Choice c,Session s) {
        if(s==null || c==null || !on(Feature.HEALTH,title))return;
        long t=System.currentTimeMillis();
        SharedPreferences.Editor e=stats.edit();
        for(String k:new String[]{"p."+provider(c),"t."+entry(title,c),"total"}) {
            Evidence r=record(k);r.add(s,t);
            e.putString(k,r.encode());
        }
        if(s.watched>0)e.putBoolean("view."+id(title),true);
        e.putLong("updated",t).apply();
    }
    int stars(String title,Sources.Choice c) {
        return on(Feature.RATE,title)?ratings.getInt(entry(title,c),0):0;
    }
    String indicator(String title,Sources.Choice c) {
        String k=entry(title,c);
        int stars=stars(title,c);
        String label=availability(k)==1 ? "Временно недостъпен" : "";
        if(on(Feature.HEALTH,title)) {
            Evidence e=record("t."+k);
            if(e.count<3)e=record("p."+provider(c));
            int score=e.score(System.currentTimeMillis());
            if(label.isEmpty())label=score<0?"Недостатъчно данни":(score>=85?"Надежден":e.stalls>e.count/2?"Често прекъсва":
                    e.buffers>e.count*2?"Често буферира":"Надеждност")+" ~"+score+"% · "+e.count;
        }
        if(on(Feature.RESUME,title) && provider(c).equals(learned.getString("last"+id(title),"")))
            label+=" · Последен";
        if(stars>0)label+="\n"+"★★★★★".substring(0,stars)+(stars<3?" Лошо качество":stars>=4?" Добро качество":"");
        else if(on(Feature.RATE,title))label+="\nБез оценка";
        return label.trim();
    }
    int boost(String title,Sources.Choice c) {
        if(c.rank==0)return -1000;
        int n=stars(title,c);
        int score=on(Feature.HEALTH,title)?record("p."+provider(c)).score(System.currentTimeMillis()):-1;
        return (n==0?0:(n-3)*20)+(score<0?0:score-75)-(availability(entry(title,c))==1?50:0);
    }
    void event(String label,long ms) {
        if(!on(Feature.DIAG))return;
        int n=events.getInt("n",0);
        SharedPreferences.Editor e=events.edit().putInt("n",n+1)
                .putString("log"+(n%30),android.text.format.DateFormat.format("dd.MM HH:mm",System.currentTimeMillis())+" · "+label+(ms<0?"":" · "+ms+" ms"));
        if(ms>=0)e.putLong("ms",events.getLong("ms",0)+ms).putInt("loads",events.getInt("loads",0)+1);
        e.apply();
    }
    static String period() {
        Calendar c=Calendar.getInstance();
        return c.get(Calendar.DAY_OF_WEEK)+"-"+(c.get(Calendar.HOUR_OF_DAY)/6);
    }
    void learn(ZenoSite.Item item,String genres) {
        String type=Catalog.movie(item.url)?"Филм":"Сериал";
        List<String> signals=new ArrayList<>();
        if(on(Feature.TASTE,item.url)) {
            signals.add(type);
            if(!Catalog.year(item.subtitle).isEmpty())signals.add(item.subtitle);
            if(!genres.isEmpty())signals.addAll(Arrays.asList(genres.split(" · ")));
        }
        if(on(Feature.TIME,item.url))signals.add("@"+period()+type);
        SharedPreferences.Editor e=profile.edit();
        for(String k:signals)e.putInt(k,Math.min(1000,profile.getInt(k,0)+1));
        e.apply();
    }
    final Map<String,ZenoSite.Item> known=new LinkedHashMap<>();
    final Map<String,String> descriptions=new HashMap<>();
    void index(List<ZenoSite.Item> rows) {
        if(!on(Feature.SEARCH) && !on(Feature.RECOMMEND) && !on(Feature.TIME))return;
        for(ZenoSite.Item item:rows) {
            if(item.url.contains("/collections/"))continue;
            if(known.size()>=400) {
                String k=known.keySet().iterator().next();
                known.remove(k);descriptions.remove(k);
            }
            known.put(item.url,item);
        }
    }
    List<ZenoSite.Item> search(String q,List<ZenoSite.Item> results) {
        List<ZenoSite.Item> local=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(ZenoSite.Item i:results)seen.add(Catalog.key(i.title)+i.subtitle);
        Map<String,Integer> scores=new HashMap<>();
        for(ZenoSite.Item i:known.values()) {
            int score=relevance(q,i.title);
            if(score==0 && (i.subtitle.equals(q) || descriptions.containsKey(i.url) && descriptions.get(i.url).contains(q.toLowerCase(Locale.ROOT)))) score=35;
            if(score==0 || !seen.add(Catalog.key(i.title)+i.subtitle)) continue;
            local.add(i);scores.put(i.url,score+(id(i.url).equals(learned.getString("query"+id(q),""))?4:0));
        }
        Collections.sort(local,(a,b)->scores.get(b.url)-scores.get(a.url));
        return local.subList(0,Math.min(12,local.size()));
    }
    List<ZenoSite.Item> recommend(List<ZenoSite.Item> rows,boolean time) {
        List<ZenoSite.Item> out=new ArrayList<>();
        Map<String,Integer> scores=new HashMap<>();
        for(ZenoSite.Item i:rows) {
            String type=Catalog.movie(i.url)?"Филм":"Сериал";
            int score=time ? profile.getInt("@"+period()+type,0) : profile.getInt(type,0)+profile.getInt(i.subtitle,0);
            if(!time && profile.getInt(type,0)<3) continue;
            if(!time && descriptions.containsKey(i.url))for(String genre:profile.getAll().keySet()){
                if(genre.length()>3 && !genre.startsWith("@") && descriptions.get(i.url).contains(genre.toLowerCase(Locale.ROOT)))
                    score+=profile.getInt(genre,0);
            }
            if(score<3)continue;
            scores.put(i.url,score);
            out.add(i);
        }
        Collections.sort(out,(a,b)->scores.get(b.url)-scores.get(a.url));
        return out.subList(0,Math.min(6,out.size()));
    }
}
