package tv.zenoplay.client;

import android.app.Activity;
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
    private MediaSession mediaSession;
    private LinearLayout playerControls;
    private View playControl;
    private TextView pointer;
    private float pointerX, pointerY;
    private String mediaChannel;
    private int mediaCommand;
    private boolean scriptReady;
    private boolean externalPlayer;
    private String selectedMovieId = "";
    private boolean trailerPlayer;
    private WatchHistory watchHistory;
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
        Screen(View view) { this.view = view; }
    }

    private interface Result<T> { void accept(T data); }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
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
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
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
        view.setMinHeight(dp(43));
        focusable(view, action);
        return view;
    }

    private ScrollView body(LinearLayout container, LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        scroll.addView(content);
        container.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return scroll;
    }

    private LinearLayout shell(String title, boolean nav) {
        LinearLayout container = column();
        container.setBackground(new WinterBackground());
        container.setPadding(dp(35), dp(22), dp(35), dp(16));
        LinearLayout bar = row();
        TextView brand = label("▶  ZenoPlay", 25, ACCENT, true);
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        if (nav) {
            menuButton(bar, "⌂", "Начало", () -> catalog("Начало", ZenoSite.ROOT));
            menuButton(bar, "🎬", "Филми", () -> catalog("Филми", ZenoSite.ROOT + "movies/"));
            menuButton(bar, "▣", "Сериали", () -> catalog("Сериали", ZenoSite.ROOT + "tv-shows/"));
            menuButton(bar, "▦", "Жанрове", this::genres);
            menuButton(bar, "▤", "Колекции", () -> catalog("Колекции", ZenoSite.ROOT + "collections/"));
            menuButton(bar, "⌕", "Търсене", this::search);
        } else if (current != null) {
            menuButton(bar, "⌂", "Начало", this::goHome);
            menuButton(bar, "‹", "Назад", this::onBackPressed);
        }
        container.addView(bar);
        TextView titleView = label(title, 31, Color.WHITE, true);
        titleView.setPadding(0, dp(15), 0, dp(12));
        if (nav && title.equals("Начало")) {
            LinearLayout heading = row();
            heading.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
            menuButton(heading, "★", "ТОП Заглавия", this::topYears);
            menuButton(heading, "▦", "Филми по години", () -> years(true));
            menuButton(heading, "▦", "Сериали по години", () -> years(false));
            menuButton(heading, "⚙", "Настройки", this::showSettings);
            container.addView(heading);
        } else if (nav && (title.equals("Филми") || title.equals("Сериали"))) {
            LinearLayout heading = row();
            heading.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
            menuButton(heading, "▦", "По години", () -> years(title.equals("Филми")));
            container.addView(heading);
        } else {
            container.addView(titleView);
        }
        return container;
    }

    private void menuButton(LinearLayout parent, String icon, String title, Runnable action) {
        addButton(parent, icon + "  " + title, action);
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
        }
        current = new Screen(layout);
        attach(current);
        return current;
    }

    private void attach(Screen screen) {
        root.removeAllViews();
        root.addView(screen.view, new FrameLayout.LayoutParams(-1, -1));
        if (screen.lastFocus != null) screen.lastFocus.requestFocus();
    }

    private <T> void load(LinearLayout content, Callable<T> job, Result<T> render) {
        Object request = new Object();
        content.setTag(LOAD_TAG, request);
        content.removeAllViews();
        content.addView(label("Зареждане…", 19, MUTED, false));
        network.execute(() -> {
            try {
                T data = job.call();
                runOnUiThread(() -> {
                    if (isDestroyed() || content.getTag(LOAD_TAG) != request) return;
                    content.removeAllViews();
                    render.accept(data);
                    focusContent(content);
                });
            } catch (Exception failure) {
                android.util.Log.w("ZenoPlay", "Request failed", failure);
                runOnUiThread(() -> {
                    if (isDestroyed() || content.getTag(LOAD_TAG) != request) return;
                    content.removeAllViews();
                    content.addView(label("Връзката със ZenoPlay е недостъпна.", 19, MUTED, false));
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
            load(content, Catalog::home, all -> {
                for (boolean movies : new boolean[]{true, false}) {
                    content.addView(label(movies ? "Филми" : "Сериали", 22, ACCENT, true));
                    java.util.ArrayList<ZenoSite.Item> section = new java.util.ArrayList<>();
                    for (ZenoSite.Item item : all) if (Catalog.movie(item.url) == movies) section.add(item);
                    grid(content, section);
                }
            });
        } else if (url.equals(ZenoSite.ROOT + "movies/") || url.equals(ZenoSite.ROOT + "tv-shows/")) {
            int size = posterColumns() * 4;
            load(content, () -> Catalog.page(Catalog.urls(null,url.endsWith("movies/")),null,size),
                    page -> merged(content,title,page));
        } else {
            load(content, () -> ZenoSite.open(url), page -> renderCatalog(content,title,page));
        }
    }

    private void merged(LinearLayout content, String title, Catalog.Page page) {
        grid(content,page.items);
        if (page.items.isEmpty()) content.addView(label("Няма намерени заглавия.",19,MUTED,false));
        LinearLayout paging = row();
        if (page.previous != null) addButton(paging,"‹ Предишна", () -> {
            LinearLayout shell = shell(title,true);
            LinearLayout previous = content(shell);
            show(shell);
            merged(previous,title,page.previous);
            focusContent(previous);
        });
        if (page.more()) addButton(paging,"Следваща ›", () -> {
            LinearLayout shell = shell(title,true);
            LinearLayout next = content(shell);
            show(shell);
            int size = posterColumns()*4;
            load(next, () -> Catalog.page(page.next,page,size), result -> merged(next,title,result));
        });
        if (paging.getChildCount() > 0) content.addView(paging);
    }

    private void renderCatalog(LinearLayout content, String title, Document page) {
        List<ZenoSite.Item> items = ZenoSite.cards(page);
        grid(content, items);
        if (items.isEmpty()) content.addView(label("Няма намерени заглавия.", 19, MUTED, false));
        LinearLayout paging = row();
        for (String direction : new String[]{"prev", "next"}) {
            String url = ZenoSite.attr(page, "a." + direction + ".page-numbers, a[rel=" + direction + "]", "abs:href");
            if (ZenoSite.siteUrl(url)) addButton(paging, direction.equals("prev") ? "‹ Предишна" : "Следваща ›",
                    () -> catalog(title, url));
        }
        if (paging.getChildCount() > 0) content.addView(paging);
    }

    private void genres() {
        LinearLayout shell = shell("Жанрове", true);
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> ZenoSite.genres(ZenoSite.open(ZenoSite.ROOT)), items -> {
            LinearLayout line = null;
            for (int i = 0; i < items.size(); i++) {
                if (i % 4 == 0) line = categoryRow(content);
                ZenoSite.Item item = items.get(i);
                categoryTile(line, item.title.replace("Научна-фантастика", "Научна фантастика"),
                        () -> catalog(item.title, item.url));
            }
            if (items.isEmpty()) content.addView(label("Няма налични жанрове.", 19, MUTED, false));
        });
    }

    private LinearLayout categoryRow(LinearLayout content) {
        LinearLayout line = row();
        line.setBaselineAligned(false);
        line.setWeightSum(4);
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
                if (i % 4 == 0) line = categoryRow(content);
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
        int pageSize = posterColumns() * 4;
        load(content, () -> ZenoSite.titlesByYear(year, movies ? "/movie/" : "/tv-show/", previous, pageSize), page -> {
            grid(content, page.items);
            if (page.items.isEmpty()) content.addView(label("Няма намерени заглавия.", 19, MUTED, false));
            if (page.hasNext()) addButton(content, "Следваща ›", () -> yearCatalog(movies, year, page));
        });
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
                if (index++ % 4 == 0) line = categoryRow(content);
                categoryTile(line, year, () -> topMovies(year));
            }
        });
    }

    private void topMovies(String year) {
        LinearLayout shell = shell("ТОП Заглавия · " + year, false);
        shell.addView(label("TMDB · Популярност и зрителски оценки", 14, MUTED, false));
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> ZenoSite.topMovies(year), items -> {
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
        terms.removeIf(query::equalsIgnoreCase);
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
        int available = getResources().getDisplayMetrics().widthPixels - 2 * dp(35)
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

    private void showSettings() {
        LinearLayout shell = shell("Настройки", false);
        LinearLayout content = content(shell);
        LinearLayout row = horizontalChoices(content);
        menuButton(row, "◷", "История", this::showWatchHistory);
        LinearLayout updateColumn = column();
        row.addView(updateColumn);
        menuButton(updateColumn, "↻", "Обновявания", () -> updates.check(true));
        menuButton(updateColumn, "⚙", "Опции за обновяване", () -> updates.settings());
        menuButton(row, "▤", "Промени", this::showChanges);
        android.widget.CheckBox webViewCheck = new android.widget.CheckBox(this);
        webViewCheck.setText("Проверявай WebView при отваряне на плеъра");
        webViewCheck.setChecked(getPreferences(MODE_PRIVATE).getBoolean("webViewCheck", true));
        webViewCheck.setOnCheckedChangeListener((button, checked) -> {
            getPreferences(MODE_PRIVATE).edit().putBoolean("webViewCheck", checked).apply();
            if (checked) webViewChecked = false;
        });
        content.addView(webViewCheck);
        show(shell);
        content.requestFocus();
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
            int size = posterColumns()*4;
            load(content, () -> Catalog.page(Catalog.urls(query,true),null,size),
                    page -> merged(content, "Търсене · " + query, page));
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
        int width = getResources().getDisplayMetrics().widthPixels - 2 * dp(35);
        return Math.max(3, Math.min(8, width / dp(128)));
    }

    private void grid(LinearLayout content, List<ZenoSite.Item> items) {
        int width = getResources().getDisplayMetrics().widthPixels - 2 * dp(35);
        int columns = posterColumns();
        int cardMargin = dp(4.5f);
        int cardPadding = dp(5);
        int cardWidth = width / columns - 2 * cardMargin;
        int posterHeight = Math.round((cardWidth - 2 * cardPadding) * 1.5f);
        int rowsLeft = (items.size() + columns - 1) / columns;
        int rowEnd = 0;
        LinearLayout line = null;
        for (int i = 0; i < items.size(); i++) {
            ZenoSite.Item item = items.get(i);
            if (i == rowEnd) {
                int remaining = items.size() - i;
                rowEnd += (remaining + rowsLeft - 1) / rowsLeft;
                rowsLeft--;
                line = row();
                line.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                content.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout card = column();
            card.setPadding(cardPadding, cardPadding, cardPadding, dp(6));
            focusable(card, () -> {
                if (item.url.contains("/collections/")) catalog(item.title, item.url);
                else details(item);
            });
            card.setContentDescription(item.title + " " + item.subtitle);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(cardWidth, -2);
            params.setMargins(cardMargin, dp(4), cardMargin, dp(8));
            line.addView(card, params);
            card.addView(poster(item.image), new LinearLayout.LayoutParams(-1, posterHeight));
            TextView name = label(item.title, 14, Color.WHITE, true);
            name.setLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(4), dp(4), dp(4), 0);
            card.addView(name);
            if (!item.subtitle.isEmpty()) {
                TextView meta = label(item.subtitle, 12, MUTED, false);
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
        Bitmap known = cache.get(url);
        if (known != null) {
            image.setImageBitmap(known);
            return image;
        }
        artwork.execute(() -> {
            try {
                URLConnection connection = new URL(url).openConnection();
                connection.setConnectTimeout(7500);
                connection.setReadTimeout(7500);
                connection.setRequestProperty("User-Agent", ZenoSite.AGENT);
                try (InputStream stream = connection.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(stream);
                    if (bitmap == null) return;
                    cache.put(url, bitmap);
                    runOnUiThread(() -> { if (!isDestroyed()) image.setImageBitmap(bitmap); });
                }
            } catch (Exception failure) {
                android.util.Log.d("ZenoPlay", "Poster unavailable");
            }
        });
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
            LinearLayout hero = row();
            hero.setGravity(Gravity.TOP);
            String image = item.image.isEmpty() ? ZenoSite.attr(page, "meta[property=og:image]", "content") : item.image;
            LinearLayout posterColumn = column();
            hero.addView(posterColumn, new LinearLayout.LayoutParams(dp(200), -2));
            posterColumn.addView(poster(image), new LinearLayout.LayoutParams(dp(178), dp(267)));
            LinearLayout info = column();
            info.setPadding(dp(20), 0, 0, 0);
            hero.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            content.addView(hero);
            String description = ZenoSite.attr(page, "main[data-description]", "data-description");
            if (!item.subtitle.isEmpty()) info.addView(label(item.subtitle, 16, ACCENT, true));
            if (!description.isEmpty()) {
                TextView summary = label(description, 17, MUTED, false);
                summary.setPadding(0, dp(8), 0, dp(12));
                info.addView(summary);
            }
            boolean movie = Catalog.movie(item.url);
            boolean episode = Catalog.episode(item.url);
            Sources.Clip clip = selected == null ? data.clips.get("") : selected;
            if (movie && clip != null) clip.movieId = data.id;
            boolean playable = clip != null && (clip.zeno != null || !clip.extra.isEmpty());
            if (movie) {
                LinearLayout actions = row();
                actions.setBaselineAligned(false);
                info.addView(actions, new LinearLayout.LayoutParams(-1, -2));
                if (playable) addButton(actions, "▶  Избери плеър", () -> playerList(item,false,clip));
                actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
                String movieId = data.id.isEmpty() ? data.trailer : data.id;
                addButton(actions, "▶  Trailer", () -> openTrailer(movieId));
                if (playable) addButton(info, "▶  Пусни с първия плеър", () -> playerList(item,true,clip));
            } else if (playable) {
                addButton(info, "▶  Избери плеър", () -> playerList(item,false,clip));
                addButton(info, "▶  Пусни с първия плеър", () -> playerList(item,true,clip));
            } else if (!episode) {
                addSeasons(info, item, data);
            }
            addGenres(posterColumn, page);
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
            seasons.computeIfAbsent(season, key -> new java.util.ArrayList<>()).add(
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
            season.getValue().sort(java.util.Comparator.comparingInt(entry -> Integer.parseInt(entry.subtitle)));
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

    private void playerList(ZenoSite.Item movie, boolean autoPlay, Sources.Clip clip) {
        LinearLayout shell = shell("Плеъри · " + movie.title, false);
        LinearLayout content = content(shell);
        Screen screen = show(shell);
        load(content, clip::resolve, players -> {
            if (players.isEmpty()) content.addView(label("Няма налични плеъри за това заглавие.", 19, MUTED, false));
            LinearLayout choices = horizontalChoices(content);
            for (Sources.Choice player : players) {
                String language = player.rank == 0 ? "  ·  CAM" : player.subtitle.equals("bg") ? "  ·  БГ" : "";
                addButton(choices, "▶  " + player.title + language, () -> offerResume(movie, player, clip.movieId));
            }
            if (autoPlay && !players.isEmpty() && current == screen) {
                content.requestFocus();
                offerResume(movie, players.get(0),clip.movieId);
            }
        });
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

    private void registerProgress(WebView view, String key) {
        String expectedOrigin = playbackUrl.startsWith(Catalog.ZIP) ? "https://filmizip.com" : "https://zenoplay.to";
        WebViewCompat.addWebMessageListener(view, "zenoProgress", Collections.singleton(expectedOrigin),
                (source, message, origin, mainFrame, reply) -> {
                    if (!mainFrame || source != webPlayer
                            || !expectedOrigin.equals(origin.toString())) return;
                    try {
                        String payload = message.getData();
                        if (payload == null || payload.length() > 200) return;
                        JSONObject progress = new JSONObject(payload);
                        long position = progress.optLong("position", -1);
                        long duration = progress.optLong("duration", 0);
                        if (position < 0 || duration < 60 || duration > 172800 || position > duration) return;
                        playbackPosition = position;
                        playbackDuration = duration;
                        playbackRate = Math.max(0.1, Math.min(16, progress.optDouble("rate", 1)));
                        if (progress.optBoolean("stalled")) {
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
                                long previous = watchedByFrame.getOrDefault(frame, 0L);
                                long extra = Math.max(0, watched - previous);
                                if (extra > 0 || previous > 0) {
                                    watchedByFrame.put(frame, Math.max(watched, previous));
                                    watchHistory.record(watchedTitle, extra, position);
                                }
                            }
                        }
                        android.content.SharedPreferences history = getSharedPreferences("playback", MODE_PRIVATE);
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

    private void play(ZenoSite.Item title, Sources.Choice player, long resumeAt, long resumeDuration) {
        watchedTitle = title;
        externalPlayer = !player.primary;
        movieSubtitle = "";
        automaticRecoveryUsed = false;
        showPlayer(player.title, title.url, resumeAt, resumeDuration, player.url);
    }

    private void showPlayer(String provider, String progressKey, long resumeAt, long resumeDuration, String sourceUrl) {
        trailerPlayer = progressKey == null;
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
        scriptReady = !trailerPlayer && registerPlayerScript(view, script);
        if (scriptReady && supportsProgress()) {
            try {
                registerProgress(view, progressKey);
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
                if (subtitleOverlay != null) subtitleOverlay.bringToFront();
                if (playerTime != null) playerTime.bringToFront();
                if (playerControls != null) playerControls.bringToFront();
                if (pointer != null) pointer.bringToFront();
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
        view.loadDataWithBaseURL(origin, html, "text/html", "UTF-8", null);
        if (!trailerPlayer) checkPlayerWebView();
    }

    private boolean webViewChecked;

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
        addButton(playerControls, "Опции на плеъра", this::enablePointer);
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
        root.addView(playerControls, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        playerControls.setVisibility(View.GONE);
        playerTime = label("", 17, Color.WHITE, true);
        playerTime.setBackground(shape(0xe6101722, 0, 0));
        playerTime.setPadding(dp(13), dp(7), dp(13), dp(7));
        FrameLayout.LayoutParams timeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        timeParams.setMarginEnd(dp(22));
        root.addView(playerTime, timeParams);
        refreshPlayerTime();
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
        if (!trailerPlayer) settings.setPositiveButton("Качество", (dialog, which) -> chooseQuality());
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

    private void showPlayerControls() {
        if (playerControls == null) return;
        if (!playerControls.isShown()) {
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
                    for (int i = 0; i < tracks.size(); i++) labels[i] = tracks.get(i).label;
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
        view.evaluateJavascript("window.postMessage({channel:'" + mediaChannel
                + "',command:'subtitles',vtt:" + JSONObject.quote(movieSubtitle) + "},'*')", null);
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
        if (!movieSubtitle.isEmpty()) root.postDelayed(subtitleTick, 200);
    }

    private void refreshMovieSubtitle() {
        WebView view = webPlayer;
        if (view == null || movieSubtitle.isEmpty() || subtitleOverlay == null) return;
        String selection = movieSubtitle;
        view.evaluateJavascript("window.zenoSubtitle || ''", value -> {
            if (view != webPlayer || movieSubtitle != selection || subtitleOverlay == null) return;
            try {
                Object decoded = new org.json.JSONTokener(value).nextValue();
                String text = decoded instanceof String ? (String) decoded : "";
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
                        enablePointer();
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
                    if (webPlayer != null) enablePointer();
                }).show();
    }

    private void enablePointer() {
        hidePlayerControls();
        pointer = label("✚", 24, ACCENT, true);
        pointer.setGravity(Gravity.CENTER);
        pointer.setShadowLayer(dp(3), 0, 0, Color.BLACK);
        root.addView(pointer, new FrameLayout.LayoutParams(dp(32), dp(32)));
        pointerX = root.getWidth() / 2f;
        pointerY = root.getHeight() / 2f;
        movePointer(0, 0);
        Toast.makeText(this, "Стрелки: местене · OK: избор · Назад: изход", Toast.LENGTH_SHORT).show();
    }

    private void movePointer(int dx, int dy) {
        pointerX = Math.max(1, Math.min(root.getWidth() - 1, pointerX + dp(dx)));
        pointerY = Math.max(1, Math.min(root.getHeight() - 1, pointerY + dp(dy)));
        pointer.setTranslationX(pointerX - dp(16));
        pointer.setTranslationY(pointerY - dp(16));
        View target = fullscreen != null ? fullscreen : webPlayer;
        long now = SystemClock.uptimeMillis();
        MotionEvent hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, pointerX, pointerY, 0);
        hover.setSource(android.view.InputDevice.SOURCE_MOUSE);
        target.dispatchGenericMotionEvent(hover);
        hover.recycle();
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
        closePlayer();
        current = back.pop();
        attach(current);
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
                if (pointer != null) {
                    root.removeView(pointer);
                    pointer = null;
                }
                showPlayerControls();
            }
            return true;
        }
        if (pointer != null && (direction || select)) {
            if (down && direction) movePointer(key == KeyEvent.KEYCODE_DPAD_LEFT ? -18 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 18 : 0,
                    key == KeyEvent.KEYCODE_DPAD_UP ? -18 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 18 : 0);
            if (!down && select) tapPlayer(pointerX, pointerY);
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
        root.removeView(playerTime);
        playerTime = null;
        root.removeView(playerControls);
        playerControls = null;
        playControl = null;
        if (pointer != null) root.removeView(pointer);
        pointer = null;
        root.removeView(webPlayer);
        webPlayer.stopLoading();
        webPlayer.destroy();
        webPlayer = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public void onBackPressed() {
        if (pointer != null) {
            root.removeView(pointer);
            pointer = null;
            showPlayerControls();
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
        closePlayer();
        current = back.pop();
        attach(current);
    }

    @Override protected void onPause() {
        activityResumed = false;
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
        closePlayer();
        network.shutdownNow();
        artwork.shutdownNow();
        super.onDestroy();
    }
}
