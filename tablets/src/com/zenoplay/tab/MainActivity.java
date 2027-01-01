package com.zenoplay.tab;

import android.app.Activity;
import static com.zenoplay.tab.Smart.Feature.*;
import com.zenoplay.tab.Smart.Feature;
import static com.zenoplay.tab.Evidence.id;
import static com.zenoplay.tab.Evidence.entry;
import static com.zenoplay.tab.Evidence.provider;
import android.app.AlertDialog;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.Intent;
import android.net.Uri;
import android.widget.HorizontalScrollView;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.widget.Toast;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.Collections;
import java.util.Scanner;
import java.util.UUID;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xff101722;
    private static final int SURFACE = 0xff202d3d;
    private static final int ACCENT = 0xff5deec1;
    private static final int MUTED = 0xffaebed2;
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    private final ExecutorService artwork = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private final ArrayDeque<Screen> back = new ArrayDeque<>();
    private FrameLayout root;
    private Screen current;
    private WebView webPlayer;
    private androidx.webkit.JavaScriptReplyProxy resumePrompt;
    private View resumeMarker;
    private boolean bysePlayer;
    private int promptKey = KeyEvent.KEYCODE_UNKNOWN;
    private MediaSession mediaSession;
    private LinearLayout playerControls;
    private HorizontalScrollView controlStrip;
    private TextView controlToggle;
    private View playControl;
    private String mediaChannel;
    private int mediaCommand;
    private boolean scriptReady;
    private boolean externalPlayer;
    private String selectedMovieId = "";
    private boolean trailerPlayer;
    private WatchHistory watchHistory;
    private Smart smart;
    private int capacity() { return posterColumns()*getPreferences(0).getInt("rows",6); }
    private final java.util.Map<String,String> genreNames = new java.util.LinkedHashMap<>();
    private boolean pressure;
    private void tune() {
        boolean small=smart.on(PERFORMANCE) && (pressure || ((android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE)).isLowRamDevice());
        cache.resize((small?8:24)*1024*1024);
        ((java.util.concurrent.ThreadPoolExecutor)artwork).setCorePoolSize(small?2:4);
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(smart!=null && level>=10 && smart.on(PERFORMANCE)) {
            pressure=true; tune(); cache.evictAll();smart.event("Освободен кеш при сигнал за памет",-1);
        }
    }
    private ZenoSite.Item watchedTitle;
    private final java.util.Map<String, Long> watchedByFrame = new java.util.HashMap<>();
    private String playbackProvider, playbackKey, playbackUrl;
    private long playbackPosition, playbackDuration;
    private String movieSubtitle = "";
    private TextView subtitleOverlay;
    private final Runnable subtitleTick = this::refreshMovieSubtitle;
    private boolean automaticRecoveryUsed;
    private double playbackRate = 1;
    private TextView playerTime;
    private boolean activityResumed;
    private final Runnable clockTick = this::refreshPlayerTime;
    private final Runnable hideControls = this::hidePlayerControls;
    private Updates updates;
    private static final int LOAD_TAG = 0x7f0f0001;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private static final class Screen {
        final View view;
        View lastFocus;
        java.util.concurrent.Future<?> task;
        Runnable refresh,reload;
        void cancel(){ if(task!=null)task.cancel(true); }
        Screen(View view) { this.view = view; }
    }

    private interface Result<T> { void accept(T data); }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        smart=new Smart(this); tune();
        watchHistory = new WatchHistory(getSharedPreferences("watch_history", MODE_PRIVATE));
        root = new FrameLayout(this);
        root.setBackgroundColor(BACKGROUND);
        setContentView(root);
        immersive();
        catalog("Начало", ZenoSite.ROOT);
        updates = new Updates(this, network);
        updates.check(false);
    }

    private void immersive() {
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(webPlayer == null ? 0 :
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) immersive();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable shape(int fill, int stroke, int width) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(8));
        if (width > 0) shape.setStroke(dp(width), stroke);
        return shape;
    }

    private void focusable(View view, Runnable action) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, shape(0xff30546a, ACCENT, 1));
        states.addState(new int[]{android.R.attr.state_focused}, shape(0xff324956, ACCENT, 3));
        states.addState(new int[]{}, shape(SURFACE, 0, 0));
        view.setBackground(states);
        view.setId(View.generateViewId());
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
    }

    private TextView button(String title, Runnable action) {
        TextView view = label(title, 15, Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), dp(10), dp(14), dp(10));
        view.setMinHeight(dp(48));
        focusable(view, action);
        return view;
    }

    private ScrollView body(LinearLayout container, LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setClipToPadding(true);
        scroll.setFillViewport(true);
        // Keep only the toolbar and bottom tabs pinned on short landscape screens.
        View shortcuts = container.getChildAt(1);
        if (shortcuts instanceof HorizontalScrollView) {
            container.removeView(shortcuts);
            LinearLayout stack = column();
            stack.addView(shortcuts);
            stack.addView(content);
            scroll.addView(stack);
        } else scroll.addView(content);
        container.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (container.getTag() instanceof View) container.addView((View)container.getTag());
        return scroll;
    }

    private TextView iconButton(int icon, String name, boolean caption, boolean active, Runnable action) {
        TextView v = label(caption ? name : "", 11, active ? ACCENT : MUTED, active);
        focusable(v, action);
        v.setContentDescription(name);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundResource(android.R.drawable.list_selector_background);
        v.setPadding(0,dp(caption?9:13),0,dp(6));
        android.graphics.drawable.Drawable image = getDrawable(icon).mutate();
        image.setTint(active ? ACCENT : caption ? MUTED : Color.WHITE);
        v.setCompoundDrawablesWithIntrinsicBounds(null,image,null,null);
        v.setCompoundDrawablePadding(dp(4));
        v.setSingleLine(true);
        if (caption && getResources().getConfiguration().screenWidthDp < 360) v.setTextSize(10);
        v.setMinHeight(dp(48));
        return v;
    }

    private LinearLayout shell(String title, boolean nav) {
        LinearLayout container = column();
        container.setBackgroundColor(BACKGROUND);
        container.setPadding(dp(12),0,dp(12),0);
        LinearLayout bar = row();
        boolean home = title.equals("Начало");
        if (!home) bar.addView(iconButton(R.drawable.nav_back,"Назад",false,false,this::onBackPressed),dp(48),dp(48));
        TextView heading = label(home ? "▶  ZenoPlay Tab" : title, home ? 24 : 20, home ? ACCENT : Color.WHITE, true);
        heading.setPadding(dp(4),dp(8),0,dp(8));
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        if (!title.equals("Търсене")) bar.addView(iconButton(R.drawable.nav_search,"Търсене",false,false,this::search),dp(48),dp(48));
        if (!title.equals("Настройки")) bar.addView(iconButton(R.drawable.nav_options,"Настройки",false,false,this::showSettings),dp(48),dp(48));
        container.addView(bar);
        if (home || title.equals("Филми") || title.equals("Сериали")) {
            LinearLayout chips = horizontalChoices(container);
            if (home) menuButton(chips,"★","ТОП Заглавия",this::topYears);
            if (!title.equals("Сериали")) menuButton(chips,"","Филми по години",()->years(true));
            if (!title.equals("Филми")) menuButton(chips,"","Сериали по години",()->years(false));
        }
        if (nav) {
            LinearLayout tabs = row();
            String[] names = {"Начало","Филми","Сериали","Жанрове","Колекции"};
            int[] icons = {R.drawable.nav_home,R.drawable.nav_film,R.drawable.nav_shows,R.drawable.nav_genres,R.drawable.nav_books};
            Runnable[] actions = {this::goHome,()->catalog("Филми",ZenoSite.ROOT+"movies/"),
                    ()->catalog("Сериали",ZenoSite.ROOT+"tv-shows/"),this::genres,
                    ()->catalog("Колекции",ZenoSite.ROOT+"collections/")};
            for (int i=0;i<names.length;i++) {
                boolean active=names[i].equals(title);
                tabs.addView(iconButton(icons[i],names[i],true,active,active?()->{}:actions[i]),
                        new LinearLayout.LayoutParams(0,-2,1));
            }
            container.setTag(tabs);
        }
        return container;
    }

    private void menuButton(LinearLayout parent, String icon, String title, Runnable action) {
        addButton(parent, icon.isEmpty()?title:icon + "  " + title, action);
        TextView view = (TextView) parent.getChildAt(parent.getChildCount() - 1);
        view.setContentDescription(title);
        view.setPadding(dp(10), dp(10), dp(10), dp(10));
    }

    private void addButton(LinearLayout parent, String title, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMargins(dp(7), dp(3), 0, dp(3));
        parent.addView(button(title, action), params);
    }

    private Screen show(View layout) {
        if (current != null) {
            current.lastFocus = root.findFocus();
            back.push(current);
            if(back.size()>10) {
                Screen home=back.removeLast();
                back.removeLast().cancel();
                back.addLast(home);
            }
        }
        current = new Screen(layout);
        attach(current);
        return current;
    }

    private void attach(Screen screen) {
        immersive();
        root.removeAllViews();
        root.addView(screen.view, new FrameLayout.LayoutParams(-1, -1));
        if (screen.lastFocus != null) screen.lastFocus.requestFocus();
    }

    private <T> void load(LinearLayout content, Callable<T> job, Result<T> render) {
        Screen owner=current;
        owner.cancel();
        long started=android.os.SystemClock.elapsedRealtime();
        Object request = new Object();
        content.setTag(LOAD_TAG, request);
        content.removeAllViews();
        content.addView(label("Зареждане…", 19, MUTED, false));
        owner.task=network.submit(() -> {
            try {
                T data = job.call();
                runOnUiThread(() -> {
                    if (isDestroyed() || (owner!=current && !back.contains(owner)) || content.getTag(LOAD_TAG) != request) return;
                    content.removeAllViews();
                    smart.event("Зареждане",android.os.SystemClock.elapsedRealtime()-started);
                    render.accept(data);
                    focusContent(content);
                });
            } catch (Exception failure) {
                if (Thread.currentThread().isInterrupted()) return;
                runOnUiThread(() -> {
                    if (isDestroyed() || (owner!=current && !back.contains(owner)) || content.getTag(LOAD_TAG) != request) return;
                    content.removeAllViews();
                    smart.event("Неуспешна заявка",-1);
                    content.addView(label("Данните не са достъпни в момента.", 19, MUTED, false));
                    addButton(content, "Опитай отново", () -> load(content, job, render));
                    focusContent(content);
                });
            }
        });
    }

    private void focusContent(LinearLayout content) {
        if (current != null && current.view.findViewById(content.getId()) == content) {
            View focused = root.findFocus();
            if (focused == null || focused.getClass() != EditText.class) content.requestFocus();
        }
    }

    private LinearLayout content(LinearLayout shell) {
        LinearLayout view = column();
        view.setId(View.generateViewId());
        body(shell, view);
        return view;
    }

    private void goHome() {
        Screen home = back.peekLast();
        current.cancel();
        for(Screen old:back)if(old!=home)old.cancel();
        back.clear();
        if (home != null) {
            current = home;
            attach(home);
        } else {
            current = null;
            catalog("Начало", ZenoSite.ROOT);
        }
    }

    private void catalog(String title, String url) {
        boolean home = url.equals(ZenoSite.ROOT);
        LinearLayout shell = shell(title, true);
        LinearLayout content = content(shell);
        show(shell);
        if (home) {
            Screen owner=current;
            load(content, () -> {
                try {return Catalog.parse(Catalog.fetch(ZenoSite.ROOT));}
                catch(Exception error){return new java.util.ArrayList<ZenoSite.Item>();}
            }, initial -> {
                if(smart.on(HOME)) {
                    java.util.ArrayList<ZenoSite.Item> unfinished=new java.util.ArrayList<>();
                    for(WatchHistory.Entry e:watchHistory.read())
                        if(getSharedPreferences("playback",0).getLong(e.item.url,0)>=15 && unfinished.size()<posterColumns()) unfinished.add(e.item);
                    section(content,"Продължи да гледаш",unfinished);
                }
                LinearLayout movies=column(), series=column();
                content.addView(label("Филми",22,ACCENT,true));content.addView(movies);
                content.addView(label("Сериали",22,ACCENT,true));content.addView(series);
                homeRows(movies,series,initial);
                owner.task=network.submit(()->{
                    try {
                        List<ZenoSite.Item> all=Catalog.home(initial);
                        runOnUiThread(()->{
                            if(isDestroyed() || (current!=owner && !back.contains(owner)))return;
                            java.util.ArrayList<ZenoSite.Item> more=new java.util.ArrayList<>(all);
                            more.removeAll(initial);
                            homeRows(movies,series,more);
                            if(smart.on(RECOMMEND))section(content,"За теб · по тип и година",smart.recommend(all,false));
                            if(smart.on(TIME))section(content,"Според деня и часа",smart.recommend(all,true));
                            if(initial.isEmpty())focusContent(content);
                        });
                    } catch(Exception failure) {
                        if(initial.isEmpty())runOnUiThread(()->addButton(content,"Опитай отново",()->catalog(title,url)));
                    }
                });
            });
        } else if (url.equals(ZenoSite.ROOT + "movies/") || url.equals(ZenoSite.ROOT + "tv-shows/")) {
            int size = capacity();
            load(content, () -> Catalog.page(Catalog.urls(null,url.endsWith("movies/")),null,size),
                    page -> merged(content,title,page));
        } else {
            int size=capacity();
            load(content, () -> Catalog.page(Catalog.section(url),null,size),page -> merged(content,title,page));
        }
    }

    private void merged(LinearLayout content, String title, Catalog.Page page) {
        grid(content,page.items);
        if(!page.failed.isEmpty()) {
            smart.event("Частични резултати от каталога",-1);
            content.addView(label("Част от източниците не отговориха. Ще опитаме пак на следващата страница.",15,MUTED,false));
        }
        if (page.items.isEmpty()) content.addView(label("Няма намерени заглавия.",19,MUTED,false));
        LinearLayout paging = row();
        if (page.previous != null) addButton(paging,"‹ Предишна", () -> {
            LinearLayout shell = shell(title,true);
            LinearLayout previous = content(shell);
            show(shell);
            merged(previous,title,page.previous);
            focusContent(previous);
        });
        numbers(paging,page,target->{
            LinearLayout shell=shell(title,true), previous=content(shell);
            show(shell);merged(previous,title,target);focusContent(previous);
        });
        if (page.more()) addButton(paging,"Следваща ›", () -> {
            LinearLayout shell = shell(title,true);
            LinearLayout next = content(shell);
            show(shell);
            int size = capacity();
            load(next, () -> Catalog.page(page.next,page,size,page.year,page.type), result -> merged(next,title,result));
        });
        if (paging.getChildCount() > 0) {
            HorizontalScrollView pages = new HorizontalScrollView(this);
            pages.addView(paging);
            content.addView(pages);
        }
    }

    private void section(LinearLayout content,String title,List<ZenoSite.Item> items) {
        if(items.isEmpty())return;
        content.addView(label(title,22,ACCENT,true));
        grid(content,items);
    }
    private void homeRows(LinearLayout movies,LinearLayout series,List<ZenoSite.Item> items){
        java.util.ArrayList<ZenoSite.Item> m=new java.util.ArrayList<>(), t=new java.util.ArrayList<>();
        for(ZenoSite.Item i:items) (Catalog.movie(i.url)?m:t).add(i);
        grid(movies,m,true);grid(series,t,true);
    }

    private void genres() {
        LinearLayout shell = shell("Жанрове", true);
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> ZenoSite.genres(ZenoSite.open(ZenoSite.ROOT)), items -> {
            LinearLayout line = null;
            for (int i = 0; i < items.size(); i++) {
                if (i % categoryColumns() == 0) line = categoryRow(content);
                ZenoSite.Item item = items.get(i);
                categoryTile(line, item.title.replace("Научна-фантастика", "Научна фантастика"),
                        () -> catalog(item.title, item.url));
            }
            if (items.isEmpty()) content.addView(label("Няма налични жанрове.", 19, MUTED, false));
        });
    }

    private int categoryColumns() { return getResources().getConfiguration().smallestScreenWidthDp < 600 ? 2 : 4; }

    private LinearLayout categoryRow(LinearLayout content) {
        LinearLayout line = row();
        line.setBaselineAligned(false);
        line.setWeightSum(categoryColumns());
        content.addView(line, new LinearLayout.LayoutParams(-1, -2));
        return line;
    }

    private void categoryTile(LinearLayout line, String title, Runnable action) {
        TextView tile = button(title, action);
        tile.setPadding(dp(8), dp(5), dp(8), dp(5));
        tile.setMaxLines(2);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(58), 1);
        params.setMargins(dp(5), dp(5), dp(5), dp(5));
        line.addView(tile, params);
    }

    private void years(boolean movies) {
        String type = movies ? "Филми" : "Сериали";
        LinearLayout shell = shell(type + " по години", true);
        LinearLayout content = content(shell);
        show(shell);
        load(content, ZenoSite::years, years -> {
            LinearLayout line = null;
            for (int i = 0; i < years.size(); i++) {
                if (i % categoryColumns() == 0) line = categoryRow(content);
                String year = years.get(i);
                categoryTile(line, year, () -> yearCatalog(movies, year, null));
            }
        });
    }

    private void yearCatalog(boolean movies, String year, ZenoSite.YearPage previous) {
        String title = (movies ? "Филми" : "Сериали") + " · " + year;
        LinearLayout shell = shell(title, false);
        LinearLayout content = content(shell);
        show(shell);
        int pageSize = capacity();
        load(content, () -> ZenoSite.titlesByYear(year, movies ? "/movie/" : "/tv-show/", previous, pageSize),
                page -> merged(content,title,page.page));
    }

    private void numbers(LinearLayout row,Catalog.Page page,Result<Catalog.Page> go){
        java.util.ArrayDeque<Catalog.Page> pages=new java.util.ArrayDeque<>();
        for(Catalog.Page p=page;p!=null && pages.size()<5;p=p.previous)pages.push(p);
        for(Catalog.Page p:pages){
            if(p==page)row.addView(label("  "+p.number+"  ",19,ACCENT,true));
            else addButton(row,""+p.number,()->go.accept(p));
        }
    }

    private void topYears() {
        LinearLayout shell = shell("ТОП Заглавия", false);
        LinearLayout content = content(shell);
        show(shell);
        int currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
        load(content, ZenoSite::years, years -> {
            LinearLayout line = null;
            int index = 0;
            for (String year : years) {
                if (Integer.parseInt(year) > currentYear) continue;
                if (index++ % categoryColumns() == 0) line = categoryRow(content);
                categoryTile(line, year, () -> topMovies(year));
            }
        });
    }

    private void topMovies(String year) {
        LinearLayout shell = shell("ТОП Заглавия · " + year, false);
        shell.addView(label("TMDB · Популярност и зрителски оценки", 14, MUTED, false));
        LinearLayout content = content(shell);
        show(shell);
        int size=capacity();
        load(content, () -> ZenoSite.topMovies(year,size), items -> {
            if (items.isEmpty()) {
                content.addView(label("Няма намерени съвпадения в ZenoPlay за тази година.", 17, MUTED, false));
            } else {
                grid(content, items);
            }
        });
    }

    private java.util.ArrayList<String> recentSearches() {
        java.util.ArrayList<String> terms = new java.util.ArrayList<>();
        String stored = getSharedPreferences("search", MODE_PRIVATE).getString("recent", "[]");
        try {
            JSONArray array = new JSONArray(stored);
            for (int i = 0; i < Math.min(array.length(), 20); i++) {
                String term = array.optString(i);
                if (!term.isEmpty()) terms.add(term);
            }
        } catch (org.json.JSONException ignored) {
            // Recover from invalid local history.
        }
        return terms;
    }

    private void rememberSearch(String query) {
        java.util.ArrayList<String> terms = recentSearches();
        for(int i=terms.size()-1;i>=0;i--)if(query.equalsIgnoreCase(terms.get(i)))terms.remove(i);
        terms.add(0, query);
        JSONArray array = new JSONArray(terms.subList(0, Math.min(20, terms.size())));
        getSharedPreferences("search", MODE_PRIVATE).edit().putString("recent", array.toString()).apply();
    }

    private void showRecentSearches(LinearLayout line, EditText input, Runnable submit) {
        line.removeAllViews();
        java.util.ArrayList<String> terms = recentSearches();
        if (terms.isEmpty()) return;
        TextView more = button("...", () -> new AlertDialog.Builder(this).setTitle("Последни търсения")
                .setItems(terms.toArray(new String[0]), (dialog, position) -> {
                    input.setText(terms.get(position));
                    submit.run();
                }).setNegativeButton("Назад", null).show());
        more.setContentDescription("Всички последни търсения");
        more.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int gap = dp(6);
        int available = getResources().getDisplayMetrics().widthPixels - 2 * dp(12)
                - more.getMeasuredWidth() - gap;
        for (int i = 0; i < Math.min(10, terms.size()); i++) {
            String term = terms.get(i);
            TextView chip = button(term, () -> {
                input.setText(term);
                submit.run();
            });
            chip.setTextSize(13);
            chip.setPadding(dp(9), dp(6), dp(9), dp(6));
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMaxWidth(dp(155));
            chip.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            if (chip.getMeasuredWidth() + gap > available) break;
            available -= chip.getMeasuredWidth() + gap;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(gap);
            line.addView(chip, params);
        }
        line.addView(more);
    }

    private LinearLayout horizontalChoices(LinearLayout content) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setFocusable(false);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout choices = row();
        choices.setGravity(Gravity.TOP | Gravity.START);
        choices.setBaselineAligned(false);
        choices.setPadding(0, dp(4), dp(6), dp(5));
        scroll.addView(choices);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        return choices;
    }

    private void setting(LinearLayout content,String title,Runnable run){
        TextView v=button(title,run);
        v.setMinHeight(dp(55));
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(dp(4),dp(4),dp(4),dp(4));
        content.addView(v,lp);
    }

    private void showSettings() {
        LinearLayout shell=shell("Настройки",false), pane=content(shell);
        setting(pane,"▦   Размер на каталога  ·  "+getPreferences(0).getInt("rows",6)+" реда",()->{
            String[] options={"Компактен · 4 реда","Стандартен · 6 реда","Разширен · 8 реда"};
            new AlertDialog.Builder(this).setTitle("Повече редове изискват повече памет и време за зареждане.")
                    .setSingleChoiceItems(options,(getPreferences(0).getInt("rows",6)-4)/2,(d,i)->{
                        getPreferences(0).edit().putInt("rows",4+i*2).apply();
                        ((TextView)pane.getChildAt(0)).setText("▦   Размер на каталога  ·  "+(4+i*2)+" реда");d.dismiss();
                    }).show();
        });
        setting(pane,"✦   Интелигентни функции",this::smartMenu);
        setting(pane,"◷   История",this::showWatchHistory);
        setting(pane,"↻   Обновявания",()->updates.check(true));
        setting(pane,"⚙   Опции за обновяване",()->updates.settings());
        android.widget.CheckBox check=new android.widget.CheckBox(this);
        check.setText("Проверявай WebView при отваряне на плеъра");
        check.setMinHeight(dp(55));
        check.setChecked(getPreferences(0).getBoolean("webViewCheck",true));
        check.setOnCheckedChangeListener((b,on)->{
            getPreferences(0).edit().putBoolean("webViewCheck",on).apply();
            if(on)webViewChecked=false;
        });
        pane.addView(check);
        setting(pane,"▤   Промени  ·  ZenoPlay Tab 1.7.5",this::showChanges);
        show(shell);pane.requestFocus();
    }

    private void smartMenu(){
        LinearLayout shell=shell("Интелигентни функции",false),pane=content(shell);
        String[] groups={"Плеъри и възпроизвеждане","Каталог и препоръки","Субтитри и сериали",
                "Експериментални функции","Производителност и диагностика"};
        setting(pane,"▥   Статистика и научени предпочитания",this::dashboard);
        for(int i=0;i<groups.length;i++){
            int group=i;
            setting(pane,"›   "+groups[i],()->featureGroup(groups[group],group));
        }
        setting(pane,"⚙   Управление на данните",this::manage);
        setting(pane,"ⓘ   Съвместимост и ресурси",this::compatibility);
        show(shell);pane.requestFocus();
    }

    private void compatibility(){
        new AlertDialog.Builder(this).setTitle("Локална обработка · 0 MB допълнителни модели")
                .setMessage("Озвучаването изисква външни български субтитри, съвместим WebView и инсталиран офлайн глас. Маската покрива избрана област без разпознаване на надписи.\n\nНяма достъп до отделни аудио канали и видеокадри за надеждна обработка. Превод, AI дублаж, автоматично премахване на текст, изравняване на звука и синхронизиране по реч не се поддържат.\n\nПосоченото натоварване е ориентировъчно. Настройките и статистиката се пазят само на устройството.")
                .setPositiveButton("Назад",null).show();
    }

    private void featureGroup(String title,int index){
        LinearLayout shell=shell(title,false),pane=content(shell);
        for(Feature f:Feature.values())if(f.group==index){
            TextView v=button("",()->{});
            Runnable paint=()->v.setText((smart.on(f)?"✓ Включено   ":"○ Изключено   ")+f.title+"\n"+f.description());
            v.setGravity(Gravity.START);
            paint.run();
            focusable(v,()->{
                smart.toggle(f,null);paint.run();
                if(f==PERFORMANCE)tune();
                if(f==HOME || f==TIME || f==RECOMMEND)toast("Промяната се вижда при ново зареждане на Начало.");
            });
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.setMargins(0,dp(4),0,dp(4));pane.addView(v,lp);
            if(adjustable(f))setting(pane,"   ↳ Общи настройки · "+f.title,()->adjust(f,null));
        }
        if(index==3)setting(pane,"Съвместимост и ограничения",this::compatibility);
        show(shell);pane.requestFocus();
    }

    private void manage(){
        LinearLayout shell=shell("Управление на данните",false),pane=content(shell);
        String[] names={"Изчисти статистиката за надеждност","Изчисти оценките","Нулирай научените предпочитания",
                "Нулирай профила и препоръките","Изчисти диагностиката","Възстанови препоръчителните настройки","Нулирай всички интелигентни функции"};
        for(int i=0;i<names.length;i++){
            int n=i;
            setting(pane,names[i],()->new AlertDialog.Builder(this).setTitle(names[n]+"?")
                .setMessage("Историята на гледане и настройките извън интелигентните функции ще се запазят.")
                .setNegativeButton("Отказ",null).setPositiveButton("Потвърди",(d,w)->{
                    smart.reset(n);
                    tune();toast("Готово");
                }).show());
        }
        show(shell);pane.requestFocus();
    }

    private String diagnostics(){
        Evidence total=smart.record("total");
        int loads=smart.events.getInt("loads",0);
        StringBuilder log=new StringBuilder("ZenoPlay Tab 1.7.5 · Android API "+android.os.Build.VERSION.SDK_INT);
        log.append("\nУспешни стартове · ").append(total.ok).append("    Неуспешни · ").append(total.failed)
            .append("\n404/410 · ").append(total.missing).append("    Временни проблеми · ").append(total.temporary)
            .append("\nБлокирания · ").append(total.stalls).append("    Буферирания · ").append(total.buffers)
            .append("  (").append(total.waiting/1000).append(" сек.)")
            .append("\nПрезареждания · ").append(total.retries).append("    Възстановени · ").append(total.recovered);
        if(total.ok>0)log.append("\nСредно до засечено гледане · ").append(total.startup/total.ok).append(" ms");
        if(loads>0)log.append("\nСредно зареждане на списък или екран · ").append(smart.events.getLong("ms",0)/loads).append(" ms");
        Runtime r=Runtime.getRuntime();
        log.append("\nJava памет · ").append((r.totalMemory()-r.freeMemory())/1048576).append(" MB    Кеш · ").append(cache.size()/1048576).append(" MB");
        if(total.stalls>2)log.append("\nПовтарящо се блокиране. Сравнете с друг плеър.");
        if(!supportsProgress())log.append("\nWebView не подава статистика за напредъка.");
        int n=smart.events.getInt("n",0);
        for(int i=n-1;i>=Math.max(0,n-30);i--)log.append('\n').append(smart.events.getString("log"+i%30,""));
        return log.toString();
    }

    private void dashboard(){
        LinearLayout shell=shell("Статистика на интелигентните функции",false),pane=content(shell);
        Evidence total=smart.record("total");
        int active=0,stars=0;
        for(Feature f:Feature.values())if(smart.on(f))active++;
        for(String k:smart.ratings.getAll().keySet())if(k.startsWith("name"))stars++;
        pane.addView(label("Активни функции · "+active+"    Сесии · "+total.count+"    Оценки · "+stars+
                "\nОтчетено гледане · "+watchTime(total.watched/1000)+"    Завършени · "+total.completed,17,ACCENT,true));
        int viewed=0;
        for(String key:smart.stats.getAll().keySet())if(key.startsWith("view."))viewed++;
        int entries=0,bytes=0;
        for(android.content.SharedPreferences store:new android.content.SharedPreferences[]{smart.stats,smart.learned,smart.ratings,smart.profile,smart.health,smart.options,smart.events}){
            java.util.Map<String,?> snapshot=store.getAll();
            entries+=snapshot.size();
            bytes+=snapshot.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
        pane.addView(label("Различни гледани заглавия и епизоди · "+viewed+"    Записи · "+entries+"    Данни без файлови заглавки · около "+(bytes+1023)/1024+" KB\n"+
            "Стартове · "+total.ok+"    Липсващи · "+total.missing+"    Временни грешки · "+total.temporary+
            "    Възстановявания · "+total.recovered+" от "+total.retries+
            (total.ok==0?"":"\nСредно до отчетен напредък · "+total.startup/total.ok+" ms    Средно гледане · "+watchTime(total.watched/total.ok/1000)),15,MUTED,false));
        if(total.count==0)pane.addView(label("Все още няма достатъчно данни.",16,MUTED,false));
        long last=smart.stats.getLong("updated",0);
        if(last>0)pane.addView(label("Последен запис · "+android.text.format.DateFormat.format("dd.MM.yyyy HH:mm",last),15,MUTED,false));
        setting(pane,"Запази диагностичен отчет без адреси и заглавия",()->{
            try{startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                    .setType("text/plain").addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    .putExtra(android.content.Intent.EXTRA_TITLE,"ZenoPlay.txt"),170);}
            catch(RuntimeException e){toast("Устройството няма приложение за запис на файлове.");}
        });
        java.util.ArrayList<String> names=new java.util.ArrayList<>();
        for(String k:smart.stats.getAll().keySet())if(k.startsWith("p."))names.add(k);
        Collections.sort(names,(a,b)->Long.compare(smart.record(b).count,smart.record(a).count));
        if(!names.isEmpty())pane.addView(label("По брой сесии",17,ACCENT,true));
        int highest=-1;
        String reliable="";
        for(String k:names){
            Evidence e=smart.record(k);int score=e.score(System.currentTimeMillis());
            if(score>highest){highest=score;reliable=k.substring(2);}
            setting(pane,k.substring(2)+"   ·   "+e.count+" сесии   ·   "+(score<0?"Недостатъчно данни":"~"+score+"%"),()->
                new AlertDialog.Builder(this).setTitle("Надеждност")
                    .setMessage("Успешни стартове · "+e.ok+"\nГрешки · "+e.failed+"\nБлокирания · "+e.stalls+
                            "\nБуферирания · "+e.buffers+"\nОценката отчита последните сесии с по-голяма тежест.").setPositiveButton("Назад",null).show());
        }
        for(String k:smart.ratings.getAll().keySet())if(k.startsWith("name")){
            String key=k.substring(4), name=smart.ratings.getString(k,"");
            setting(pane,name+" · "+smart.ratings.getInt(key,0)+" ★",()->rating(key,name));
        }
        StringBuilder info=new StringBuilder("Запомнени предпочитания");
        if(highest>=0)info.append("\nНай-висока измерена надеждност · ").append(reliable).append(" · ~").append(highest).append("%");
        for(String k:names){
            Evidence e=smart.record(k);
            if(e.stableSamples>=2)info.append("\nСтабилна резолюция · ").append(k.substring(2)).append(" · ").append(e.stable).append("p");
        }
        for(String k:smart.profile.getAll().keySet())if(!k.startsWith("@") && smart.profile.getInt(k,0)>=3)
            info.append("\n").append(k).append(" · ").append(smart.profile.getInt(k,0)).append(" гледания");
        if(smart.learned.contains("audio"))info.append("\nИзбран език · ").append(smart.learned.getString("audio",""));
        if(smart.learned.contains("voice"))info.append("\nОфлайн глас · ").append(smart.learned.getString("voice",""));
        info.append("\nДопълнителни модели · 0 MB\n").append(diagnostics());
        for(String line:info.toString().split("\n")){
            TextView v=label(line,15,MUTED,false);v.setFocusable(true);v.setPadding(0,dp(4),0,dp(4));pane.addView(v);
        }
        show(shell);pane.requestFocus();
    }

    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==170 && result==RESULT_OK && data!=null && data.getData()!=null){
            String report=diagnostics();
            network.execute(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){
                    out.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    runOnUiThread(()->toast("Отчетът е записан."));
                }catch(Exception e){runOnUiThread(()->toast("Неуспешен запис."));}
            });
        }
    }

    private void showWatchHistory() {
        LinearLayout shell = shell("История", false);
        LinearLayout content = content(shell);
        List<WatchHistory.Entry> entries = watchHistory.read();
        if (entries.isEmpty()) content.addView(label("Тук ще се появят последно гледаните заглавия.", 17, MUTED, false));
        for (WatchHistory.Entry entry : entries) {
            LinearLayout title = column();
            title.setPadding(dp(13), dp(10), dp(13), dp(10));
            focusable(title, () -> details(entry.item));
            TextView name = label(entry.item.title, 17, Color.WHITE, true);
            title.addView(name);
            String season = entry.item.subtitle;
            if (season.startsWith("Сезон ")) title.addView(label(season, 14, ACCENT, true));
            title.addView(label("Общо гледано " + watchTime(entry.watchedMs / 1000)
                    + "   ·   Стигнато до " + watchTime(entry.position), 14, MUTED, false));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(8);
            content.addView(title, params);
        }
        show(shell);
        content.requestFocus();
    }

    private static String watchTime(long seconds) {
        long hours = seconds / 3600;
        if (hours > 0) return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60);
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void showChanges() {
        LinearLayout shell = shell("Промени", false);
        LinearLayout content = column();
        ScrollView scroll = body(shell, content);
        scroll.setFocusable(true);
        try (Scanner scanner = new Scanner(getResources().openRawResource(R.raw.changelog), "UTF-8")) {
            TextView changes = label(scanner.useDelimiter("\\A").next().trim(), 17, Color.WHITE, false);
            changes.setLineSpacing(dp(4), 1f);
            content.addView(changes);
        }
        show(shell);
        scroll.requestFocus();
    }

    private void search() {
        LinearLayout shell = shell("Търсене", true);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(MUTED);
        input.setHint("Заглавие на филм или сериал");
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        LinearLayout form = row();
        form.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        shell.addView(form);
        LinearLayout recent = row();
        recent.setBaselineAligned(false);
        shell.addView(recent, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout content = content(shell);
        Runnable submit = () -> {
            String query = input.getText().toString().trim();
            if (query.isEmpty()) {
                input.requestFocus();
                return;
            }
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(input.getWindowToken(), 0);
            rememberSearch(query);
            form.getChildAt(1).requestFocus();
            int size = capacity();
            load(content, () -> Catalog.page(Catalog.urls(query,true),null,size),
                    page -> {
                        content.setTag(query);
                        merged(content,"Търсене · "+query,page);
                        if(smart.on(SEARCH))section(content,"Близки съвпадения в разгледаните заглавия",smart.search(query,page.items));
                    });
        };
        Runnable search = () -> {
            submit.run();
            showRecentSearches(recent, input, () -> form.getChildAt(1).performClick());
        };
        addButton(form, "Търси", search);
        showRecentSearches(recent, input, search);
        input.setId(View.generateViewId());
        form.getChildAt(1).setNextFocusLeftId(input.getId());
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search.run();
            return true;
        });
        show(shell);
        input.requestFocus();
    }

    private int posterColumns() {
        int width = getResources().getDisplayMetrics().widthPixels - 2 * dp(12);
        return Math.max(2, Math.min(8, width / dp(120)));
    }

    private void grid(LinearLayout content, List<ZenoSite.Item> items) {
        grid(content, items, false);
    }

    // Measure against the available window, including split screen and rotation.
    private final class Posters extends ViewGroup {
        private int columns, cell, height;
        Posters() { super(MainActivity.this); }
        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            columns = Math.max(2,Math.min(8,width/dp(120)));
            cell = width/columns;
            int poster = Math.max(1,(cell-dp(18))*3/2);
            height = 0;
            for (int i=0;i<getChildCount();i++) {
                LinearLayout card=(LinearLayout)getChildAt(i);
                card.getChildAt(0).getLayoutParams().height=poster;
                card.measure(MeasureSpec.makeMeasureSpec(Math.max(1,cell-dp(8)),MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                height=Math.max(height,card.getMeasuredHeight()+dp(10));
            }
            setMeasuredDimension(width,height*((getChildCount()+columns-1)/columns));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            for(int i=0;i<getChildCount();i++) {
                View card=getChildAt(i);
                int x=i%columns*cell+dp(4), y=i/columns*height+dp(4);
                card.layout(x,y,x+card.getMeasuredWidth(),y+card.getMeasuredHeight());
            }
        }
    }

    private void grid(LinearLayout content, List<ZenoSite.Item> items, boolean appendHome) {
        if (items.isEmpty()) return;
        smart.index(items);
        Posters posters;
        if (appendHome && content.getChildCount()>0) posters=(Posters)content.getChildAt(0);
        else {
            posters=new Posters();
            content.addView(posters,new LinearLayout.LayoutParams(-1,-2));
        }
        int cardPadding=dp(5);
        for (ZenoSite.Item item:items) {
            LinearLayout card = column();
            card.setPadding(cardPadding, cardPadding, cardPadding, dp(6));
            focusable(card, () -> {
                if(smart.on(SEARCH) && content.getTag() instanceof String)
                    smart.learned.edit().putString("query"+id((String)content.getTag()),id(item.url)).apply();
                if (item.url.contains("/collections/")) catalog(item.title, item.url);
                else details(item);
            });
            card.setContentDescription(item.title + " " + item.subtitle);
            posters.addView(card,new ViewGroup.LayoutParams(-1,-2));
            card.addView(poster(item.image), new LinearLayout.LayoutParams(-1,1));
            card.getChildAt(0).setBackground(shape(0xff142030,0,0));
            card.getChildAt(0).setClipToOutline(true);
            TextView name = label(item.title, 14, Color.WHITE, true);
            name.setLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(4), dp(4), dp(4), 0);
            card.addView(name);
            if (!item.subtitle.isEmpty()) {
                boolean done=smart.on(RESUME,item.url) && smart.learned.getBoolean("done"+id(item.url),false);
                TextView meta = label(item.subtitle+(done?"  ✓":"") , 12, MUTED, false);
                meta.setPadding(dp(4), 0, dp(4), 0);
                card.addView(meta);
            }
        }
    }

    private ImageView poster(String url) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(0xff142030);
        image.setImageResource(R.drawable.icon);
        if (!ZenoSite.https(url)) return image;
        class PosterLoad implements View.OnAttachStateChangeListener, android.view.ViewTreeObserver.OnScrollChangedListener {
            boolean requested;
            final int[] location=new int[2];
            public void onViewDetachedFromWindow(View v) {
                image.getViewTreeObserver().removeOnScrollChangedListener(this);
                image.setImageResource(R.drawable.icon);
                requested=false;
            }
            public void onViewAttachedToWindow(View v) {
                image.getViewTreeObserver().addOnScrollChangedListener(this);
                image.post(this::onScrollChanged);
            }
            public void onScrollChanged() {
                if(requested || !image.isAttachedToWindow() || isDestroyed())return;
                image.getLocationInWindow(location);
                int y=location[1], h=root.getHeight();
                if(y>h+h/2 || y+image.getHeight() < -h/2)return;
                image.getViewTreeObserver().removeOnScrollChangedListener(this);
                requested=true;
                Bitmap saved=cache.get(url);
                if(saved!=null){image.setImageBitmap(saved);return;}
                artwork.execute(() -> {
            if(!image.isAttachedToWindow())return;
            try {
                URLConnection connection = new URL(url).openConnection();
                connection.setConnectTimeout(7500);
                connection.setReadTimeout(7500);
                connection.setRequestProperty("User-Agent", ZenoSite.AGENT);
                try (InputStream stream = connection.getInputStream()) {
                    BitmapFactory.Options opts=new BitmapFactory.Options();
                    opts.inPreferredConfig=Bitmap.Config.RGB_565;
                    Bitmap bitmap = BitmapFactory.decodeStream(stream,null,opts);
                    if (bitmap == null) return;
                    cache.put(url, bitmap);
                    runOnUiThread(() -> { if (!isDestroyed() && image.isAttachedToWindow()) image.setImageBitmap(bitmap); });
                }
            } catch (Exception failure) {
                android.util.Log.d("ZenoPlay", "Poster unavailable");
            }
                });
            }
        }
        image.addOnAttachStateChangeListener(new PosterLoad());
        return image;
    }

    private void details(ZenoSite.Item item) {
        details(item,null);
    }

    private void details(ZenoSite.Item item, Sources.Clip selected) {
        LinearLayout shell = shell(item.title, false);
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> Sources.load(item), data -> {
            Document page = data.page;
            boolean phone = getResources().getConfiguration().smallestScreenWidthDp < 600;
            LinearLayout hero = phone ? column() : row();
            hero.setGravity(Gravity.TOP);
            String image = item.image.isEmpty() ? ZenoSite.attr(page, "meta[property=og:image]", "content") : item.image;
            LinearLayout posterColumn = column();
            hero.addView(posterColumn, new LinearLayout.LayoutParams(phone ? -1 : dp(200), -2));
            if (phone) posterColumn.setGravity(Gravity.CENTER_HORIZONTAL);
            posterColumn.addView(poster(image), new LinearLayout.LayoutParams(dp(178), dp(267)));
            LinearLayout info = column();
            info.setPadding(phone ? dp(6) : dp(20), dp(8), dp(6), 0);
            hero.addView(info, phone ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0, -2, 1));
            content.addView(hero);
            String description = ZenoSite.attr(page, "main[data-description]", "data-description");
            if (!item.subtitle.isEmpty()) info.addView(label(item.subtitle, 16, ACCENT, true));
            TextView summary = label(description, 16, MUTED, false);
            summary.setLineSpacing(dp(2),1);
            summary.setPadding(0,dp(10),0,dp(12));
            if (!phone && !description.isEmpty()) info.addView(summary);
            boolean movie = Catalog.movie(item.url);
            boolean episode = Catalog.episode(item.url);
            Sources.Clip clip = selected == null ? data.clips.get("") : selected;
            if (movie && clip != null) clip.movieId = data.id;
            boolean playable = clip != null && (clip.zeno != null || !clip.extra.isEmpty());
            if (movie) {
                LinearLayout actions = column();
                actions.setBaselineAligned(false);
                info.addView(actions, new LinearLayout.LayoutParams(-1, -2));
                if (playable) {
                    TextView choose = button("▶  Избери плеър", () -> playerList(item,false,clip));
                    choose.setTextColor(BACKGROUND);
                    choose.setBackground(shape(ACCENT,0,0));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
                    lp.setMargins(0,dp(8),0,dp(4));
                    actions.addView(choose,lp);
                }

                String movieId = data.id.isEmpty() ? data.trailer : data.id;
                addButton(actions, "▶  Трейлър", () -> openTrailer(movieId));
                if (playable) addButton(info, "▶  Пусни с първия плеър", () -> playerList(item,true,clip));
            } else if (playable) {
                addButton(info, "▶  Избери плеър", () -> playerList(item,false,clip));
                addButton(info, "▶  Пусни с първия плеър", () -> playerList(item,true,clip));
            } else if (!episode) {
                addSeasons(info, item, data);
            }
            if (phone && !description.isEmpty()) info.addView(summary);
            addGenres(phone ? info : posterColumn, page);
            if(genreNames.size()>100)genreNames.clear();
            genreNames.put(item.url,page.select("main a[href*=/genre/]").eachText().toString().replace("[","").replace("]","").replace(", "," · "));
            if((smart.on(SEARCH) || smart.on(RECOMMEND)) && smart.known.containsKey(item.url))
                smart.descriptions.put(item.url,(description+" "+genreNames.get(item.url)).toLowerCase(java.util.Locale.ROOT));
        });
    }

    private void addGenres(LinearLayout posterColumn, Document page) {
        java.util.List<Element> genres = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Element genre : page.select("main a[href*=/genre/]")) {
            String url = genre.absUrl("href");
            if (ZenoSite.siteUrl(url) && seen.add(url)) genres.add(genre);
        }
        if (genres.isEmpty()) return;
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setFocusable(false);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout rows = column();
        rows.setPadding(0, dp(3), dp(2), dp(4));
        int perRow = (genres.size() + 1) / 2;
        for (int start = 0; start < genres.size(); start += perRow) {
            LinearLayout line = row();
            line.setBaselineAligned(false);
            line.setGravity(Gravity.TOP | Gravity.START);
            rows.addView(line);
            for (Element genre : genres.subList(start, Math.min(start + perRow, genres.size()))) {
                String name = genre.text();
                TextView chip = button(name, () -> catalog(name, genre.absUrl("href")));
                chip.setTextSize(13);
                chip.setMinHeight(dp(34));
                chip.setPadding(dp(9), dp(5), dp(9), dp(5));
                chip.setSingleLine(true);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.setMargins(0, dp(3), dp(5), dp(3));
                line.addView(chip, params);
            }
        }
        scroll.addView(rows);
        posterColumn.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addSeasons(LinearLayout info, ZenoSite.Item series, Sources data) {
        java.util.Map<Integer, java.util.List<ZenoSite.Item>> seasons = new java.util.TreeMap<>();
        for (java.util.Map.Entry<String,Sources.Clip> e : data.clips.entrySet()) {
            if (!e.getKey().matches("[0-9]{1,5}:[0-9]{1,5}")) continue;
            String[] parts = e.getKey().split(":");
            int season = Integer.parseInt(parts[0]);
            String number = parts[1];
            if(!seasons.containsKey(season))seasons.put(season,new java.util.ArrayList<>());
            seasons.get(season).add(
                    new ZenoSite.Item(series.title + " · Епизод " + number, e.getValue().url, series.image, number));
        }
        if (seasons.isEmpty()) {
            info.addView(label("Няма налични епизоди.", 17, MUTED, false));
            return;
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setFocusable(false);
        LinearLayout columns = row();
        columns.setGravity(Gravity.TOP);
        columns.setBaselineAligned(false);
        for (java.util.Map.Entry<Integer, java.util.List<ZenoSite.Item>> season : seasons.entrySet()) {
            LinearLayout episodes = column();
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(132), -2);
            params.setMarginEnd(dp(12));
            columns.addView(episodes, params);
            String seasonTitle = "Сезон " + season.getKey();
            episodes.addView(label(seasonTitle, 20, ACCENT, true));
            Collections.sort(season.getValue(),(a,b)->Integer.compare(Integer.parseInt(a.subtitle),Integer.parseInt(b.subtitle)));
            for (ZenoSite.Item entry : season.getValue()) {
                addButton(episodes, "Епизод " + entry.subtitle + " ›", () ->
                        details(new ZenoSite.Item(entry.title, entry.url, entry.image, seasonTitle), data.clips.get(season.getKey()+":"+entry.subtitle)));
            }
        }
        scroll.addView(columns);
        info.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openTrailer(String movieId) {
        Screen screen = current;
        Toast.makeText(this, "Търсене на трейлър…", Toast.LENGTH_SHORT).show();
        network.execute(() -> {
            String id = "";
            try {
                String url = movieId.matches("https://www.youtube.com/embed/[a-zA-Z0-9_-]{11}")
                        ? movieId.replace("/embed/","/watch?v=") : ZenoSite.trailer(movieId);
                if (!url.isEmpty()) id = Uri.parse(url).getQueryParameter("v");
            } catch (java.io.IOException failure) {
                android.util.Log.w("ZenoPlay", "Trailer lookup failed", failure);
            }
            String videoId = id;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || current != screen) return;
                if (videoId != null && videoId.matches("[A-Za-z0-9_-]{11}")) {
                    showPlayer("YouTube Trailer", null, 0, 0, videoId);
                } else {
                    new AlertDialog.Builder(this).setTitle("Trailer")
                            .setMessage("Няма намерен трейлър за този филм.")
                            .setPositiveButton("Назад", null).show();
                }
            });
        });
    }

    private Sources.Choice selected;
    private Evidence.Session session;
    private boolean started,learnedThisPlay,failedDocument;
    private long watchedSession;
    private int bufferCount;
    private long bufferTime;
    private String trackId="";
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}

    private void playerList(ZenoSite.Item movie, boolean autoPlay, Sources.Clip clip) {
        LinearLayout shell = shell("Плеъри · " + movie.title, false);
        LinearLayout content = content(shell);
        Screen screen = show(shell);
        Runnable fetch=()->load(content,clip::resolve,players->{
            screen.refresh=()->playerGrid(screen,content,movie,clip,players,false);
            playerGrid(screen,content,movie,clip,players,autoPlay && !clip.refreshed);
            clip.refreshed=false;
        });
        screen.reload=fetch;
        fetch.run();
    }

    private void playerGrid(Screen screen,LinearLayout content,ZenoSite.Item movie,Sources.Clip clip,
                            List<Sources.Choice> players,boolean autoPlay) {
        content.removeAllViews();
        java.util.ArrayList<Sources.Choice> visible=new java.util.ArrayList<>();
        for(Sources.Choice p:players)if(smart.availability(entry(movie.url,p))!=2)visible.add(p);
        if(smart.on(ORDER,movie.url)) Collections.sort(visible,(a,b)->Integer.compare(smart.boost(movie.url,b),smart.boost(movie.url,a)));
        int columns=categoryColumns();
        if(visible.size()<players.size())content.addView(label("Скрит е недостъпен плеър за това заглавие. Изберете друг или обновете списъка.",16,MUTED,false));
        if(visible.isEmpty())content.addView(label("Няма налични плеъри за това заглавие.",19,MUTED,false));
        LinearLayout line=null;
        for(int i=0;i<visible.size();i++){
            Sources.Choice p=visible.get(i);
            if(i%columns==0){line=categoryRow(content);line.setWeightSum(columns);}
            String tag=p.rank==0?" · CAM":p.subtitle.equals("bg")?" · БГ":"";
            String detail=smart.indicator(movie.url,p);
            String title=String.format(java.util.Locale.ROOT,"%02d · %s",i+1,p.title)+tag+
                    (p.quality.isEmpty() || p.rank==0?"":" · "+p.quality);
            LinearLayout cell=column();
            focusable(cell,()->offerResume(movie,p,clip.movieId));
            cell.setPadding(dp(10),dp(10),dp(10),dp(10));
            cell.setMinimumHeight(dp(82));
            cell.addView(label(title,16,Color.WHITE,true));
            if(!detail.isEmpty())cell.addView(label(detail,13,smart.stars(movie.url,p)>0 && smart.stars(movie.url,p)<3?0xffffba85:ACCENT,false));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
            lp.setMargins(dp(4),dp(4),dp(4),dp(4));
            line.addView(cell,lp);
            if(!autoPlay && current==screen && selected!=null && watchedTitle!=null && movie.url.equals(watchedTitle.url)
                    && entry(movie.url,p).equals(entry(movie.url,selected)))screen.lastFocus=cell;
        }
        addButton(content,"↻  Обнови наличността",()->{
            for(Sources.Choice p:players)smart.health.edit().remove(entry(movie.url,p)).apply();
            screen.lastFocus=null;
            clip.refreshed=true;
            screen.reload.run();
        });
        if(autoPlay && !visible.isEmpty() && current==screen){
            content.requestFocus();offerResume(movie,visible.get(0),clip.movieId);
        } else if(current==screen){
            if(screen.lastFocus!=null && screen.lastFocus.isAttachedToWindow())screen.lastFocus.requestFocus();
            else content.requestFocus();
        }
    }

    private void rating(String k,String name) {
        int[] stars={smart.ratings.getInt(k,0)};
        String[] reasons={"Без причина","Лошо видео","Буфериране","Проблем със звука","Неправилен език","Вградени субтитри","Не тръгва","Грешно съдържание"};
        int[] reason={smart.ratings.getInt("why"+k,0)};
        LinearLayout panel=column(),strip=row();
        panel.setPadding(dp(18),dp(8),dp(18),dp(8));
        panel.addView(strip);
        TextView value=label("",18,ACCENT,true);
        panel.addView(value);
        Runnable paint=()->value.setText("★★★★★".substring(0,stars[0])+"☆☆☆☆☆".substring(stars[0]));
        paint.run();
        for(int i=1;i<=5;i++){int n=i;addButton(strip,n+" ★",()->{stars[0]=n;paint.run();});}
        TextView why=button("Причина · "+reasons[reason[0]],()->{});
        why.setOnClickListener(v->new AlertDialog.Builder(this).setItems(reasons,(dialog,n)->{
            reason[0]=n;why.setText("Причина · "+reasons[n]);
        }).show());
        panel.addView(why);
        new AlertDialog.Builder(this).setTitle("Какво беше качеството на възпроизвеждането? · "+name).setView(panel)
                .setPositiveButton("Запази",(d,n)->{
                    if(stars[0]>0){smart.ratings.edit().putInt(k,stars[0]).putInt("why"+k,reason[0]).putString("name"+k,name).apply();
                        if(current!=null && current.refresh!=null)current.refresh.run();}
                    else toast("Няма записана оценка.");
                }).setNegativeButton("Пропусни",null)
                .setNeutralButton("Не питай отново",(d,n)->smart.options.edit().putBoolean(RATE.name(),false).apply()).show();
    }

    private void exitPlayback(boolean deliberate) {
        boolean movie=webPlayer!=null && !trailerPlayer && selected!=null;
        boolean ask=movie && deliberate && started && watchedSession>=30000 && smart.on(RATE,playbackKey)
                && System.currentTimeMillis()-smart.options.getLong("asked",0)>300000;
        if(movie)smart.finish(playbackKey,selected,session);
        session=null;
        closePlayer();
        current.cancel();
        current=back.pop();
        attach(current);
        if(movie && current.refresh!=null)current.refresh.run();
        if(ask){
            smart.options.edit().putLong("asked",System.currentTimeMillis()).apply();
            rating(entry(playbackKey,selected),selected.title);
        }
    }

    private void documentError(WebView source,WebResourceRequest request,int code){
        if(source!=webPlayer || trailerPlayer || selected==null || failedDocument)return;
        String accept=null,dest=null;
        for(java.util.Map.Entry<String,String> header:request.getRequestHeaders().entrySet()){
            if("Accept".equalsIgnoreCase(header.getKey()))accept=header.getValue();
            if("Sec-Fetch-Dest".equalsIgnoreCase(header.getKey()))dest=header.getValue();
        }
        boolean doc="iframe".equals(dest) || (dest==null && accept!=null && accept.contains("text/html"));
        int type=Evidence.error(playbackUrl,request.getUrl().toString(),code,doc,started);
        if(type==0 || type==1 && smart.availability(entry(playbackKey,selected))==1)return;
        smart.failed(entry(playbackKey,selected),type);
        smart.event(type==2?"Липсващ плеър · "+code:"Временен проблем с плеър",-1);
        if(type==2){
            failedDocument=true;
            if(session!=null)session.missing++;
            root.post(()->{if(webPlayer==source && !back.isEmpty())exitPlayback(false);});
        } else {
            if(session!=null)session.temporary++;
            toast("Временен проблем. Опитайте отново или изберете друг плеър.");
        }
    }

    private void offerResume(ZenoSite.Item title, Sources.Choice player, String movieId) {
        selectedMovieId = movieId;
        if (!supportsProgress()) {
            play(title, player, 0, 0);
            return;
        }
        android.content.SharedPreferences history = getSharedPreferences("playback", MODE_PRIVATE);
        long position = history.getLong(title.url, 0);
        long duration = history.getLong(title.url + "#duration", 0);
        if (position < 15 || duration - position <= 20) {
            play(title, player, 0, 0);
            return;
        }
        String time = String.format(java.util.Locale.ROOT, "%d:%02d:%02d", position / 3600,
                position / 60 % 60, position % 60);
        new AlertDialog.Builder(this).setTitle(title.title)
                .setItems(new String[]{"Продължи от " + time, "Отначало"}, (dialog, option) -> {
                    if (option == 1) history.edit().remove(title.url).remove(title.url + "#duration").apply();
                    play(title, player, option == 0 ? position : -1, duration);
                })
                .setNegativeButton("Назад", null).show();
    }

    private boolean supportsProgress() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                    && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER);
        } catch (RuntimeException | LinkageError unsupported) {
            return false;
        }
    }

    private void registerProgress(WebView view, String key, String page) {
        String expectedOrigin = !page.isEmpty() ? "https://" + Uri.parse(page).getHost()
                : playbackUrl.startsWith(Catalog.ZIP) ? "https://filmizip.com" : "https://zenoplay.to";
        WebViewCompat.addWebMessageListener(view, "zenoProgress", Collections.singleton(expectedOrigin),
                (source, message, origin, mainFrame, reply) -> {
                    if (!mainFrame || source != webPlayer
                            || !expectedOrigin.equals(origin.toString())) return;
                    try {
                        String payload = message.getData();
                        if (payload == null || payload.length() > 512) return;
                        JSONObject progress = new JSONObject(payload);
                        long position = progress.optLong("position", -1);
                        long duration = progress.optLong("duration", 0);
                        if (position < 0 || duration < 60 || duration > 172800 || position > duration) return;
                        playbackPosition = position;
                        playbackDuration = duration;
                        playbackRate = Math.max(0.1, Math.min(16, progress.optDouble("rate", 1)));
                        if (progress.optBoolean("stalled")) {
                            if(session!=null)session.stalls++;
                            smart.event("Блокиране на видео",-1);
                            if(automaticRecoveryUsed && smart.on(RECOVER,key) && hasWindowFocus()){
                                new AlertDialog.Builder(this).setTitle("Повторно блокиране")
                                        .setMessage("Да се върнем към другите плеъри?")
                                        .setPositiveButton("Избери друг",(d,n)->{if(source==webPlayer)exitPlayback(false);})
                                        .setNegativeButton("Остани",null).show();
                            }
                            if (!automaticRecoveryUsed && hasWindowFocus() && !isFinishing() && position > 0) {
                                automaticRecoveryUsed = true;
                                root.post(() -> {
                                    if (source == webPlayer && hasWindowFocus() && !isFinishing()) restartPlayback();
                                });
                            }
                            return;
                        }
                        if (watchedTitle != null && watchedTitle.url.equals(key)) {
                            String frame = progress.optString("frame");
                            long watched = progress.optLong("watchedMs", 0);
                            if (!frame.isEmpty() && watched >= 0 && watched <= 172800000) {
                                long previous = watchedByFrame.containsKey(frame)?watchedByFrame.get(frame):0L;
                                long extra = Math.max(0, watched - previous);
                                if (extra > 0 || previous > 0) {
                                    watchedByFrame.put(frame, Math.max(watched, previous));
                                    if(extra>0) observe(progress,extra);
                                    watchHistory.record(watchedTitle, extra, position);
                                }
                            }
                        }
                        android.content.SharedPreferences history = getSharedPreferences("playback", MODE_PRIVATE);
                        if (progress.optBoolean("ended") && started) {
                            if(session!=null)session.ended=true;
                            if(smart.on(RESUME,key))smart.learned.edit().putBoolean("done"+id(key),true).apply();
                        }
                        if (progress.optBoolean("ended") || position >= duration - 20) {
                            history.edit().remove(key).remove(key + "#duration").apply();
                        } else if (position >= 15) {
                            history.edit().putLong(key, position).putLong(key + "#duration", duration).apply();
                        }
                    } catch (org.json.JSONException ignored) {
                        // Ignore malformed player messages.
                    }
                });
    }

    private void observe(JSONObject progress,long extra){
        watchedSession+=extra;
        if(!started){
            clearResumeMarker();
            started=true;
            smart.health.edit().remove(entry(playbackKey,selected)).apply();
            if(smart.on(RESUME,playbackKey))smart.learned.edit().remove("done"+id(playbackKey)).putString("last"+id(playbackKey),provider(selected)).apply();
        }
        if(!learnedThisPlay && watchedSession>=60000){
            learnedThisPlay=true;
            if(smart.on(TASTE,playbackKey)||smart.on(TIME,playbackKey))smart.learn(watchedTitle,genreNames.containsKey(playbackKey)?genreNames.get(playbackKey):"");
        }
        if(session!=null && smart.on(HEALTH,playbackKey)){
            session.playing(android.os.SystemClock.elapsedRealtime(),extra,progress.optInt("height"));
            int buffers=Math.min(10000,progress.optInt("buffers"));
            long waited=Math.min(172800000,progress.optLong("waiting"));
            session.buffers+=Math.max(0,buffers-bufferCount);
            session.waiting+=Math.max(0,waited-bufferTime);
            bufferCount=buffers;bufferTime=waited;
        }
    }

    private void play(ZenoSite.Item title, Sources.Choice player, long resumeAt, long resumeDuration) {
        selected=player;
        watchedSession=0;
        trackId="";
        learnedThisPlay=false;
        session=smart.on(HEALTH,title.url)?new Evidence.Session(android.os.SystemClock.elapsedRealtime()):null;
        watchedTitle = title;
        externalPlayer = !player.primary;
        movieSubtitle = "";
        automaticRecoveryUsed = false;
        showPlayer(player.title, title.url, resumeAt, resumeDuration, player.url);
    }

    private void showPlayer(String provider, String progressKey, long resumeAt, long resumeDuration, String sourceUrl) {
        trailerPlayer = progressKey == null;
        failedDocument=false;
        started=false; bufferCount=0;bufferTime=0;
        watchedByFrame.clear();
        playbackProvider = provider;
        playbackKey = progressKey;
        playbackUrl = sourceUrl;
        playbackPosition = Math.max(0, resumeAt);
        playbackDuration = resumeDuration;
        playbackRate = 1;
        webPlayer = new WebView(this);
        WebView view = webPlayer;
        view.setBackgroundColor(Color.BLACK);
        view.setFocusable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setDomStorageEnabled(true);
        view.getSettings().setMediaPlaybackRequiresUserGesture(false);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        view.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true);
        mediaChannel = UUID.randomUUID().toString();
        String script;
        try (Scanner scanner = new Scanner(getResources().openRawResource(R.raw.player_remote), "UTF-8")) {
            script = scanner.useDelimiter("\\A").next().replace("__CHANNEL__", mediaChannel)
                    .replace("__RESUME_AT__", Long.toString(resumeAt))
                    .replace("__RESUME_DURATION__", Long.toString(resumeDuration));
        }
        final String moviePage = trailerPlayer || selected == null ? "" : selected.moviePage;
        bysePlayer = !trailerPlayer && sourceUrl.startsWith("https://bysekoze.com/e/");
        if (!moviePage.isEmpty()) {
            String embed = Uri.parse(sourceUrl).buildUpon().clearQuery().fragment(null).build().toString();
            script = "if(window===window.top || location.origin+location.pathname===" + JSONObject.quote(embed) + "){" + script + "}";
        }
        resumePrompt = null;
        promptKey = KeyEvent.KEYCODE_UNKNOWN;
        if (bysePlayer && supportsProgress()) {
            String origin = "https://bysekoze.com";
            try {
                WebViewCompat.addWebMessageListener(view, "zenoResumePrompt", Collections.singleton(origin),
                        (source, message, sender, main, reply) -> {
                            if (source != webPlayer || main || !origin.equals(sender.toString())) return;
                            if ("open".equals(message.getData())) {
                                if (resumeMarker != null) {
                                    reply.postMessage(resumeMarker.getX() < root.getWidth()/2f ? "left" : "right");
                                    clearResumeMarker();
                                }
                                resumePrompt = reply;
                                hidePlayerControls();
                            } else if ("closed".equals(message.getData()) && resumePrompt == reply) {
                                resumePrompt = null;
                            }
                        });
            } catch (RuntimeException | LinkageError unsupported) {
                android.util.Log.w("ZenoPlay", "Resume navigation unavailable", unsupported);
            }
        }
        scriptReady = !trailerPlayer && registerPlayerScript(view, script);
        if (scriptReady && supportsProgress()) {
            try {
                registerProgress(view, progressKey, moviePage);
            } catch (RuntimeException | LinkageError unsupported) {
                android.util.Log.w("ZenoPlay", "Playback progress bridge unavailable", unsupported);
            }
        }
        final boolean zip = sourceUrl.startsWith(Catalog.ZIP);
        final boolean extraPlayer = !trailerPlayer && externalPlayer;
        view.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView source, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (extraPlayer && (Sources.adHost(uri.getHost()) ||
                        (zip && "filmizip.com".equals(uri.getHost()) && uri.getPath() != null
                                && uri.getPath().startsWith("/uploads/"))))
                    return new android.webkit.WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
                return null;
            }

            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,android.webkit.WebResourceResponse response){
                documentError(v,r,response.getStatusCode());
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,android.webkit.WebResourceError error){
                documentError(v,r,error.getErrorCode());
            }
            @Override public void onPageFinished(WebView source, String url) {
                if (source == webPlayer && !trailerPlayer && scriptReady && !movieSubtitle.isEmpty()) {
                    applyMovieSubtitle(source);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView source, WebResourceRequest request) {
                return request.isForMainFrame() || !ZenoSite.https(request.getUrl().toString());
            }
        });
        view.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View video, CustomViewCallback callback) {
                if (fullscreen != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                fullscreen = video;
                fullscreenCallback = callback;
                root.addView(video, new FrameLayout.LayoutParams(-1, -1));
                if(mask!=null)mask.bringToFront();
                if (subtitleOverlay != null) subtitleOverlay.bringToFront();
                if (playerTime != null) playerTime.bringToFront();
                if (playerControls != null) { controlStrip.bringToFront(); controlToggle.bringToFront(); }
                if (playerControls != null && playerControls.isShown()) playControl.requestFocus();
                else video.requestFocus();
                immersive();
            }
            @Override public void onHideCustomView() { hideFullscreen(); }
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        show(view);
        view.requestFocus();
        String html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>html,body{height:100%;margin:0;background:#000}iframe{display:block;width:100%;height:100%;border:0}</style>"
                + "<iframe tabindex='0' title='Video player' src=\"" + TextUtils.htmlEncode(sourceUrl)
                + "\" referrerpolicy='origin' allow='autoplay; encrypted-media; fullscreen; picture-in-picture' allowfullscreen></iframe>";
        createPlayerControls(provider);
        layers();
        startMediaSession();
        String origin = ZenoSite.ROOT;
        if (zip) {
            origin = Catalog.ZIP;
            try (Scanner scanner = new Scanner(getResources().openRawResource(R.raw.zip_player), "UTF-8")) {
                html = scanner.useDelimiter("\\A").next().replace("__URL__",TextUtils.htmlEncode(sourceUrl));
            }
        }
        if (trailerPlayer) {
            origin = "https://" + getPackageName();
            try (Scanner scanner = new Scanner(getResources().openRawResource(R.raw.youtube_trailer), "UTF-8")) {
                html = scanner.useDelimiter("\\A").next().replace("__VIDEO_ID__", sourceUrl)
                        .replace("__ORIGIN__", Uri.encode(origin));
            }
        }
        if (moviePage.isEmpty()) {
            view.loadDataWithBaseURL(origin, html, "text/html", "UTF-8", null);
        } else {
            toast("Зареждане на плеъра…");
            view.setAlpha(0f);
            view.loadUrl(moviePage);
            try (Scanner scanner = new Scanner(getResources().openRawResource(R.raw.movie_page), "UTF-8")) {
                String focus = scanner.useDelimiter("\\A").next()
                        .replace("__NUMBER__", Integer.toString(selected.playerNumber))
                        .replace("__EMBED__", JSONObject.quote(sourceUrl))
                        .replace("__PAGE__", JSONObject.quote(moviePage));
                focusMovie(view, focus, 60);
            }
        }
        if (!trailerPlayer) checkPlayerWebView();
    }

    private boolean webViewChecked;

    private void focusMovie(WebView view, String script, int remaining) {
        if (webPlayer != view) return;
        view.evaluateJavascript(script, result -> {
            if (webPlayer != view) return;
            if ("true".equals(result)) {
                view.setAlpha(1f);
                toast("За потвърждение докосни ▶.");
            } else if (remaining > 0) {
                view.postDelayed(() -> focusMovie(view, script, remaining-1), 250);
            } else {
                toast("Плеърът не се зареди. Избери друг плеър.");
                exitPlayback(false);
            }
        });
    }

    private void checkPlayerWebView() {
        if (webViewChecked || !getPreferences(MODE_PRIVATE).getBoolean("webViewCheck", true)) return;
        webViewChecked = true;
        if (scriptReady && supportsProgress()) return;
        android.content.pm.PackageInfo provider = WebViewCompat.getCurrentWebViewPackage(this);
        String version = provider == null ? "" : " (" + provider.versionName + ")";
        android.widget.CheckBox hide = new android.widget.CheckBox(this);
        hide.setText("Не показвай отново");
        hide.setOnCheckedChangeListener((button, checked) ->
                getPreferences(MODE_PRIVATE).edit().putBoolean("webViewCheck", !checked).apply());
        AlertDialog.Builder warning = new AlertDialog.Builder(this).setTitle("Ограничена поддръжка на WebView")
                .setMessage("Текущият WebView" + version + " не поддържа всички функции на плеъра. "
                        + "Провери за обновяване на WebView или на устройството.")
                .setView(hide)
                .setNegativeButton("Продължи", null);
        if (provider != null && ("com.google.android.webview".equals(provider.packageName)
                || "com.android.chrome".equals(provider.packageName))) {
            warning.setPositiveButton("Обнови WebView", (dialog, button) -> openWebViewUpdate(provider.packageName));
        } else {
            warning.setPositiveButton("Настройки на устройството", (dialog, button) -> openDeviceSettings());
        }
        warning.show();
    }

    private void openWebViewUpdate(String packageName) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + packageName))
                    .setPackage("com.android.vending"));
        } catch (android.content.ActivityNotFoundException unavailable) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=" + packageName)));
            } catch (android.content.ActivityNotFoundException noBrowser) {
                openDeviceSettings();
            }
        }
    }

    private void openDeviceSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Провери за системно обновяване в настройките на устройството.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private boolean registerPlayerScript(WebView view, String script) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false;
            WebViewCompat.addDocumentStartJavaScript(view, script, Collections.singleton("*"));
            return true;
        } catch (RuntimeException | LinkageError unsupported) {
            android.util.Log.w("ZenoPlay", "WebView document-start controls unavailable", unsupported);
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private void startMediaSession() {
        mediaSession = new MediaSession(this, "ZenoPlay playback");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                return key != null && mediaKey(key);
            }
            @Override public void onPlay() { media("play"); }
            @Override public void onPause() { media("pause"); }
            @Override public void onStop() { media("stop"); }
            @Override public void onRewind() { media("rewind"); }
            @Override public void onFastForward() { media("forward"); }
        });
        mediaSession.setPlaybackState(new PlaybackState.Builder().setState(
                PlaybackState.STATE_BUFFERING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0)
                .setActions(PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_STOP)
                .build());
        mediaSession.setActive(true);
    }

    private void restartPlayback() {
        if (webPlayer == null || trailerPlayer || back.isEmpty()) return;
        if(session!=null){session.retries++;session.pending=true;}
        long position = playbackPosition;
        long duration = playbackDuration;
        closePlayer();
        current = back.pop();
        attach(current);
        showPlayer(playbackProvider, playbackKey,
                position < duration - 10 ? position : 0, duration, playbackUrl);
        Toast.makeText(this, "Плеърът се презарежда…", Toast.LENGTH_SHORT).show();
    }

    private void createPlayerControls(String provider) {
        playerControls = row();
        playerControls.setGravity(Gravity.CENTER);
        playerControls.setBackgroundColor(0xe6101722);
        playerControls.setPadding(dp(12), dp(6), dp(12), dp(6));
        addButton(playerControls, "−10 с", () -> media("rewind"));
        addButton(playerControls, "▶ / ⏸", () -> media("toggle"));
        playControl = playerControls.getChildAt(1);
        playControl.setContentDescription("Пускане или пауза");
        addButton(playerControls, "+10 с", () -> media("forward"));
        addButton(playerControls, "■ Стоп", () -> media("stop"));
        if (!trailerPlayer) {
            addButton(playerControls, "↻", this::restartPlayback);
            playerControls.getChildAt(playerControls.getChildCount() - 1).setContentDescription("Презареди плеъра");
        }

        if (!trailerPlayer && playbackKey != null && Uri.parse(playbackKey).getPath() != null
                && Catalog.movie(playbackKey)) {
            addButton(playerControls, "Субтитри", this::chooseMovieSubtitle);
        }
        View spacer = new View(this);
        playerControls.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        menuButton(playerControls, "⚙", "Настройки", this::showPlayerSettings);
        playerControls.setContentDescription(provider);
        for (int i = 0; i < playerControls.getChildCount(); i++) {
            View control = playerControls.getChildAt(i);
            if (control == spacer) continue;
            control.setNextFocusUpId(control.getId());
            control.setNextFocusDownId(control.getId());
            int left = i - 1;
            int right = i + 1;
            if (left >= 0 && playerControls.getChildAt(left) == spacer) left--;
            if (right < playerControls.getChildCount() && playerControls.getChildAt(right) == spacer) right++;
            control.setNextFocusLeftId(playerControls.getChildAt(Math.max(0, left)).getId());
            control.setNextFocusRightId(playerControls.getChildAt(Math.min(playerControls.getChildCount() - 1, right)).getId());
        }
        controlStrip = new HorizontalScrollView(this);
        controlStrip.setFillViewport(true);
        controlStrip.setOnTouchListener((v,event) -> {
            root.removeCallbacks(hideControls);
            root.postDelayed(hideControls,6500);
            return false;
        });
        controlStrip.addView(playerControls);
        root.addView(controlStrip, new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        controlToggle = button("☰", () -> {
            if(playerControls.isShown()) hidePlayerControls(); else showPlayerControls();
        });
        controlToggle.setContentDescription("Управление на видеото");
        controlToggle.setBackground(shape(0xcc101722,ACCENT,1));
        FrameLayout.LayoutParams toggleParams=new FrameLayout.LayoutParams(dp(50),dp(48),Gravity.START|Gravity.TOP);
        toggleParams.setMargins(dp(10),dp(10),0,0);
        root.addView(controlToggle,toggleParams);
        playerControls.setVisibility(View.GONE);
        controlStrip.setVisibility(View.GONE);
        controlToggle.setVisibility(View.VISIBLE);
        playerTime = label("", 17, Color.WHITE, true);
        playerTime.setBackground(shape(0xe6101722, 0, 0));
        playerTime.setPadding(dp(13), dp(7), dp(13), dp(7));
        FrameLayout.LayoutParams timeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        timeParams.setMarginEnd(dp(22));
        root.addView(playerTime, timeParams);
        refreshPlayerTime();
    }

    private final Narrator narrator=new Narrator();
    private View mask;
    private void playMenu(){
        if(webPlayer==null || trailerPlayer)return;
        Feature[] list={HEALTH,RATE,ORDER,RESUME,RECOVER,QUALITY,AUDIO,TASTE,TIME,MATCH,STYLE,SKIP,MASK,OFFSET,VOICE};
        String[] names=new String[list.length];
        for(int i=0;i<list.length;i++)names[i]=(smart.on(list[i],playbackKey)?"✓ ":"○ ")+list[i].title;
        new AlertDialog.Builder(this).setTitle("Интелигентни функции · за това заглавие")
                .setItems(names,(d,n)->playOption(list[n])).setNegativeButton("Назад",(d,n)->showPlayerSettings()).show();
    }
    private void playOption(Feature f){
        WebView view=webPlayer;
        String key=playbackKey;
        if(view==null || key==null)return;
        boolean active=smart.on(f,key);
        AlertDialog.Builder box=new AlertDialog.Builder(this).setTitle(f.title)
            .setMessage(f.description()+"\n"+(!smart.on(f)?"Изключено глобално. Разрешете функцията за приложението и я включете само тук.":active?"Включено за това заглавие":"Изключено за това заглавие"))
            .setNegativeButton("Назад",(d,n)->playMenu())
            .setPositiveButton(active?"Изключи":"Включи",(d,n)->{
                if(webPlayer!=view)return;
                smart.toggle(f,key);
                if(f==HEALTH)session=active?null:new Evidence.Session(android.os.SystemClock.elapsedRealtime());
                if(f==MASK || f==STYLE || f==VOICE || f==OFFSET)layers();
                if(f==OFFSET && !movieSubtitle.isEmpty())applyMovieSubtitle(view);
                if(!active && (f==VOICE || f==OFFSET || f==MATCH || f==STYLE) && movieSubtitle.isEmpty())
                    toast("Необходими са външни български субтитри за филм.");
                playOption(f);
            });
        if(active && (adjustable(f)|| f==OFFSET || f==AUDIO || f==SKIP))
            box.setNeutralButton("Разширени",(d,n)->{if(webPlayer==view)adjust(f,key);});
        box.show();
    }
    private boolean adjustable(Feature f){return f==MASK || f==VOICE || f==STYLE;}
    private String trackKey(){return id(entry(playbackKey,selected)+"|"+playbackDuration);}
    private String offsetKey(){return "offset"+trackKey()+trackId;}
    private void adjust(Feature f,String key){
        if(f==AUDIO){languages();return;}
        if(f==SKIP){markers();return;}
        if(f==OFFSET){
            if(movieSubtitle.isEmpty() || playbackDuration<60){toast("Изчакайте видео с известна дължина и заредете субтитри.");return;}
            String name=offsetKey();
            int ms=smart.learned.getInt(name,0);
            new AlertDialog.Builder(this).setTitle("Отместване · "+ms+" ms")
                .setItems(new String[]{"− 2 сек.","− 0,5 сек.","Нулирай","+ 0,5 сек.","+ 2 сек."},(d,n)->{
                    if(webPlayer==null || !name.equals(offsetKey()))return;
                    smart.learned.edit().putInt(name,n==2?0:Math.max(-120000,Math.min(120000,ms+(n-2)*(Math.abs(n-2)==2?1000:500)))).apply();
                    applyMovieSubtitle(webPlayer);adjust(f,key);
                }).setNegativeButton("Готово",null).show();
            return;
        }
        String[] labels=f==MASK?new String[]{"Ширина (%)","Височина (%)","Отдолу (%)","Плътност (%)","Цвят · 0 черно, 1 сиво, 2 синьо"}:
            f==STYLE?new String[]{"Размер","Отдолу (dp)","Плътност (%)","Цвят · 0 бяло, 1 жълто, 2 светлосиньо"}:new String[]{"Скорост (%)"};
        int[][] values=f==MASK?new int[][]{{80,50,60,70,90,100},{14,6,10,18,22,26},{5,0,10,15,20,25,30,40,50,60,70},{100,30,50,70,90},{0,1,2}}:
            f==STYLE?new int[][]{{24,16,20,28,32,36},{86,20,45,65,110,140,170},{75,0,30,50,100},{0,1,2}}:new int[][]{{100,80,90,110,120,130,140,150}};
        for(int i=0;i<labels.length;i++)labels[i]+=" · "+smart.setting(f.name()+i,key,values[i][0]);
        new AlertDialog.Builder(this).setTitle(f.title).setItems(labels,(d,i)->{
            String pref=f.name()+i+(key==null?"":id(key));
            String[] options=new String[values[i].length+1];
            options[0]=key==null?"По подразбиране":"Следвай общата настройка";
            for(int j=1;j<options.length;j++)options[j]=String.valueOf(values[i][j-1]);
            new AlertDialog.Builder(this).setTitle(labels[i]).setItems(options,(dialog,n)->{
                if(n==0)smart.options.edit().remove(pref).apply();
                else smart.options.edit().putInt(pref,values[i][n-1]).apply();
                if(key!=null)layers();
                adjust(f,key);
            }).show();
        }).setNegativeButton("Готово",null).show();
    }
    private void layers(){
        if(webPlayer==null || trailerPlayer)return;
        if(mask!=null){root.removeView(mask);mask=null;}
        if(smart.on(MASK,playbackKey)){
            mask=new View(this);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.max(1,root.getWidth()*smart.setting("MASK0",playbackKey,80)/100),
                Math.max(1,root.getHeight()*smart.setting("MASK1",playbackKey,14)/100),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin=root.getHeight()*smart.setting("MASK2",playbackKey,5)/100;
            mask.setBackgroundColor((smart.setting("MASK3",playbackKey,100)*255/100<<24)|new int[]{0,0x444444,0x082348}[smart.setting("MASK4",playbackKey,0)]);
            root.addView(mask,lp);
        }
        if(subtitleOverlay!=null){
            boolean style=smart.on(STYLE,playbackKey);
            subtitleOverlay.setTextSize(style?smart.setting("STYLE0",playbackKey,24):24);
            subtitleOverlay.setTextColor(style?new int[]{Color.WHITE,Color.YELLOW,Color.CYAN}[smart.setting("STYLE3",playbackKey,0)]:Color.WHITE);
            subtitleOverlay.setBackgroundColor(style?smart.setting("STYLE2",playbackKey,75)*255/100<<24:0xc0000000);
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)subtitleOverlay.getLayoutParams();
            lp.bottomMargin=dp(style?smart.setting("STYLE1",playbackKey,86):86);
            subtitleOverlay.setLayoutParams(lp);
            subtitleOverlay.bringToFront();
        }
        if(playerTime!=null)playerTime.bringToFront();
        if(playerControls!=null){ controlStrip.bringToFront(); controlToggle.bringToFront(); }
        if(!movieSubtitle.isEmpty() && smart.on(VOICE,playbackKey))narrator.start(this,smart);
        else narrator.release();
    }
    private void languages(){
        WebView view=webPlayer;
        view.evaluateJavascript("window.zenoLanguages=null;window.postMessage({channel:'"+mediaChannel+"',command:'languages'},'*')",null);
        root.postDelayed(()->{
            if(view!=webPlayer)return;
            view.evaluateJavascript("JSON.stringify(window.zenoLanguages)",value->{
                if(view!=webPlayer)return;
                try{
                    JSONObject obj=new JSONObject((String)new org.json.JSONTokener(value).nextValue());
                    JSONArray list=obj.getJSONArray("list");
                    String frame=obj.getString("frame");
                    if(!frame.matches("[a-z0-9]+") || list.length()<1 || list.length()>20)throw new IllegalArgumentException();
                    String[] labels=new String[list.length()];
                    String last=smart.learned.getString("audio","");
                    for(int i=0;i<labels.length;i++){
                        String name=list.optString(i);
                        labels[i]=name.isEmpty()?"Писта "+(i+1):name+(name.equals(last)?" · предпочитан":"");
                    }
                    new AlertDialog.Builder(this).setTitle("Аудио език").setItems(labels,(d,n)->{
                        if(view!=webPlayer)return;
                        if(list.optString(n).matches("[a-zA-Z-]{2,12}"))smart.learned.edit().putString("audio",list.optString(n)).apply();
                        view.evaluateJavascript("window.postMessage({channel:'"+mediaChannel+"',command:'language',frame:'"+frame+"',index:"+n+"},'*')",null);
                    }).show();
                }catch(Exception e){toast("Плеърът не предоставя достъпни аудиописти.");}
            });
        },500);
    }
    private void markers(){
        if(watchedTitle==null || !watchedTitle.subtitle.startsWith("Сезон ") || playbackDuration<300){
            toast("Изисква се епизод с известно времетраене от поне 5 минути.");return;
        }
        final long pos=playbackPosition,len=playbackDuration;
        String prefix="mark"+id(watchedTitle.title.split(" · Епизод ")[0]+watchedTitle.subtitle+"|"+len/300);
        String episode=id(playbackKey);
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();
        for(boolean intro:new boolean[]{true,false}){
            String key=prefix+(intro?"I":"C");
            long point=intro?pos:len-pos;
            if(point>0 && point<Math.min(300,len/3)){
                labels.add((intro?"Край на интро":"Начало на надписите")+" · "+pos+" сек.");
                actions.add(()->smart.learned.edit().putLong(key+episode,point).apply());
            }
            List<Long> points=new java.util.ArrayList<>();
            for(java.util.Map.Entry<String,?> e:smart.learned.getAll().entrySet())
                if(e.getKey().startsWith(key) && !e.getKey().equals(key+episode))points.add((Long)e.getValue());
            java.util.Collections.sort(points);
            for(int i=2;i<points.size();i++)if(points.get(i)-points.get(i-2)<=5){
                long target=intro?points.get(i-1):len-1;
                if(pos<target && (intro || len-pos<=points.get(i-1)+5)){
                    labels.add(intro?"Пропусни интрото до "+target+" сек.":"Пропусни надписите");
                    actions.add(()->{if(webPlayer!=null)webPlayer.evaluateJavascript("window.postMessage({channel:'"+mediaChannel+"',command:'jump',target:"+target+",duration:"+len+"},'*')",null);});
                }
                break;
            }
        }
        if(labels.isEmpty()){toast("Отбележете точка в началото или края на епизода.");return;}
        new AlertDialog.Builder(this).setTitle("Отбелязване и пропускане").setItems(labels.toArray(new String[0]),(d,n)->actions.get(n).run()).show();
    }

    private void showPlayerSettings() {
        root.removeCallbacks(hideControls);
        android.content.SharedPreferences prefs = getSharedPreferences("player_settings", MODE_PRIVATE);
        String[] keys = {"clock", "finish"};
        AlertDialog.Builder settings = new AlertDialog.Builder(this).setTitle("Настройки на плеъра")
                .setMultiChoiceItems(new String[]{"Часовник", "Очакван край"},
                        new boolean[]{prefs.getBoolean(keys[0], false), prefs.getBoolean(keys[1], false)},
                        (dialog, index, enabled) -> {
                            prefs.edit().putBoolean(keys[index], enabled).apply();
                            refreshPlayerTime();
                        })
                .setNegativeButton("Затвори", null);
        if (!trailerPlayer) settings.setNeutralButton("Интелигентни функции",(d,n)->playMenu()).setPositiveButton("Качество", (dialog, which) -> chooseQuality());
        AlertDialog dialog = settings.create();
        dialog.setOnDismissListener(ignored -> { if (webPlayer != null) showPlayerControls(); });
        dialog.show();
    }

    private void refreshPlayerTime() {
        root.removeCallbacks(clockTick);
        if (playerTime == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("player_settings", MODE_PRIVATE);
        boolean clock = prefs.getBoolean("clock", false);
        boolean finish = prefs.getBoolean("finish", false) && !trailerPlayer;
        playerTime.setVisibility(clock || finish ? View.VISIBLE : View.GONE);
        if (!clock && !finish) return;
        long now = System.currentTimeMillis();
        java.text.DateFormat format = android.text.format.DateFormat.getTimeFormat(this);
        String time = clock ? format.format(new java.util.Date(now)) : "";
        if (finish) {
            String estimate = playbackDuration > 0
                    ? format.format(new java.util.Date(now + (long) (Math.max(0, playbackDuration - playbackPosition) * 1000 / playbackRate)))
                    : "—";
            time += (clock ? "   ·   " : "") + "Край ≈ " + estimate;
        }
        playerTime.setText(time);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) playerTime.getLayoutParams();
        int top = dp(playerControls.isShown() ? 67 : 17);
        if (params.topMargin != top) {
            params.topMargin = top;
            playerTime.setLayoutParams(params);
        }
        if (activityResumed) root.postDelayed(clockTick, 1000);
    }

    private void clearResumeMarker() {
        if (resumeMarker != null) root.removeView(resumeMarker);
        resumeMarker = null;
    }

    // Some TV WebViews display the iframe but never report the dialog.
    // Mark the two button centres in the provider's 360 CSS-pixel desktop layout.
    private void markByseChoice(boolean right) {
        clearResumeMarker();
        View marker = new View(this);
        android.graphics.drawable.GradientDrawable border = new android.graphics.drawable.GradientDrawable();
        border.setCornerRadius(dp(12));
        border.setStroke(dp(3), ACCENT);
        marker.setBackground(border);
        root.addView(marker, new FrameLayout.LayoutParams(dp(150), dp(40)));
        marker.setX(root.getWidth()/2f + (right ? dp(82) : -dp(82)) - dp(150)/2f);
        marker.setY(root.getHeight()/2f + dp(31) - dp(40)/2f);
        resumeMarker = marker;
        root.postDelayed(() -> { if (resumeMarker == marker) clearResumeMarker(); }, 10000);
    }

    private void showPlayerControls() {
        clearResumeMarker();
        if (playerControls == null) return;
        if (!playerControls.isShown()) {
            controlToggle.setVisibility(View.GONE);
            controlStrip.setVisibility(View.VISIBLE);
            playerControls.setVisibility(View.VISIBLE);
            playControl.requestFocus();
        }
        root.removeCallbacks(hideControls);
        root.postDelayed(hideControls, 6500);
        refreshPlayerTime();
    }

    private void hidePlayerControls() {
        if (playerControls == null) return;
        root.removeCallbacks(hideControls);
        playerControls.setVisibility(View.GONE);
        controlStrip.setVisibility(View.GONE);
        controlToggle.setVisibility(View.VISIBLE);
        refreshPlayerTime();
        if (fullscreen != null) fullscreen.requestFocus();
        else if (webPlayer != null) webPlayer.requestFocus();
    }

    private void chooseMovieSubtitle() {
        WebView view = webPlayer;
        if (view == null) return;
        if (!scriptReady) {
            Toast.makeText(this, "Външните субтитри изискват по-нов Android WebView.", Toast.LENGTH_LONG).show();
            return;
        }
        String titleUrl = playbackKey;
        AlertDialog loading = new AlertDialog.Builder(this).setMessage("Търсене на български субтитри…")
                .setNegativeButton("Назад", null).show();
        network.execute(() -> {
            try {
                List<MovieSubtitles.Track> tracks = MovieSubtitles.find(titleUrl,selectedMovieId);
                runOnUiThread(() -> {
                    if (!loading.isShowing() || webPlayer != view || isFinishing()) return;
                    loading.dismiss();
                    String[] labels = new String[tracks.size() + 1];
                    for (int i = 0; i < tracks.size(); i++) labels[i] = tracks.get(i).label+
                            (smart.on(MATCH,playbackKey) && playbackDuration>=60 && id(tracks.get(i).url).equals(smart.learned.getString("track"+trackKey(),""))?" · последен избор":"");
                    labels[tracks.size()] = "Изключи външните субтитри";
                    AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                            .setTitle(tracks.isEmpty() ? "Няма намерени български субтитри" : "Български субтитри")
                            .setNegativeButton("Назад", null);
                    dialog.setItems(labels, (ignored, index) -> {
                        if (webPlayer != view) return;
                        if (index == tracks.size()) {
                            movieSubtitle = "";
                            applyMovieSubtitle(view);
                        } else {
                            downloadMovieSubtitle(view, tracks.get(index));
                        }
                    }).show();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> subtitleError(view, loading));
            }
        });
    }

    private void downloadMovieSubtitle(WebView view, MovieSubtitles.Track track) {
        AlertDialog loading = new AlertDialog.Builder(this).setMessage("Зареждане на субтитри…")
                .setNegativeButton("Назад", null).show();
        network.execute(() -> {
            try {
                String vtt = MovieSubtitles.download(track);
                runOnUiThread(() -> {
                    if (!loading.isShowing() || webPlayer != view || isFinishing()) return;
                    loading.dismiss();
                    movieSubtitle = vtt;
                    trackId=id(track.url);
                    if(smart.on(MATCH,playbackKey) && playbackDuration>=60)smart.learned.edit().putString("track"+trackKey(),trackId).apply();
                    applyMovieSubtitle(view);
                    hidePlayerControls();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> subtitleError(view, loading));
            }
        });
    }

    private void subtitleError(WebView view, AlertDialog loading) {
        if (!loading.isShowing() || webPlayer != view || isFinishing()) return;
        loading.dismiss();
        Toast.makeText(this, "Субтитрите са недостъпни. Опитай отново.", Toast.LENGTH_LONG).show();
    }

    private void applyMovieSubtitle(WebView view) {
        narrator.stop();
        float delay=smart.on(OFFSET,playbackKey) && playbackDuration>=60 ? smart.learned.getInt(offsetKey(),0)/1000f:0;
        view.evaluateJavascript("window.postMessage({channel:'" + mediaChannel
                + "',command:'subtitles',offset:" + delay + ",vtt:" + JSONObject.quote(movieSubtitle) + "},'*')", null);
        root.removeCallbacks(subtitleTick);
        if (subtitleOverlay == null && !movieSubtitle.isEmpty()) {
            subtitleOverlay = label("", 24, Color.WHITE, true);
            subtitleOverlay.setGravity(Gravity.CENTER);
            subtitleOverlay.setMaxWidth(root.getWidth() * 4 / 5);
            subtitleOverlay.setMaxLines(5);
            subtitleOverlay.setPadding(dp(12), dp(4), dp(12), dp(4));
            subtitleOverlay.setBackgroundColor(0xc0000000);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            params.bottomMargin = dp(86);
            root.addView(subtitleOverlay, params);
        }
        if (subtitleOverlay != null) subtitleOverlay.setVisibility(View.GONE);
        layers();
        if (!movieSubtitle.isEmpty()) root.postDelayed(subtitleTick, 200);
    }

    private void refreshMovieSubtitle() {
        WebView view = webPlayer;
        if (view == null || movieSubtitle.isEmpty() || subtitleOverlay == null) return;
        String selection = movieSubtitle;
        view.evaluateJavascript("[window.zenoSubtitle || '',!!window.zenoPaused,window.zenoSpeed||1]", value -> {
            if (view != webPlayer || movieSubtitle != selection || subtitleOverlay == null) return;
            try {
                JSONArray data=new JSONArray(value);
                String text=data.optString(0);
                if(activityResumed && !data.optBoolean(1) && smart.on(VOICE,playbackKey))
                    narrator.cue(text,(float)data.optDouble(2,1)*smart.setting("VOICE0",playbackKey,100)/100f);
                else narrator.cue("",1);
                if (!TextUtils.equals(subtitleOverlay.getText(), text)) subtitleOverlay.setText(text);
                subtitleOverlay.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            } catch (org.json.JSONException ignored) {
                subtitleOverlay.setVisibility(View.GONE);
            }
            root.removeCallbacks(subtitleTick);
            root.postDelayed(subtitleTick, 200);
        });
    }

    private void chooseQuality() {
        WebView view = webPlayer;
        if (view == null) return;
        if (!scriptReady) {
            qualityFallback();
            return;
        }
        int request = ++mediaCommand;
        view.evaluateJavascript("window.zenoQuality=null;window.postMessage({channel:'" + mediaChannel
                + "',id:" + request + ",command:'quality'},'*')", null);
        view.postDelayed(() -> {
            if (webPlayer != view || request != mediaCommand) return;
            view.evaluateJavascript("window.zenoQuality", result -> {
                if (webPlayer != view || request != mediaCommand) return;
                try {
                    JSONObject choice = new JSONObject(result);
                    if (choice.optInt("id") != request) {
                        qualityFallback();
                        return;
                    }
                    if (choice.optBoolean("providerMenu")) {
                        showTouchOptions();
                        return;
                    }
                    showQualityChoices(view, choice);
                } catch (org.json.JSONException failure) {
                    qualityFallback();
                }
            });
        }, 450);
    }

    private void showQualityChoices(WebView view, JSONObject choice) {
        JSONArray levels = choice.optJSONArray("levels");
        if (levels == null || levels.length() == 0 || levels.length() > 30) {
            qualityFallback();
            return;
        }
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> indices = new java.util.ArrayList<>();
        int checked = -1;
        for (int i = 0; i < levels.length(); i++) {
            String label = levels.optString(i).trim();
            if (label.isEmpty()) continue;
            if (i == choice.optInt("selected", -1)) checked = labels.size();
            if(selected!=null && smart.on(QUALITY,playbackKey) && smart.on(HEALTH,playbackKey)){
                Evidence e=smart.record("p."+provider(selected));
                if(e.stableSamples>=2 && label.matches("(?i).*\\b"+e.stable+"p?\\b.*"))label+=" · стабилно при предишно гледане";
            }
            labels.add(label.equalsIgnoreCase("auto") ? "Автоматично" : label);
            indices.add(i);
        }
        if (labels.isEmpty()) {
            qualityFallback();
            return;
        }
        root.removeCallbacks(hideControls);
        new AlertDialog.Builder(this).setTitle("Качество")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, selected) -> {
                    dialog.dismiss();
                    if (webPlayer != view) return;
                    int request = ++mediaCommand;
                    view.evaluateJavascript("window.postMessage({channel:'" + mediaChannel + "',id:" + request
                            + ",command:'setQuality',frame:" + JSONObject.quote(choice.optString("frame"))
                            + ",index:" + indices.get(selected) + "},'*')", null);
                })
                .setNegativeButton("Назад", null)
                .setOnDismissListener(dialog -> { if (webPlayer == view) showPlayerControls(); })
                .show();
    }

    private void qualityFallback() {
        new AlertDialog.Builder(this).setTitle("Качество")
                .setMessage("Плеърът не показва списък с качества. Ако видеото още не е започнало, пусни го и опитай отново.")
                .setNegativeButton("Назад", null)
                .setPositiveButton("Опции на плеъра", (dialog, which) -> {
                    if (webPlayer != null) showTouchOptions();
                }).show();
    }

    private void showTouchOptions() {
        hidePlayerControls();
        toast("Докосни видеото, за да отвориш опциите на плеъра.");
    }

    private void tapPlayer(float x, float y) {
        View target = fullscreen != null ? fullscreen : webPlayer;
        if (target == null || target.getWidth() == 0) return;
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent touch = MotionEvent.obtain(now, now, action, x, y, 0);
            touch.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            target.dispatchTouchEvent(touch);
            touch.recycle();
        }
    }

    private void media(String command) {
        WebView view = webPlayer;
        if (view == null) return;
        if (trailerPlayer) {
            view.evaluateJavascript("typeof trailerControl === 'function' && trailerControl('" + command + "')",
                    result -> {
                        if (webPlayer == view && !"true".equals(result) &&
                                (command.equals("play") || command.equals("toggle"))) {
                            tapPlayer(root.getWidth() / 2f, root.getHeight() / 2f);
                        }
                    });
            return;
        }
        int id = ++mediaCommand;
        boolean canTap = command.equals("toggle") || command.equals("play");
        if (!scriptReady) {
            if (canTap) tapPlayer(root.getWidth() / 2f, root.getHeight() / 2f);
            else if (command.equals("stop")) onBackPressedFromStop();
            else showProviderHint();
            return;
        }
        view.evaluateJavascript("window.postMessage({channel:'" + mediaChannel + "',id:" + id
                + ",command:'" + command + "'},'*')", null);
        view.postDelayed(() -> {
            if (webPlayer != view || id != mediaCommand) return;
            view.evaluateJavascript("window.zenoMediaDone===" + id, result -> {
                if (webPlayer != view || id != mediaCommand || "true".equals(result)) return;
                if (canTap) tapPlayer(root.getWidth() / 2f, root.getHeight() / 2f);
                else if (command.equals("stop")) onBackPressedFromStop();
                else showProviderHint();
            });
        }, 450);
    }

    private void showProviderHint() {
        Toast.makeText(this, "Използвай „Опции на плеъра“ за този плеър.", Toast.LENGTH_SHORT).show();
    }

    private void onBackPressedFromStop() {
        exitPlayback(true);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (webPlayer == null) return super.dispatchKeyEvent(event);
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean select = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean direction = key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_RIGHT;
        if (mediaKey(event)) return true;
        if (key == KeyEvent.KEYCODE_MENU) {
            if (down && event.getRepeatCount() == 0) {
                showPlayerControls();
            }
            return true;
        }
        if (!down && promptKey == key && key != KeyEvent.KEYCODE_UNKNOWN) {
            promptKey = KeyEvent.KEYCODE_UNKNOWN;
            if (select && !event.isCanceled()) {
                if (resumePrompt != null) resumePrompt.postMessage("ok");
                else if (resumeMarker != null) {
                    float x = resumeMarker.getX() + dp(150)/2f;
                    float y = resumeMarker.getY() + dp(40)/2f;
                    clearResumeMarker();
                    tapPlayer(x, y);
                }
            }
            return true;
        }
        boolean fallback = bysePlayer && !started && webPlayer.getAlpha() > 0 && (!select || resumeMarker != null);
        if ((resumePrompt != null || fallback) && !playerControls.isShown()
                && (select || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (down && event.getRepeatCount() == 0) {
                promptKey = key;
                if (!select) {
                    boolean right = key == KeyEvent.KEYCODE_DPAD_RIGHT;
                    if (resumePrompt != null) resumePrompt.postMessage(right ? "right" : "left");
                    else markByseChoice(right);
                }
            }
            return true;
        }
        if (direction) {
            boolean visible = playerControls.isShown();
            if (down) showPlayerControls();
            if (!visible || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) return true;
        }
        if (select && !playerControls.isShown()) {
            if (!down && !event.isCanceled()) media("toggle");
            return true;
        }
        if (select && down) showPlayerControls();
        return super.dispatchKeyEvent(event);
    }

    private boolean mediaKey(KeyEvent event) {
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        String command;
        switch (key) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: command = "toggle"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: command = "play"; break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: command = "pause"; break;
            case KeyEvent.KEYCODE_MEDIA_STOP: command = "stop"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD:
            case KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD: command = "rewind"; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_STEP_FORWARD: command = "forward"; break;
            default: command = null;
        }
        if (webPlayer != null && command != null) {
            if (down && (event.getRepeatCount() == 0 || "rewind".equals(command) || "forward".equals(command))) media(command);
            return true;
        }
        return false;
    }

    private void hideFullscreen() {
        if (fullscreen == null) return;
        root.removeView(fullscreen);
        fullscreen = null;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenCallback = null;
        callback.onCustomViewHidden();
        if (webPlayer != null) webPlayer.requestFocus();
        immersive();
    }

    private void closePlayer() {
        hideFullscreen();
        if (webPlayer == null) return;
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        root.removeCallbacks(hideControls);
        root.removeCallbacks(clockTick);
        root.removeCallbacks(subtitleTick);
        if (subtitleOverlay != null) root.removeView(subtitleOverlay);
        subtitleOverlay = null;
        narrator.release();
        if(mask!=null){root.removeView(mask);mask=null;}
        root.removeView(playerTime);
        playerTime = null;
        root.removeView(controlStrip);
        root.removeView(controlToggle);
        controlStrip = null;
        controlToggle = null;
        playerControls = null;
        playControl = null;
        root.removeView(webPlayer);
        webPlayer.stopLoading();
        webPlayer.destroy();
        clearResumeMarker();
        resumePrompt = null;
        webPlayer = null;
        immersive();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public void onBackPressed() {
        if (resumeMarker != null) {
            clearResumeMarker();
            return;
        }
        if (playerControls != null && playerControls.isShown()) {
            hidePlayerControls();
            return;
        }
        if (fullscreen != null) {
            hideFullscreen();
            return;
        }
        if (back.isEmpty()) {
            super.onBackPressed();
            return;
        }
        exitPlayback(true);
    }

    @Override protected void onPause() {
        activityResumed = false;
        narrator.stop();
        if (root != null) root.removeCallbacks(clockTick);
        if (mediaSession != null) mediaSession.setActive(false);
        if (webPlayer != null && trailerPlayer) media("pause");
        if (webPlayer != null && scriptReady) {
            webPlayer.evaluateJavascript("window.postMessage({channel:'" + mediaChannel + "',id:"
                    + (++mediaCommand) + ",command:'pause'},'*')", null);
        }
        if (webPlayer != null) webPlayer.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (playerTime != null) refreshPlayerTime();
        if (mediaSession != null) mediaSession.setActive(true);
        if (webPlayer != null) webPlayer.onResume();
    }

    @Override protected void onDestroy() {
        current.cancel();
        for(Screen old:back)old.cancel();
        closePlayer();
        network.shutdownNow();
        artwork.shutdownNow();
        super.onDestroy();
    }
}
