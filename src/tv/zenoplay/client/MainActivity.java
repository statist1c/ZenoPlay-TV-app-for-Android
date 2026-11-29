package tv.zenoplay.client;

import android.app.Activity;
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
        root = new FrameLayout(this);
        root.setBackgroundColor(BACKGROUND);
        setContentView(root);
        immersive();
        catalog("Начало", ZenoSite.ROOT);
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
        container.setBackgroundColor(BACKGROUND);
        container.setPadding(dp(35), dp(22), dp(35), dp(16));
        LinearLayout bar = row();
        TextView brand = label("▶  ZenoPlay", 25, ACCENT, true);
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        if (nav) {
            addButton(bar, "Начало", () -> catalog("Начало", ZenoSite.ROOT));
            addButton(bar, "Филми", () -> catalog("Филми", ZenoSite.ROOT + "movies/"));
            addButton(bar, "Сериали", () -> catalog("Сериали", ZenoSite.ROOT + "tv-shows/"));
            addButton(bar, "Жанрове", this::genres);
            addButton(bar, "Колекции", () -> catalog("Колекции", ZenoSite.ROOT + "collections/"));
            addButton(bar, "Търсене", this::search);
        } else if (current != null) {
            addButton(bar, "‹ Назад", this::onBackPressed);
        }
        container.addView(bar);
        TextView titleView = label(title, 31, Color.WHITE, true);
        titleView.setPadding(0, dp(15), 0, dp(12));
        container.addView(titleView);
        return container;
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

    private void catalog(String title, String url) {
        boolean home = url.equals(ZenoSite.ROOT);
        LinearLayout shell = shell(title, true);
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> ZenoSite.open(url), page -> {
            if (home) {
                List<ZenoSite.Item> all = ZenoSite.cards(page);
                for (boolean movies : new boolean[]{true, false}) {
                    String path = movies ? "/movie/" : "/tv-show/";
                    content.addView(label(movies ? "Филми" : "Сериали", 22, ACCENT, true));
                    java.util.ArrayList<ZenoSite.Item> section = new java.util.ArrayList<>();
                    for (ZenoSite.Item item : all) if (item.url.contains(path)) section.add(item);
                    grid(content, section);
                }
                Element year = page.selectFirst("a[href*=/year/]");
                if (year != null && ZenoSite.siteUrl(year.absUrl("href"))) {
                    addButton(content, year.text(), () -> catalog(year.text(), year.absUrl("href")));
                }
            } else {
                renderCatalog(content, title, page);
            }
        });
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
                if (i % 4 == 0) {
                    line = row();
                    content.addView(line);
                }
                ZenoSite.Item item = items.get(i);
                TextView genre = button(item.title, () -> catalog(item.title, item.url));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(141), -2);
                params.setMargins(0, 0, dp(10), dp(10));
                line.addView(genre, params);
            }
            if (items.isEmpty()) content.addView(label("Няма налични жанрове.", 19, MUTED, false));
        });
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
        LinearLayout content = content(shell);
        Runnable submit = () -> {
            String query = input.getText().toString().trim();
            if (query.isEmpty()) {
                input.requestFocus();
                return;
            }
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(input.getWindowToken(), 0);
            form.getChildAt(1).requestFocus();
            load(content, () -> ZenoSite.open(ZenoSite.search(query)),
                    page -> renderCatalog(content, "Търсене · " + query, page));
        };
        addButton(form, "Търси", submit);
        input.setId(View.generateViewId());
        form.getChildAt(1).setNextFocusLeftId(input.getId());
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            submit.run();
            return true;
        });
        show(shell);
        input.requestFocus();
    }

    private void grid(LinearLayout content, List<ZenoSite.Item> items) {
        int width = getResources().getDisplayMetrics().widthPixels - dp(70);
        int columns = Math.max(3, Math.min(8, width / dp(128)));
        int cardWidth = width / columns;
        LinearLayout line = null;
        for (int i = 0; i < items.size(); i++) {
            ZenoSite.Item item = items.get(i);
            if (i % columns == 0) {
                line = row();
                line.setGravity(Gravity.TOP);
                content.addView(line);
            }
            LinearLayout card = column();
            card.setPadding(dp(5), dp(5), dp(5), dp(6));
            focusable(card, () -> {
                if (item.url.contains("/collections/")) catalog(item.title, item.url);
                else details(item);
            });
            card.setContentDescription(item.title + " " + item.subtitle);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(cardWidth - dp(9), -2);
            params.setMargins(0, dp(4), dp(9), dp(8));
            line.addView(card, params);
            card.addView(poster(item.image), new LinearLayout.LayoutParams(-1, (cardWidth - dp(19)) * 3 / 2));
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
        LinearLayout shell = shell(item.title, false);
        LinearLayout content = content(shell);
        show(shell);
        load(content, () -> ZenoSite.open(item.url), page -> {
            LinearLayout hero = row();
            hero.setGravity(Gravity.TOP);
            String image = item.image.isEmpty() ? ZenoSite.attr(page, "meta[property=og:image]", "content") : item.image;
            hero.addView(poster(image), new LinearLayout.LayoutParams(dp(135), dp(203)));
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
            if (page.selectFirst("[data-player-panel]") != null) {
                addButton(info, "▶  Избери плеър", () -> choosePlayer(item));
                addButton(info, "▶  Пусни с първия плеър", () -> quickPlay(item));
            }
            String season = "";
            for (Element episode : page.select("a.episode-card")) {
                String url = episode.absUrl("href");
                if (!ZenoSite.siteUrl(url)) continue;
                String number = episode.attr("data-season-number");
                if (!season.equals(number)) {
                    season = number;
                    TextView heading = label("Сезон " + number, 21, ACCENT, true);
                    heading.setPadding(0, dp(15), 0, 0);
                    content.addView(heading);
                }
                String title = "Епизод " + episode.attr("data-episode-number");
                ZenoSite.Item entry = new ZenoSite.Item(item.title + " · " + title, url, item.image, "Сезон " + number);
                addButton(content, title + "  ›", () -> details(entry));
            }
            for (Element genre : page.select("main a[href*=/genre/]")) {
                String url = genre.absUrl("href");
                if (ZenoSite.siteUrl(url)) addButton(content, genre.text(), () -> catalog(genre.text(), url));
            }
        });
    }

    private void choosePlayer(ZenoSite.Item movie) {
        playerList(movie, false);
    }

    private void quickPlay(ZenoSite.Item movie) {
        playerList(movie, true);
    }

    private void playerList(ZenoSite.Item movie, boolean autoPlay) {
        LinearLayout shell = shell("Плеъри · " + movie.title, false);
        LinearLayout content = content(shell);
        Screen screen = show(shell);
        load(content, () -> ZenoSite.players(movie.url), players -> {
            if (players.isEmpty()) content.addView(label("Няма налични плеъри за това заглавие.", 19, MUTED, false));
            for (ZenoSite.Item player : players) {
                String language = player.subtitle.equals("bg") ? "  ·  БГ" : "";
                addButton(content, "▶  " + player.title + language, () -> play(player));
            }
            if (autoPlay && !players.isEmpty() && current == screen) {
                content.requestFocus();
                play(players.get(0));
            }
        });
    }

    private void play(ZenoSite.Item player) {
        webPlayer = new WebView(this);
        WebView view = webPlayer;
        view.setBackgroundColor(Color.BLACK);
        view.setFocusable(true);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setDomStorageEnabled(true);
        view.getSettings().setMediaPlaybackRequiresUserGesture(false);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        view.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true);
        view.setWebViewClient(new WebViewClient() {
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
                video.requestFocus();
                immersive();
            }
            @Override public void onHideCustomView() { hideFullscreen(); }
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        show(view);
        view.requestFocus();
        String html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>html,body{height:100%;margin:0;background:#000}iframe{display:block;width:100%;height:100%;border:0}</style>"
                + "<iframe tabindex='0' title='Video player' src=\"" + TextUtils.htmlEncode(player.url)
                + "\" referrerpolicy='origin' allow='autoplay; encrypted-media; fullscreen; picture-in-picture' allowfullscreen></iframe>";
        view.loadDataWithBaseURL(ZenoSite.ROOT, html, "text/html", "UTF-8", null);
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
        root.removeView(webPlayer);
        webPlayer.stopLoading();
        webPlayer.destroy();
        webPlayer = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override public void onBackPressed() {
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
        if (webPlayer != null) webPlayer.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (webPlayer != null) webPlayer.onResume();
    }

    @Override protected void onDestroy() {
        closePlayer();
        network.shutdownNow();
        artwork.shutdownNow();
        super.onDestroy();
    }
}
