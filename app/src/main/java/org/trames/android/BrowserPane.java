// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.webkit.*;
import android.widget.*;

@SuppressLint("SetJavaScriptEnabled")
final class BrowserPane extends LinearLayout {
    final WebView web;
    final EditText address;
    private final Activity activity;
    private final Ui.Palette palette;
    private final ScrollView start;
    private final LinearLayout sections;
    private org.json.JSONArray bookmarks;
    private String current = "";

    private final LinearLayout bar, navigation;
    private final View back, forward, bookmark, mode, reload;
    private final String mobileAgent;
    private boolean desktop, compact, editing;

    View previewContent() {
        return web.getVisibility() == VISIBLE ? web : start;
    }

    private static final String DEFAULTS =
            "[\"http://127.0.0.1:3000\",\"http://127.0.0.1:5173\",\"http://127.0.0.1:8000\",\"http://127.0.0.1:8080\",\"http://172.17.0.2:80\"]";

    BrowserPane(Activity activity, Ui.Palette palette) {
        super(activity);
        this.activity = activity;
        setFocusableInTouchMode(true);
        this.palette = palette;
        start = new ScrollView(activity);
        sections =
                new LinearLayout(activity) {
                    @Override
                    protected void onMeasure(int width, int height) {
                        int inset =
                                Math.max(
                                        Ui.dp(activity, 16),
                                        (MeasureSpec.getSize(width) - Ui.dp(activity, 640)) / 2);
                        setPadding(inset, getPaddingTop(), inset, getPaddingBottom());
                        super.onMeasure(width, height);
                    }
                };
        sections.setOrientation(VERTICAL);
        Ui.pad(sections, 16);
        start.addView(sections);
        setOrientation(VERTICAL);
        setBackgroundColor(palette.background);
        bar = Ui.row(activity);
        navigation = Ui.row(activity);
        bar.setBackgroundColor(palette.panel);
        navigation.setBackgroundColor(palette.panel);
        bar.setPadding(
                Ui.dp(activity, 6), Ui.dp(activity, 6), Ui.dp(activity, 6), Ui.dp(activity, 6));
        web =
                new WebView(activity) {
                    @Override
                    public boolean dispatchTouchEvent(MotionEvent event) {
                        // Canvas editors may handle a tap without focusing an HTML
                        // input. Route keys to this pane before Chromium handles it.
                        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !hasFocus()) {
                            requestFocus();
                        }
                        return super.dispatchTouchEvent(event);
                    }
                };
        web.setFocusableInTouchMode(true);
        back = action("back", Ui.t("后退", "Back"), web::goBack);
        forward = action("forward", Ui.t("前进", "Forward"), web::goForward);
        bookmark = action("bookmark", Ui.t("收藏当前网页", "Bookmark page"), this::toggleBookmark);
        mode =
                action(
                        "desktop",
                        Ui.t("请求桌面版网页", "Request desktop site"),
                        () -> applySiteMode(!desktop));
        navigation.addView(back);
        navigation.addView(forward);
        navigation.addView(
                action("home", Ui.t("起始页", "Start page"), () -> web.loadUrl("about:blank")));
        navigation.addView(bookmark);
        navigation.addView(mode);
        bar.addView(navigation);
        LinearLayout field = Ui.row(activity);
        field.setPadding(Ui.dp(activity, 8), 0, Ui.dp(activity, 2), 0);
        field.setBackground(Ui.shape(activity, palette.card, 0, 10));
        field.addView(
                new Ui.Icon(activity, "browser", palette.muted),
                new LayoutParams(Ui.dp(activity, 32), Ui.dp(activity, 36)));
        address = new EditText(activity);
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setTextColor(palette.text);
        address.setHintTextColor(palette.muted);
        address.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setSelectAllOnFocus(true);
        address.setTypeface(Typeface.MONOSPACE);
        address.setPadding(Ui.dp(activity, 4), 0, 0, 0);
        address.setBackgroundColor(Color.TRANSPARENT);
        address.setHint(Ui.t("输入网址或端口", "Enter URL or port"));
        field.addView(address, new LayoutParams(0, Ui.dp(activity, 42), 1));
        reload = action("reload", Ui.t("刷新", "Reload"), web::reload);
        field.addView(reload);
        bar.addView(field, new LayoutParams(0, -2, 1));
        addView(bar);
        WebSettings settings = web.getSettings();
        mobileAgent = settings.getUserAgentString();
        applySiteMode(activity.getResources().getConfiguration().smallestScreenWidthDp >= 600);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportMultipleWindows(false);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        web.setWebViewClient(
                new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView view, WebResourceRequest request) {
                        String scheme = request.getUrl().getScheme();
                        return !("https".equals(scheme) || "http".equals(scheme));
                    }

                    @Override
                    public void onPageFinished(WebView v, String url) {
                        current = url.equals("about:blank") ? "" : url;
                        start.setVisibility(current.isEmpty() ? VISIBLE : GONE);
                        web.setVisibility(current.isEmpty() ? GONE : VISIBLE);
                        if (current.isEmpty()) renderStart();
                        syncControls();
                        if (!address.hasFocus())
                            address.setText(url.equals("about:blank") ? "" : url);
                    }
                });
        // This WebView never receives the terminal's JavaScript/JNI interface.
        addView(web, new LayoutParams(-1, 0, 1));
        address.setOnEditorActionListener(
                (v, action, event) -> {
                    if (action == EditorInfo.IME_ACTION_GO) {
                        navigate(address.getText().toString());
                        return true;
                    }
                    return false;
                });
        web.setBackgroundColor(Color.WHITE);
        addView(start, new LayoutParams(-1, 0, 1));
        web.setVisibility(GONE);
        syncControls();
        renderStart();
        web.loadUrl("about:blank");
    }

    @Override
    protected void onMeasure(int width, int height) {
        boolean narrow = MeasureSpec.getSize(width) < Ui.dp(activity, 600);
        if (compact != narrow) {
            compact = narrow;
            Ui.detach(navigation);
            for (int i = 0; i < navigation.getChildCount(); i++)
                navigation
                        .getChildAt(i)
                        .setLayoutParams(
                                new LayoutParams(
                                        compact ? 0 : Ui.dp(activity, 44),
                                        Ui.dp(activity, 44),
                                        compact ? 1 : 0));
            if (compact) addView(navigation, new LayoutParams(-1, -2));
            else bar.addView(navigation, 0, new LayoutParams(-2, -2));
        }
        WindowInsets insets = getRootWindowInsets();
        boolean typing =
                compact
                        && address.hasFocus()
                        && insets != null
                        && insets.isVisible(WindowInsets.Type.ime());
        navigation.setVisibility(typing ? GONE : VISIBLE);
        super.onMeasure(width, height);
    }

    private View action(String icon, String label, Runnable click) {
        return Ui.iconButton(activity, icon, label, palette, click);
    }

    private void applySiteMode(boolean enable) {
        desktop = enable;
        WebSettings settings = web.getSettings();
        // Preserve the installed engine version when requesting a desktop site.
        String agent =
                desktop
                        ? mobileAgent
                                .replaceFirst("\\([^)]*Android[^)]*\\)", "(X11; Linux x86_64)")
                                .replace(" Mobile ", " ")
                        : mobileAgent;
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(desktop);
        settings.setUserAgentString(agent);
        mode.setSelected(desktop);
        String label =
                desktop
                        ? Ui.t("请求移动版网页", "Request mobile site")
                        : Ui.t("请求桌面版网页", "Request desktop site");
        mode.setContentDescription(label);
        mode.setTooltipText(label);
        mode.setBackground(Ui.shape(activity, desktop ? palette.soft : Color.TRANSPARENT, 0, 9));
        if (!current.isEmpty()) web.reload();
    }

    private void toggleBookmark() {
        for (int i = 0; i < bookmarks.length(); i++) {
            if (current.equals(bookmarks.optString(i))) {
                bookmarks.remove(i);
                storeBookmarks();
                return;
            }
        }
        bookmarks.put(current);
        storeBookmarks();
    }

    private void syncControls() {
        back.setEnabled(web.canGoBack());
        forward.setEnabled(web.canGoForward());
        bookmark.setEnabled(!current.isEmpty());
        back.setAlpha(back.isEnabled() ? 1f : .35f);
        forward.setAlpha(forward.isEnabled() ? 1f : .35f);
        bookmark.setAlpha(bookmark.isEnabled() ? 1f : .35f);
        boolean saved = false;
        for (int i = 0; bookmarks != null && i < bookmarks.length(); i++)
            if (current.equals(bookmarks.optString(i))) saved = true;
        bookmark.setSelected(saved);
        bookmark.setContentDescription(
                saved ? Ui.t("取消收藏", "Remove bookmark") : Ui.t("收藏当前网页", "Bookmark page"));
        bookmark.setTooltipText(bookmark.getContentDescription());
        bookmark.setBackground(Ui.shape(activity, saved ? palette.soft : Color.TRANSPARENT, 0, 9));
        reload.setVisibility(current.isEmpty() ? GONE : VISIBLE);
    }

    private void renderStart() {
        sections.removeAllViews();
        sections.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout intro =
                new LinearLayout(activity) {
                    @Override
                    protected void onMeasure(int width, int height) {
                        boolean shortWindow = shortWidePane(width);
                        setOrientation(shortWindow ? HORIZONTAL : VERTICAL);
                        View globe = getChildAt(0);
                        int size = Ui.dp(activity, shortWindow ? 44 : 78);
                        globe.getLayoutParams().width = size;
                        globe.getLayoutParams().height = size;
                        super.onMeasure(width, height);
                    }
                };
        intro.setGravity(Gravity.CENTER);
        sections.addView(intro, new LayoutParams(-1, -2));
        intro.addView(new Ui.Icon(activity, "browser", palette.accent), new LayoutParams(-2, -2));
        TextView heading = Ui.text(activity, Ui.t("内置网页预览", "Web preview"), 23, palette.text);
        heading.setTypeface(null, Typeface.BOLD);
        intro.addView(heading, new LayoutParams(-2, -2));
        TextView hint =
                Ui.text(
                        activity,
                        Ui.t(
                                "输入网址或端口号，预览本地开发服务。",
                                "Enter a URL or port to preview a local service."),
                        14,
                        palette.muted);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 14));
        sections.addView(hint);

        LinearLayout groups =
                new LinearLayout(activity) {
                    @Override
                    protected void onMeasure(int width, int height) {
                        boolean sideBySide = shortWidePane(width);
                        setOrientation(sideBySide ? HORIZONTAL : VERTICAL);
                        setGravity(Gravity.TOP);
                        for (int i = 0; i < getChildCount(); i++) {
                            LayoutParams lp = (LayoutParams) getChildAt(i).getLayoutParams();
                            lp.width = sideBySide ? 0 : -1;
                            lp.weight = sideBySide ? 1 : 0;
                            getChildAt(i)
                                    .setPaddingRelative(
                                            sideBySide && i > 0 ? Ui.dp(activity, 18) : 0, 0, 0, 0);
                        }
                        super.onMeasure(width, height);
                    }
                };
        sections.addView(groups, new LayoutParams(-1, -2));
        LinearLayout listening = Ui.column(activity), favorites = Ui.column(activity);
        groups.addView(listening, new LayoutParams(-1, -2));
        groups.addView(favorites, new LayoutParams(-1, -2));
        LinearLayout portsHeader = sectionHeader(listening, Ui.t("正在监听的端口", "Listening ports"));
        portsHeader.addView(action("reload", Ui.t("刷新端口", "Refresh ports"), this::renderStart));
        TileGrid ports = new TileGrid();
        listening.addView(ports);
        ((TramesApplication) activity.getApplication())
                .workspace.perform(
                        () -> {
                            org.json.JSONArray found =
                                    NativeBridge.request("ports").getJSONArray("ports");
                            activity.runOnUiThread(
                                    () -> {
                                        if (found.length() == 0) {
                                            TextView empty =
                                                    Ui.text(
                                                            activity,
                                                            Ui.t(
                                                                    "在终端启动服务后，点刷新查看端口。",
                                                                    "Start a service in the"
                                                                            + " terminal, then"
                                                                            + " refresh."),
                                                            13,
                                                            palette.muted);
                                            empty.setBackground(
                                                    Ui.shape(activity, palette.panel, 0, 10));
                                            Ui.pad(empty, 13);
                                            ports.addView(empty);
                                        }
                                        for (int n = 0; n < found.length(); n++) {
                                            String url = "http://127.0.0.1:" + found.optInt(n);
                                            ports.addView(tile(url, false, () -> navigate(url)));
                                        }
                                    });
                        });

        LinearLayout header = sectionHeader(favorites, Ui.t("常用快捷地址", "Quick links"));
        header.addView(action("plus", Ui.t("添加快捷地址", "Add shortcut"), () -> editBookmark(-1, "")));
        TextView edit =
                Ui.text(
                        activity,
                        editing ? Ui.t("完成", "Done") : Ui.t("编辑", "Edit"),
                        14,
                        palette.accent);
        edit.setGravity(Gravity.CENTER);
        edit.setFocusable(true);
        edit.setOnClickListener(
                v -> {
                    editing = !editing;
                    renderStart();
                });
        header.addView(edit, new LayoutParams(-2, Ui.dp(activity, 44)));
        try {
            bookmarks =
                    new org.json.JSONArray(
                            activity.getSharedPreferences("browser", 0)
                                    .getString("bookmarks", DEFAULTS));
        } catch (org.json.JSONException e) {
            bookmarks = new org.json.JSONArray();
        }
        TileGrid links = new TileGrid();
        favorites.addView(links);
        for (int i = 0; i < bookmarks.length(); i++) {
            final int index = i;
            String url = bookmarks.optString(i);
            View link =
                    tile(
                            url,
                            editing,
                            () -> {
                                if (editing) editBookmark(index, url);
                                else navigate(url);
                            });
            link.setOnLongClickListener(
                    v -> {
                        editBookmark(index, url);
                        return true;
                    });
            links.addView(link);
        }
        if (bookmarks.length() == 0)
            links.addView(
                    Ui.text(
                            activity,
                            Ui.t("点 + 添加快捷地址。", "Use + to add a shortcut."),
                            13,
                            palette.muted));
    }

    private boolean shortWidePane(int widthSpec) {
        return MeasureSpec.getSize(widthSpec) >= Ui.dp(activity, 560)
                && getResources().getConfiguration().screenHeightDp < 520;
    }

    private LinearLayout sectionHeader(LinearLayout group, String label) {
        LinearLayout row = Ui.row(activity);
        TextView title = Ui.text(activity, label, 15, palette.text);
        title.setTypeface(null, Typeface.BOLD);
        row.addView(title, new LayoutParams(0, -2, 1));
        LayoutParams params = new LayoutParams(-1, -2);
        params.topMargin = Ui.dp(activity, 12);
        group.addView(row, params);
        return row;
    }

    private View tile(String url, boolean edit, Runnable click) {
        LinearLayout row = Ui.row(activity);
        row.setBackground(Ui.shape(activity, palette.panel, 0, 10));
        Ui.pad(row, 12);
        row.setMinimumHeight(Ui.dp(activity, 60));
        LinearLayout labels = Ui.column(activity);
        Uri uri = Uri.parse(url);
        String title = uri.getAuthority();
        if ("127.0.0.1".equals(uri.getHost())) title = title.replace("127.0.0.1", "localhost");
        TextView name = Ui.text(activity, title == null ? url : title, 15, palette.text);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView detail = Ui.text(activity, url, 12, palette.muted);
        detail.setTypeface(Typeface.MONOSPACE);
        for (TextView text : new TextView[] {name, detail}) {
            text.setSingleLine();
            text.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(text);
        }
        row.addView(labels, new LayoutParams(0, -2, 1));
        row.addView(
                new Ui.Icon(activity, edit ? "edit" : "external", palette.muted),
                new LayoutParams(Ui.dp(activity, 28), Ui.dp(activity, 32)));
        row.setFocusable(true);
        row.setOnClickListener(v -> click.run());
        return row;
    }

    // Match the iPad grid's 240 dp minimum tile width within the measured pane.
    private final class TileGrid extends ViewGroup {
        private int columns, tileWidth, tileHeight;
        private final int gap = Ui.dp(activity, 10);

        TileGrid() {
            super(activity);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            columns = getChildCount() > 1 && width >= 2 * Ui.dp(activity, 240) + gap ? 2 : 1;
            tileWidth = (width - gap * (columns - 1)) / columns;
            tileHeight = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                v.measure(
                        MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                tileHeight = Math.max(tileHeight, v.getMeasuredHeight());
            }
            int rows = (getChildCount() + columns - 1) / columns;
            setMeasuredDimension(width, rows * tileHeight + Math.max(0, rows - 1) * gap);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                int x = (i % columns) * (tileWidth + gap), y = (i / columns) * (tileHeight + gap);
                getChildAt(i).layout(x, y, x + tileWidth, y + tileHeight);
            }
        }
    }

    private void editBookmark(int index, String initial) {
        EditText url = new EditText(activity);
        url.setSingleLine();
        url.setHint("https://");
        url.setText(initial);
        android.app.AlertDialog.Builder dialog =
                new android.app.AlertDialog.Builder(activity)
                        .setTitle(Ui.t("收藏地址", "Bookmark"))
                        .setView(url)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(
                                android.R.string.ok,
                                (d, w) -> {
                                    String value = url.getText().toString().trim();
                                    if (value.isEmpty()) return;
                                    if (!value.contains("://")) value = "https://" + value;
                                    if (!value.startsWith("https://")
                                            && !value.startsWith("http://")) return;
                                    try {
                                        if (index < 0) bookmarks.put(value);
                                        else bookmarks.put(index, value);
                                    } catch (org.json.JSONException e) {
                                        return;
                                    }
                                    storeBookmarks();
                                });
        if (index >= 0)
            dialog.setNeutralButton(
                    Ui.t("删除", "Delete"),
                    (d, w) -> {
                        bookmarks.remove(index);
                        storeBookmarks();
                    });
        dialog.show();
    }

    private void storeBookmarks() {
        activity.getSharedPreferences("browser", 0)
                .edit()
                .putString("bookmarks", bookmarks.toString())
                .apply();
        if (current.isEmpty()) renderStart();
        syncControls();
    }

    void navigate(String raw) {
        String url = raw.trim();
        if (url.isEmpty()) return;
        if (url.matches(":?[0-9]{1,5}")) {
            int port = Integer.parseInt(url.replace(":", ""));
            if (port < 1 || port > 65535) return;
            url = "http://127.0.0.1:" + port;
        }
        if (!url.contains("://"))
            url =
                    (url.startsWith("localhost")
                                            || url.startsWith("127.0.0.1")
                                            || url.startsWith("[::1]")
                                    ? "http://"
                                    : "https://")
                            + url;
        String scheme = Uri.parse(url).getScheme();
        if (!"https".equals(scheme) && !"http".equals(scheme)) return;
        address.clearFocus();
        ((android.view.inputmethod.InputMethodManager)
                        getContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(address.getWindowToken(), 0);
        web.requestFocus();
        web.loadUrl(url);
    }

    void dispose() {
        web.destroy();
    }
}
