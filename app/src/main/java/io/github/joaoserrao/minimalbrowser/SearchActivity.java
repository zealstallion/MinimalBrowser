package io.github.joaoserrao.minimalbrowser;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.MenuItem;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;


public class SearchActivity extends AppCompatActivity implements WebViewHolder.Host {

    private static SearchActivity currentInstance;

    private static final String NTP_BASE_URL = "https://minimal.browser/";

    private static final String SECONDARY_HOME_URL = "https://claude.ai/";

    private static final String EXTRA_FROM_WIDGET = "fromWidget";
    private static final int DOUBLE_TAP_MS = 300;
    private static final float MIN_PANE_FRACTION = 0.1f;

    /**
     * Fallback height, in dp, of DuckDuckGo's search box, used only when it
     * cannot be measured from the page. Should sit just below the search box
     * and above the type tabs.
     */
    private static final int DDG_SEARCHBOX_SKIP_DP = 96;

    private WebView mainWebView;
    private WebView secondaryWebView;
    private WebView activeWebView;

    private EditText searchInput;
    private LinearLayout searchContainer;
    private LinearLayout topBar;
    private ProgressBar progressBar;
    private FrameLayout webArea;
    private FrameLayout leftContainer;
    private FrameLayout rightContainer;
    private LinearLayout splitContainer;

    private ValueCallback<Uri[]> pendingFileCallback;
    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                Uri[] uris = WebChromeClient.FileChooserParams.parseResult(
                        result.getResultCode(), result.getData());
                if (pendingFileCallback != null) {
                    // Must always deliver, even null on cancel, or the page's
                    // file input stays permanently stuck.
                    pendingFileCallback.onReceiveValue(uris);
                    pendingFileCallback = null;
                }
            });

    private boolean isSplit = false;
    private boolean isResizing = false;
    private View resizeOverlay;

    private long lastClickTime = 0;
    private WebView lastClickedWebView;

    private float savedLeftWeight = 0.5f;
    private float savedRightWeight = 0.5f;

    private View rootView;
    private int statusBarInset;
    private int navigationBarInset;
    private int imeInset;

    private GestureDetector searchSwipeDetector;
    private boolean isNtp = false;
    private boolean isTopBarHidden = false;
    private boolean desktopModeEnabled = false;
    // Ignore WebView scroll changes caused by page load, focus, scripts, or
    // the DuckDuckGo search-box floor. Only direct touch scrolling moves chrome.
    private boolean webViewTouchActive = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentInstance = this;

        // The resize mode is declared in the manifest; setting it here as well
        // used the deprecated SOFT_INPUT_ADJUST_RESIZE constant for no gain.
        setContentView(R.layout.activity_search);

        bindViews();
        desktopModeEnabled = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_DESKTOP_MODE, false);
        applyThemeColors();
        SystemUi.showBars(this);
        applyWindowInsets();

        mainWebView = WebViewHolder.create(this, this);
        WebViewHolder.applyTheme(mainWebView, isNightMode());
        attachWebView(leftContainer, mainWebView);
        activeWebView = mainWebView;
        setupWebViewTouchListener(mainWebView);
        if (!handleIncomingUrl(getIntent())) loadHomePage();

        setupSearch();
        setupSplitControls();
        setupBackHandling();

    }

    private void bindViews() {
        rootView = findViewById(R.id.root_layout);
        searchInput = findViewById(R.id.search_input);
        searchContainer = findViewById(R.id.searchContainer);
        topBar = findViewById(R.id.top_bar);
        progressBar = findViewById(R.id.progress_bar);
        webArea = findViewById(R.id.web_area);
        splitContainer = findViewById(R.id.web_split_container);
        leftContainer = findViewById(R.id.web_container_left);
        rightContainer = findViewById(R.id.web_container_right);
    }

    /**
     * The widget uses singleTop, so a tap while the app is already running
     * arrives here rather than in {@link #onCreate}.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        hideKeyboard();
        handleIncomingUrl(intent);
    }

    /**
     * Opens incoming HTTP(S) links in the existing WebView. This supports
     * Android ACTION_VIEW intents from other apps and subsequent links delivered
     * to this singleTop activity without resetting the current browsing session.
     */
    private boolean handleIncomingUrl(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return false;

        Uri uri = intent.getData();
        if (uri == null) return false;

        String scheme = uri.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return false;
        }

        if (activeWebView == null) return false;
        isNtp = false;
        activeWebView.loadUrl(uri.toString());
        return true;
    }

    /** Re-apply resource-backed chrome colors when Android switches day/night mode. */
    private void applyThemeColors() {
        int background = getResources().getColor(R.color.background, getTheme());
        int onTopBar = getResources().getColor(R.color.on_top_bar, getTheme());
        int hint = getResources().getColor(R.color.hint, getTheme());
        int accent = getResources().getColor(R.color.accent, getTheme());
        boolean night = isNightMode();

        if (rootView != null) rootView.setBackgroundColor(background);
        View pill = findViewById(R.id.top_bar);
        if (pill != null) {
            GradientDrawable pillBackground = new GradientDrawable();
            pillBackground.setShape(GradientDrawable.RECTANGLE);
            pillBackground.setColor(getResources().getColor(R.color.top_bar, getTheme()));
            pillBackground.setCornerRadius(dpToPx(32));
            pillBackground.setStroke(dpToPx(1), night ? 0x33FFFFFF : 0x1F000000);
            pill.setBackground(pillBackground);
        }
        ImageButton homeButton = findViewById(R.id.home_button);
        ImageButton closeButton = findViewById(R.id.toggle_split_button);
        ImageButton refreshButton = findViewById(R.id.refresh_button);
        if (homeButton != null) homeButton.setImageTintList(android.content.res.ColorStateList.valueOf(onTopBar));
        if (closeButton != null) closeButton.setImageTintList(android.content.res.ColorStateList.valueOf(onTopBar));
        if (refreshButton != null) refreshButton.setImageTintList(android.content.res.ColorStateList.valueOf(onTopBar));
        TextView menuButton = findViewById(R.id.page_menu_button);
        if (menuButton != null) menuButton.setTextColor(onTopBar);
        if (searchInput != null) {
            searchInput.setTextColor(onTopBar);
            searchInput.setHintTextColor(hint);
        }
        if (progressBar != null) progressBar.setProgressTintList(
                android.content.res.ColorStateList.valueOf(accent));
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        androidx.core.view.WindowInsetsControllerCompat bars =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!night);
        bars.setAppearanceLightNavigationBars(!night);
    }

    // ------------------- SEARCH -------------------

    private void setupSearch() {
        ImageButton homeButton = findViewById(R.id.home_button);

        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            // Without this guard the listener also fires for
            // IME_ACTION_UNSPECIFIED and for both the down and up of a
            // hardware Enter, running the search two or three times.
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                performSearch();
                return true;
            }
            return false;
        });

        homeButton.setOnClickListener(v -> {
            searchInput.setText("");
            hideKeyboard();
            loadHomePage();
        });
        homeButton.setOnLongClickListener(v -> {
            hideKeyboard();
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });

        ImageButton refreshButton = findViewById(R.id.refresh_button);
        refreshButton.setOnClickListener(v -> {
            hideKeyboard();
            if (activeWebView != null) activeWebView.reload();
        });

        TextView menuButton = findViewById(R.id.page_menu_button);
        menuButton.setOnClickListener(v -> {
            hideKeyboard();
            showPageMenu(menuButton);
        });

        setupSearchBarSwipe();
    }

    private void showPageMenu(View anchor) {
        if (activeWebView == null) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Share page").setOnMenuItemClickListener(item -> {
            shareText(activeWebView.getUrl(), "Share page");
            return true;
        });
        menu.getMenu().add("Copy page link").setOnMenuItemClickListener(item -> {
            copyText(activeWebView.getUrl(), "Page link copied");
            return true;
        });
        menu.getMenu().add("Open in browser").setOnMenuItemClickListener(item -> {
            openInExternalBrowser(activeWebView.getUrl());
            return true;
        });
        menu.getMenu().add("Find in page").setOnMenuItemClickListener(item -> {
            showFindDialog();
            return true;
        });
        menu.getMenu().add("Reload").setOnMenuItemClickListener(item -> {
            activeWebView.reload();
            return true;
        });
        menu.show();
    }

    private void showFindDialog() {
        if (activeWebView == null) return;
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("Find on this page");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Find in page")
                .setView(query)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                    if (activeWebView != null) activeWebView.clearMatches();
                })
                .setPositiveButton("Find", (dialog, which) -> {
                    String text = query.getText().toString().trim();
                    if (!text.isEmpty() && activeWebView != null) {
                        activeWebView.findAllAsync(text);
                    }
                })
                .show();
    }

    private void showLinkMenu(WebView webView, String url) {
        PopupMenu menu = new PopupMenu(this, webView);
        menu.getMenu().add("Open link").setOnMenuItemClickListener(item -> {
            webView.loadUrl(url);
            return true;
        });
        menu.getMenu().add("Open in browser").setOnMenuItemClickListener(item -> {
            openInExternalBrowser(url);
            return true;
        });
        menu.getMenu().add("Copy link address").setOnMenuItemClickListener(item -> {
            copyText(url, "Link copied");
            return true;
        });
        menu.getMenu().add("Share link").setOnMenuItemClickListener(item -> {
            shareText(url, "Share link");
            return true;
        });
        menu.show();
    }

    private void copyText(String value, String message) {
        if (value == null || value.trim().isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("URL", value));
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareText(String value, String chooserTitle) {
        if (value == null || value.trim().isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, value);
        startActivity(Intent.createChooser(intent, chooserTitle));
    }

    private void openInExternalBrowser(String url) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadHomePage() {
        if (activeWebView == null) return;
        loadNtp();
    }

    private void loadNtp() {
        if (activeWebView == null) return;
        isNtp = true;
        String background = isNightMode() ? "#000000" : "#FFFFFF";
        String foreground = isNightMode() ? "#FFFFFF" : "#000000";
        String html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<meta name='color-scheme' content='light dark'><style>"
                + "html,body{margin:0;width:100%;height:100%;background:" + background + ";color:" + foreground + ";}"
                + "body{display:flex;align-items:center;justify-content:center;font-family:Roboto,'Arial',sans-serif;}"
                + "main{font-size:24px;font-weight:500;letter-spacing:-.4px;}</style></head>"
                + "<body><main>Simple Browser</main></body></html>";
        searchInput.setText("");
        activeWebView.loadDataWithBaseURL(NTP_BASE_URL, html, "text/html", "UTF-8", null);
    }

    private boolean isNightMode() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    /**
     * Move the address pill in lockstep with page scrolling. No delayed
     * animation or fading: the pill remains fully opaque and follows the
     * user's finger until it is completely outside the viewport.
     */
    private void moveTopBarWithScroll(int deltaY) {
        if (topBar == null || imeInset > 0 || isResizing || deltaY == 0) return;
        float limit = Math.max(topBar.getHeight(), dpToPx(64)) + dpToPx(24);
        float next = Math.max(0f, Math.min(limit, topBar.getTranslationY() + deltaY));
        topBar.setTranslationY(next);
        isTopBarHidden = next >= limit;
    }

    private void showTopBarOnScroll() {
        if (topBar == null) return;
        isTopBarHidden = false;
        topBar.setVisibility(View.VISIBLE);
        topBar.setAlpha(1f);
        topBar.setTranslationY(0f);
    }

    /** A left-to-right swipe across the search bar triggers Back. */
    @SuppressLint("ClickableViewAccessibility")
    private void setupSearchBarSwipe() {
        final int minDistance = dpToPx(64);
        final int minVelocity = dpToPx(200);

        searchSwipeDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                // Left-to-right, clearly horizontal, and fast enough.
                if (dx > minDistance && Math.abs(dx) > Math.abs(dy) * 2
                        && Math.abs(velocityX) > minVelocity) {
                    goBackOrUnwind();
                    return true;
                }
                return false;
            }
        });

        // Returning false for everything except a detected fling keeps normal
        // tap-to-edit behaviour on the input intact.
        View.OnTouchListener swipeListener = (v, event) -> searchSwipeDetector.onTouchEvent(event);
        searchInput.setOnTouchListener(swipeListener);
        searchContainer.setOnTouchListener(swipeListener);
    }

    private void performSearch() {
        String input = searchInput.getText().toString().trim();
        hideKeyboard();
        if (input.isEmpty() || activeWebView == null) return;

        String url = UrlUtil.normalizeToUrl(input);
        if (url == null) {
            // Uri.encode, not a manual space swap: a query containing &, #, + or
            // % used to produce a broken or truncated URL.
            url = buildSearchUrl(input);
        }
        activeWebView.loadUrl(url);
    }

    private String buildSearchUrl(String query) {
        String encoded = Uri.encode(query);
        String engine = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .getString(SettingsActivity.KEY_SEARCH_ENGINE, "duckduckgo");
        switch (engine) {
            case "google":
                return "https://www.google.com/search?q=" + encoded;
            case "bing":
                return "https://www.bing.com/search?q=" + encoded;
            case "brave":
                return "https://search.brave.com/search?q=" + encoded;
            case "startpage":
                return "https://www.startpage.com/sp/search?query=" + encoded;
            case "duckduckgo":
            default:
                return "https://duckduckgo.com/?q=" + encoded + "&kp=-2&ka=-1";
        }
    }

    // The address field remains visible; tapping it opens the keyboard.

    // ------------------- KEYBOARD HANDLING -------------------

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        View view = getCurrentFocus();
        if (view instanceof EditText && ev.getAction() == MotionEvent.ACTION_DOWN) {
            int[] coords = new int[2];
            view.getLocationOnScreen(coords);
            Rect bounds = new Rect(coords[0], coords[1],
                    coords[0] + view.getWidth(), coords[1] + view.getHeight());
            if (!bounds.contains((int) ev.getRawX(), (int) ev.getRawY())) {
                hideKeyboard();
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (imm != null && focus != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    /** Apply status, navigation and keyboard insets explicitly in edge-to-edge mode. */
    private void applyWindowInsets() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(rootView, (view, insets) -> {
            androidx.core.graphics.Insets status = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.statusBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets navigation = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.navigationBars());
            androidx.core.graphics.Insets ime = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.ime());
            statusBarInset = status.top;
            navigationBarInset = navigation.bottom;
            imeInset = ime.bottom;
            rootView.setPadding(status.left, statusBarInset, status.right,
                    Math.max(navigationBarInset, imeInset));
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(rootView);
    }

    // ------------------- SPLIT WEBVIEW HANDLING -------------------

    private void setupSplitControls() {
        ImageButton toggleSplitButton = findViewById(R.id.toggle_split_button);

        toggleSplitButton.setOnClickListener(v -> {
            hideKeyboard();
            finishAndRemoveTask();
        });
        toggleSplitButton.setOnLongClickListener(null);
    }

    private void toggleSplit() {
        if (isSplit) closeSplit();
        else openSplit();
    }

    private void openSplit() {
        ensureSecondaryWebView();

        attachWebView(rightContainer, secondaryWebView);
        rightContainer.setVisibility(View.VISIBLE);
        secondaryWebView.onResume();
        isSplit = true;

        adjustSplitLayoutWithSavedWeights(getResources().getConfiguration().orientation);

        // Keep focus on the window the user was already using. Previously the
        // split stole focus to the new pane, so hardware Back drove the second
        // window's history and only reached the main window once the split was
        // closed. Tapping a pane (or long-press) still switches focus.
        activeWebView = mainWebView;
        lastClickedWebView = mainWebView;
        refreshOmnibox();
    }

    private void closeSplit() {
        LinearLayout.LayoutParams lpLeft = (LinearLayout.LayoutParams) leftContainer.getLayoutParams();
        LinearLayout.LayoutParams lpRight = (LinearLayout.LayoutParams) rightContainer.getLayoutParams();
        savedLeftWeight = lpLeft.weight;
        savedRightWeight = lpRight.weight;

        exitResizeMode();
        rightContainer.removeAllViews();
        rightContainer.setVisibility(View.GONE);

        // Detaching alone does not stop timers or media: without onPause the
        // hidden pane keeps playing audio.
        if (secondaryWebView != null) secondaryWebView.onPause();

        isSplit = false;
        leftContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        splitContainer.setOrientation(LinearLayout.HORIZONTAL);
        activeWebView = mainWebView;
        lastClickedWebView = mainWebView;
        // The address bar was still showing the now-closed pane's URL.
        progressBar.setVisibility(View.GONE);
        refreshOmnibox();
    }

    /**
     * Single creation path. The long-press handler used to build its own
     * WebView unconditionally, overwriting and leaking any existing one.
     */
    private void ensureSecondaryWebView() {
        if (secondaryWebView != null) return;

        secondaryWebView = WebViewHolder.create(this, this);
        WebViewHolder.applyTheme(secondaryWebView, isNightMode());
        setupWebViewTouchListener(secondaryWebView);
        secondaryWebView.loadUrl(SECONDARY_HOME_URL);
        savedLeftWeight = 0.5f;
        savedRightWeight = 0.5f;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupWebViewTouchListener(WebView webView) {
        // WebView may otherwise suppress its own long-click callback on some devices.
        webView.setLongClickable(true);
        webView.setHapticFeedbackEnabled(true);
        webView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            // WebView also reports automatic scrolls (for example, DDG's
            // duplicate-search-box offset). Those must never move the pill.
            if (!webViewTouchActive) return;
            // DuckDuckGo results use a non-zero scroll floor to keep their
            // duplicate search box out of view. Treat that floor as the
            // visual top of the page, so pull-to-top gestures never hide chrome.
            int pageTop = v instanceof FloorWebView
                    ? ((FloorWebView) v).getScrollFloor() : 0;
            if (scrollY <= pageTop + dpToPx(2)) {
                showTopBarOnScroll();
            } else {
                // Positive delta scrolls down the document and moves the pill
                // out; negative delta brings it back by the same distance.
                moveTopBarWithScroll(scrollY - oldScrollY);
            }
        });
        webView.setOnLongClickListener(v -> {
            WebView.HitTestResult hit = webView.getHitTestResult();
            if (hit == null) return false;
            int type = hit.getType();
            String link = hit.getExtra();
            if (link == null || (type != WebView.HitTestResult.SRC_ANCHOR_TYPE
                    && type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                return false;
            }
            showLinkMenu(webView, link);
            return true;
        });
        webView.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE:
                    webViewTouchActive = true;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    webViewTouchActive = false;
                    break;
            }
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (activeWebView != webView) {
                    activeWebView = webView;
                    // Reflect the newly focused pane in the address bar and drop
                    // the other pane's stale progress.
                    updateOmnibox(webView, webView.getUrl());
                    progressBar.setVisibility(View.GONE);
                }
                long now = System.currentTimeMillis();
                if (lastClickedWebView == webView && now - lastClickTime < DOUBLE_TAP_MS) {
                    // Exiting is handled by the overlay's own double tap; while
                    // resizing the overlay swallows these events anyway.
                    if (isSplit && !isResizing) enterResizeMode();
                    lastClickTime = 0;
                } else {
                    lastClickTime = now;
                    lastClickedWebView = webView;
                }
            }
            return false;
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void enterResizeMode() {
        if (!isSplit || resizeOverlay != null) return;

        resizeOverlay = new View(this);
        // Added to web_area, not root_layout, so the top bar and search field
        // stay usable while resizing.
        webArea.addView(resizeOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        resizeOverlay.setBackgroundColor(0x22FFFFFF);
        resizeOverlay.setOnTouchListener(resizeTouchListener);
        isResizing = true;
    }

    private void exitResizeMode() {
        if (resizeOverlay != null) {
            webArea.removeView(resizeOverlay);
            resizeOverlay = null;
        }
        isResizing = false;
    }

    private final View.OnTouchListener resizeTouchListener = new View.OnTouchListener() {
        private float startPos = 0f;
        private float startLeftWeight = 0f;
        private float startRightWeight = 0f;
        private long lastTapTime = 0;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (!isSplit) return false;

            int orientation = getResources().getConfiguration().orientation;
            boolean horizontal = orientation == Configuration.ORIENTATION_LANDSCAPE;
            LinearLayout.LayoutParams lpLeft = (LinearLayout.LayoutParams) leftContainer.getLayoutParams();
            LinearLayout.LayoutParams lpRight = (LinearLayout.LayoutParams) rightContainer.getLayoutParams();

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    long now = System.currentTimeMillis();
                    if (now - lastTapTime < DOUBLE_TAP_MS) {
                        exitResizeMode();
                        return true;
                    }
                    lastTapTime = now;

                    startPos = horizontal ? event.getX() : event.getY();
                    startLeftWeight = lpLeft.weight;
                    startRightWeight = lpRight.weight;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float currentPos = horizontal ? event.getX() : event.getY();
                    float delta = currentPos - startPos;
                    float total = horizontal ? splitContainer.getWidth() : splitContainer.getHeight();
                    if (total <= 0) return true;

                    float leftFrac = startLeftWeight / (startLeftWeight + startRightWeight)
                            + delta / total;
                    leftFrac = Math.max(MIN_PANE_FRACTION, Math.min(1 - MIN_PANE_FRACTION, leftFrac));
                    lpLeft.weight = leftFrac;
                    lpRight.weight = 1 - leftFrac;
                    leftContainer.setLayoutParams(lpLeft);
                    rightContainer.setLayoutParams(lpRight);
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return false;
        }
    };

    private void adjustSplitLayoutWithSavedWeights(int orientation) {
        if (!isSplit) return;

        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            splitContainer.setOrientation(LinearLayout.HORIZONTAL);
            leftContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, savedLeftWeight));
            rightContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, savedRightWeight));
        } else {
            splitContainer.setOrientation(LinearLayout.VERTICAL);
            leftContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, savedLeftWeight));
            rightContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, savedRightWeight));
        }
    }

    private void swapWebViews() {
        if (!isSplit || secondaryWebView == null) return;

        WebView temp = mainWebView;
        mainWebView = secondaryWebView;
        secondaryWebView = temp;

        leftContainer.removeAllViews();
        rightContainer.removeAllViews();

        attachWebView(leftContainer, mainWebView);
        attachWebView(rightContainer, secondaryWebView);

        // activeWebView and lastClickedWebView deliberately keep pointing at
        // the same page object, so focus follows the page to its new side
        // rather than jumping to the other pane.
    }

    private void attachWebView(ViewGroup container, WebView wv) {
        if (wv.getParent() != null) ((ViewGroup) wv.getParent()).removeView(wv);
        container.addView(wv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------- WEBVIEW HOST CALLBACKS -------------------

    @Override
    public void onProgress(WebView view, int progress) {
        if (view != activeWebView) return;              // ignore the background pane
        if (progress >= 100) {
            progressBar.setVisibility(View.GONE);
        } else {
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setProgress(progress);
        }
    }

    @Override
    public void onUrlChanged(WebView view, String url) {
        updateOmnibox(view, url);
        if (view == activeWebView) {
            isNtp = url != null && url.startsWith(NTP_BASE_URL);
        }
    }

    @Override
    public void onTitleChanged(WebView view, String title) {
    }

    @Override
    public void onPageLoaded(WebView view, String url) {
        if (view == activeWebView) updateStatusBarFromPage(view);
        if (!(view instanceof FloorWebView)) return;
        FloorWebView floorView = (FloorWebView) view;

        // Only actual results pages (those carrying a ?q=) get a floor; the
        // DuckDuckGo homepage and its settings pages are left untouched.
        if (UrlUtil.isDuckDuckGo(url) && UrlUtil.queryParam(url, "q") != null) {
            // Applied on every matching load rather than once per search: their
            // ?q= redirect means the first finished page is not the results
            // page, and a one-shot scroll was consumed by it.
            applyDuckDuckGoFloor(floorView, 0);
        } else {
            floorView.clearScrollFloor();
        }
    }

    /**
     * Measures the bottom of DuckDuckGo's search box and makes that the page's
     * effective top, so the type tabs (All / Images / Videos ...) and settings
     * gear stay visible while the duplicate search box is clamped away.
     * Retries briefly because results stream in, so the page is often still
     * short when the load first finishes.
     */
    private void applyDuckDuckGoFloor(FloorWebView view, int attempt) {
        // Target the search INPUT, not the whole header, so the floor sits
        // above the tabs row rather than below it.
        String js =
                "(function(){try{"
                        + "var el=document.querySelector('#searchbox_input,#search_form_input,input[name=\"q\"]');"
                        + "if(!el)return -1;"
                        + "var b=el.getBoundingClientRect().bottom+(window.scrollY||0)+6;"
                        + "return Math.round(b);"
                        + "}catch(e){return -1;}})();";

        view.evaluateJavascript(js, value -> {
            int cssPx = parseJsInt(value);
            // JavaScript reports CSS pixels; WebView scroll offsets use
            // device pixels at the current page scale. Using density alone
            // can overshoot the tabs and clip the first results heading.
            float cssToViewPx = getResources().getDisplayMetrics().density * view.getScale();

            if (cssPx > 20 && cssPx < 300) {
                int floorPx = Math.round(cssPx * cssToViewPx);
                if (view.hasRoomToScroll(floorPx)) {
                    view.setScrollFloor(floorPx);
                    return;
                }
            }

            if (attempt < 4) {
                view.postDelayed(() -> applyDuckDuckGoFloor(view, attempt + 1), 200);
            } else {
                // Measurement failed. Only fall back to the constant if the
                // page can actually scroll that far.
                int fallback = dpToPx(DDG_SEARCHBOX_SKIP_DP);
                if (view.hasRoomToScroll(fallback)) view.setScrollFloor(fallback);
                else view.clearScrollFloor();
            }
        });
    }

    private void updateStatusBarFromPage(WebView view) {
        String script = "(function(){try{"
                + "var m=document.querySelector('meta[name=theme-color]');"
                + "var c=m&&m.content?m.content:getComputedStyle(document.body).backgroundColor;"
                + "if(!c||c==='rgba(0, 0, 0, 0)')c=getComputedStyle(document.documentElement).backgroundColor;"
                + "if(/^#[0-9a-f]{6}$/i.test(c))return c;"
                + "var a=c.match(/\\d+/g);"
                + "if(!a||a.length<3)return '';"
                + "return '#'+a.slice(0,3).map(function(v){return ('0'+parseInt(v,10).toString(16)).slice(-2);}).join('');"
                + "}catch(e){return '';}})();";
        view.evaluateJavascript(script, value -> {
            if (view != activeWebView || value == null) return;
            String color = value.replace("\\", "").replace("\"", "").trim();
            if (!color.matches("#[0-9a-fA-F]{6}")) return;
            try {
                int parsed = android.graphics.Color.parseColor(color);
                getWindow().setStatusBarColor(parsed);
                double luminance = (0.299 * android.graphics.Color.red(parsed)
                        + 0.587 * android.graphics.Color.green(parsed)
                        + 0.114 * android.graphics.Color.blue(parsed));
                androidx.core.view.WindowInsetsControllerCompat bars =
                        androidx.core.view.WindowCompat.getInsetsController(
                                getWindow(), getWindow().getDecorView());
                bars.setAppearanceLightStatusBars(luminance > 150);
            } catch (IllegalArgumentException ignored) {
                // Keep the theme-derived status bar color if the page value is invalid.
            }
        });
    }

    private static int parseJsInt(String value) {
        try {
            return Integer.parseInt(value == null ? "" : value.replace("\"", "").trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public boolean onFileChooser(ValueCallback<Uri[]> callback,
                                 WebChromeClient.FileChooserParams params) {
        // Cancel a previous, still-pending chooser before starting a new one.
        if (pendingFileCallback != null) pendingFileCallback.onReceiveValue(null);
        pendingFileCallback = callback;
        try {
            fileChooserLauncher.launch(params.createIntent());
            return true;
        } catch (Exception e) {
            pendingFileCallback = null;
            return false;
        }
    }

    /** Shows the page URL (or a DuckDuckGo query) unless the user is typing. */
    private void updateOmnibox(WebView view, String url) {
        if (view != activeWebView) return;
        isNtp = url != null && url.startsWith(NTP_BASE_URL);
        if (!searchInput.hasFocus()) {
            searchInput.setText(isNtp ? "" : UrlUtil.displayTextForUrl(url));
        }
    }

    /** Refreshes the address bar to reflect the current active view. */
    private void refreshOmnibox() {
        if (activeWebView != null) updateOmnibox(activeWebView, activeWebView.getUrl());
    }

    // ------------------- NAVIGATION -------------------

    private void setupBackHandling() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                goBackOrUnwind();
            }
        });
    }

    /** Shared by the system Back button and the search-bar swipe gesture. */
    private void goBackOrUnwind() {
        // Unwind UI state before touching history or leaving the app.
        if (isResizing) {
            exitResizeMode();
        } else if (searchInput.hasFocus()) {
            hideKeyboard();
        } else if (activeWebView != null && activeWebView.canGoBack()) {
            activeWebView.goBack();
        } else if (isSplit) {
            closeSplit();
        } else {
            finish();
        }
    }

    // ------------------- LIFECYCLE -------------------

    @Override
    protected void onResume() {
        super.onResume();
        if (mainWebView != null) mainWebView.onResume();
        if (isSplit && secondaryWebView != null) secondaryWebView.onResume();
        boolean desktopNow = getSharedPreferences(SettingsActivity.PREFS_NAME, MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_DESKTOP_MODE, false);
        if (desktopNow != desktopModeEnabled) {
            desktopModeEnabled = desktopNow;
            applyDesktopModeToOpenPages(mainWebView);
            applyDesktopModeToOpenPages(secondaryWebView);
        }
        showTopBarOnScroll();
    }

    private void applyDesktopModeToOpenPages(WebView webView) {
        if (webView == null) return;
        WebViewHolder.applyDesktopMode(webView, desktopModeEnabled);
        String url = webView.getUrl();
        if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
            webView.reload();
        }
    }

    @Override
    protected void onPause() {
        // Without these the WebViews keep running timers and playing media
        // after the app is backgrounded.
        if (mainWebView != null) mainWebView.onPause();
        if (secondaryWebView != null) secondaryWebView.onPause();
        super.onPause();
    }

    /** Clears the in-memory navigation stacks for every open pane. WebView does not persist these across app launches. */
    static boolean clearBrowsingHistory() {
        SearchActivity activity = currentInstance;
        if (activity == null) return false;
        boolean hadHistory = (activity.mainWebView != null && activity.mainWebView.canGoBack())
                || (activity.secondaryWebView != null && activity.secondaryWebView.canGoBack());
        if (activity.mainWebView != null) activity.mainWebView.clearHistory();
        if (activity.secondaryWebView != null) activity.secondaryWebView.clearHistory();
        return hadHistory;
    }

    @Override
    protected void onDestroy() {
        if (currentInstance == this) currentInstance = null;
        destroyWebView(mainWebView);
        destroyWebView(secondaryWebView);
        mainWebView = null;
        secondaryWebView = null;
        activeWebView = null;
        lastClickedWebView = null;
        super.onDestroy();
    }

    private void destroyWebView(WebView wv) {
        if (wv == null) return;
        if (wv.getParent() != null) ((ViewGroup) wv.getParent()).removeView(wv);
        wv.stopLoading();
        wv.setWebChromeClient(null);
        wv.destroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyThemeColors();
        if (mainWebView != null) WebViewHolder.applyTheme(mainWebView, isNightMode());
        if (secondaryWebView != null) WebViewHolder.applyTheme(secondaryWebView, isNightMode());
        adjustSplitLayoutWithSavedWeights(newConfig.orientation);
        SystemUi.showBars(this);
        if (isNtp) loadNtp();
    }

    /**
     * Immersive mode has to be reasserted here. Previously it was only applied
     * in onCreate and on rotation, so the system bars came back for good after
     * the keyboard, a dialog, or an app switch.
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) SystemUi.showBars(this);
    }
}
