package tv.zenoplay.client;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;
import static tv.zenoplay.client.Smart.Feature.*;
import static tv.zenoplay.client.Evidence.*;

public final class SmartTest {
    private static SharedPreferences memory(){
        Map<String,Object> data=new HashMap<>();
        return (SharedPreferences) Proxy.newProxyInstance(SmartTest.class.getClassLoader(),
            new Class[]{SharedPreferences.class,SharedPreferences.Editor.class},(p,m,a)->{
                String op=m.getName();
                if(op.equals("getAll"))return new HashMap<>(data);
                if(op.startsWith("get"))return data.getOrDefault(a[0],a[1]);
                if(op.startsWith("put"))data.put((String)a[0],a[1]);
                if(op.equals("clear"))data.clear();
                if(op.equals("remove"))data.remove(a[0]);
                if(op.equals("contains"))return data.containsKey(a[0]);
                return p;
            });
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        Map<String,SharedPreferences> db=new HashMap<>();
        Smart.Storage storage=k->db.computeIfAbsent(k,x->memory());
        Smart a=new Smart(storage);
        for(Smart.Feature f:Smart.Feature.values())check(a.on(f)==(f==HEALTH||f==PERFORMANCE||f==DIAG));
        for(Smart.Feature f:new Smart.Feature[]{VOICE,MASK,OFFSET}){
            a.toggle(f,"A");
            check(a.on(f,"A")&&!a.on(f,"B"));
            a.toggle(f,null);check(!a.on(f,"A"));
            a.toggle(f,null);a.toggle(f,"A");
            check(a.on(f,"B")&&!a.on(f,"A"));
        }
        Sources.Choice x=new Sources.Choice("Demo","https://example.org/a","bg","HD",true);
        Sources.Choice y=new Sources.Choice("Other","https://example.org/b","","",false);
        a.toggle(RATE,null);
        a.ratings.edit().putInt(entry("A",x),1).apply();
        Session s=new Session(0);s.playing(3000,65000,720);
        for(int i=0;i<3;i++)a.finish("A",x,s);
        Smart b=new Smart(storage);
        check(b.record("total").count==3 && b.stars("A",x)==1 && b.stars("B",x)==0);
        check(b.indicator("A",x).contains("Лошо") && b.boost("A",x)<b.boost("A",y));
        b.failed(entry("A",x),2);check(b.availability(entry("A",x))==2 && b.availability(entry("B",x))==0);
        b.toggle(HEALTH,"A");b.finish("A",x,s);check(b.record("total").count==3);
        ZenoSite.Item movie=new ZenoSite.Item("Тест",ZenoSite.ROOT+"movie/demo/","","2026");
        WatchHistory history=new WatchHistory(storage.open("watch"));
        history.record(movie,65000,65);
        b.toggle(TASTE,null);
        for(int i=0;i<3;i++)b.learn(movie,"Драма");
        check(b.recommend(Collections.singletonList(movie),false).size()==1);
        b.reset(0);check(b.record("total").count==0 && b.stars("A",x)==1);
        b.reset(6);
        check(b.profile.getAll().isEmpty() && !b.on(VOICE,"B") && history.read().get(0).position==65);
        System.out.println("Smart preferences, reliability, history and reset tests passed");
    }
}
