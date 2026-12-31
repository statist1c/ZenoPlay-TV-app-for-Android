package tv.zenoplay.client;

import java.net.URI;
import java.util.Locale;

final class Evidence {
    static final long DAY = 86400000L;
    static String id(String value) {
        return java.util.UUID.nameUUIDFromBytes(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    static String provider(Sources.Choice c) {
        String host = URI.create(c.url).getHost().toLowerCase(Locale.ROOT);
        return host+"."+Catalog.key(c.title);
    }

    static String entry(String title, Sources.Choice c) {
        URI uri = URI.create(c.url);
        String variant = c.url.startsWith(Catalog.ZIP) ? uri.getFragment() : uri.getPath()+"?"+uri.getRawQuery();
        return id(title+"|"+provider(c)+"|"+variant+"|"+c.quality+"|"+c.subtitle);
    }

    // Only the selected document. A child image, script or analytics failure is not evidence.
    static int error(String selected, String request, int code, boolean document, boolean playing) {
        if (playing || !document || selected == null || request == null
                || !selected.split("#",2)[0].equals(request.split("#",2)[0])) return 0;
        return code==404 || code==410 ? 2 : 1;
    }

    static int availability(long expires,long now) {
        if (Math.abs(expires)<=now) return 0;
        return expires>0 ? 2 : 1;
    }

    static final class Session {
        final long start;
        long startup=-1, watched, waiting;
        int stalls, buffers, retries, recovered, height, missing, temporary;
        boolean ended, pending;
        Session(long now) { start=now; }
        void playing(long now,long extra,int pixels) {
            if (extra<=0) return;
            if (startup<0) startup=now-start;
            if (pending) { recovered++; pending=false; }
            watched+=extra;
            if (pixels>0 && pixels<=8640) height=pixels;
        }
    }

    long count, ok, failed, missing, temporary, stalls, buffers, waiting, watched, startup,
            retries, recovered, completed, last, stable, stableSamples;
    double success, weight;
    int score(long now) {
        double effective=weight*decay(now);
        if (count<3 || effective<1.5) return -1;
        double recent=success/weight;
        double historic=(ok+1.0)/(count+2);
        return (int)Math.round(100*(recent*.8+historic*.2));
    }
    double decay(long now) { return Math.pow(.5,Math.max(0,now-last)/(30.0*DAY)); }
    void add(Session s,long now) {
        missing+=s.missing; temporary+=s.temporary;
        retries+=s.retries; recovered+=s.recovered;
        boolean started=s.startup>=0;
        if (!started && s.missing==0) return;
        double d=decay(now);
        double value=0;
        if (started) {
            ok++; watched+=s.watched; startup+=s.startup;
            if (s.ended) completed++;
            buffers+=s.buffers; waiting+=s.waiting; stalls+=s.stalls;
            value=1-Math.min(.45,s.stalls*.22)-Math.min(.3,s.waiting/(double)Math.max(1,s.watched))
                    -Math.min(.15,Math.max(0,s.startup-6000)/100000.0);
            if (s.height>0 && s.watched>=60000 && s.stalls==0 && s.buffers<3) {
                stableSamples=stable==s.height ? stableSamples+1 : 1;
                stable=s.height;
            } else if (s.stalls>0 || s.buffers>=3) stableSamples=0;
        } else failed++;
        weight=weight*d+1;
        success=success*d+value;
        count++; last=now;
    }
    String encode() {
        return "1,"+count+","+ok+","+failed+","+missing+","+temporary+","+stalls+","+buffers+","+waiting+
                ","+watched+","+startup+","+retries+","+recovered+","+completed+","+last+","+stable+","+stableSamples+
                ","+success+","+weight;
    }
    static Evidence read(String value) {
        Evidence e=new Evidence();
        if (value==null) return e;
        try {
            String[] a=value.split(",");
            if (a.length!=19 || !a[0].equals("1")) return e;
            int i=1;
            e.count=Long.parseLong(a[i++]); e.ok=Long.parseLong(a[i++]); e.failed=Long.parseLong(a[i++]);
            e.missing=Long.parseLong(a[i++]); e.temporary=Long.parseLong(a[i++]); e.stalls=Long.parseLong(a[i++]);
            e.buffers=Long.parseLong(a[i++]); e.waiting=Long.parseLong(a[i++]); e.watched=Long.parseLong(a[i++]);
            e.startup=Long.parseLong(a[i++]); e.retries=Long.parseLong(a[i++]); e.recovered=Long.parseLong(a[i++]);
            e.completed=Long.parseLong(a[i++]); e.last=Long.parseLong(a[i++]); e.stable=Long.parseLong(a[i++]);
            e.stableSamples=Long.parseLong(a[i++]); e.success=Double.parseDouble(a[i++]); e.weight=Double.parseDouble(a[i]);
            return e;
        } catch (RuntimeException bad) { return new Evidence(); }
    }

    static String latin(String title) {
        String bg="абвгдежзийклмнопрстуфхцчшщъьюя";
        String[] parts="a b v g d e zh z i y k l m n o p r s t u f h ts ch sh sht a y yu ya".split(" ");
        StringBuilder out=new StringBuilder();
        for(char c:Catalog.key(title).toCharArray()) {
            int i=bg.indexOf(c);
            if(i<0) out.append(c); else out.append(parts[i]);
        }
        return out.toString();
    }
    static int relevance(String q,String name) {
        String a=latin(q), b=latin(name);
        if (a.isEmpty()) return 0;
        if (a.equals(b)) return 100;
        if (b.contains(a)) return 80;
        if (a.length()<4 || Math.abs(a.length()-b.length())>1) return 0;
        int misses=0;
        for(int i=0,j=0;i<a.length() && j<b.length();) {
            if(a.charAt(i)==b.charAt(j)){i++;j++;continue;}
            if(++misses>1) return 0;
            if(a.length()>=b.length()) i++;
            if(a.length()<=b.length()) j++;
        }
        return 55;
    }
}
