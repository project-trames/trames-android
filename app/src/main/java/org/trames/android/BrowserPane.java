// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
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

    private final View forward, bookmark, home, more;
    private final Runnable toggleOrientation;

    View previewContent() {
        return web.getVisibility() == VISIBLE ? web : start;
    }

    private static final String DEFAULTS =
            "[\"http://127.0.0.1:3000\",\"http://127.0.0.1:5173\",\"http://127.0.0.1:8000\",\"http://127.0.0.1:8080\",\"http://172.17.0.2:80\"]";

    BrowserPane(Activity activity, Ui.Palette palette, Runnable toggleOrientation) {
        super(activity);
        this.activity = activity;
        this.toggleOrientation = toggleOrientation;
        this.palette = palette;
        start = new ScrollView(activity);
        sections =
                new LinearLayout(activity) {
                    @Override
                    protected void onMeasure(int width, int height) {
                        int inset =
                                Math.max(
                                        Ui.dp(activity, 16),
                                        (MeasureSpec.getSize(width) - Ui.dp(activity, 660)) / 2);
                        setPadding(inset, getPaddingTop(), inset, getPaddingBottom());
                        super.onMeasure(width, height);
                    }
                };
        sections.setOrientation(VERTICAL);
        Ui.pad(sections, 16);
        start.addView(sections);
        setOrientation(VERTICAL);
        setBackgroundColor(palette.background);
        LinearLayout bar = Ui.row(activity);
        bar.setPadding(
                Ui.dp(activity, 6), Ui.dp(activity, 6), Ui.dp(activity, 6), Ui.dp(activity, 6));
        web = new WebView(activity);
        bar.addView(
                Ui.iconButton(
                        activity,
                        "back",
                        Ui.t("后退", "Back"),
                        palette,
                        () -> {
                            if (web.canGoBack()) web.goBack();
                        }));
        forward =
                Ui.iconButton(
                        activity,
                        "forward",
                        Ui.t("前进", "Forward"),
                        palette,
                        () -> {
                            if (web.canGoForward()) web.goForward();
                        });
        bar.addView(forward);
        address = new EditText(activity);
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setTextColor(palette.text);
        address.setHintTextColor(palette.muted);
        address.setHint(Ui.t("输入网址", "Enter URL"));
        address.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setSelectAllOnFocus(true);
        address.setPadding(Ui.dp(activity, 12), 0, Ui.dp(activity, 12), 0);
        address.setBackground(Ui.shape(activity, palette.card, palette.line, 8));
        bar.addView(address, new LayoutParams(0, Ui.dp(activity, 42), 1));
        bar.addView(
                Ui.iconButton(activity, "reload", Ui.t("重新加载", "Reload"), palette, web::reload));
        bookmark =
                Ui.iconButton(
                        activity,
                        "bookmark",
                        Ui.t("添加书签", "Add bookmark"),
                        palette,
                        () -> editBookmark(-1, current));
        home =
                Ui.iconButton(
                        activity,
                        "home",
                        Ui.t("起始页", "Start page"),
                        palette,
                        () -> web.loadUrl("about:blank"));
        more =
                Ui.iconButton(
                        activity,
                        "more",
                        Ui.t("更多浏览器操作", "More browser actions"),
                        palette,
                        this::showBrowserMenu);
        bar.addView(bookmark);
        bar.addView(home);
        bar.addView(more);
        addView(bar);
        WebSettings settings = web.getSettings();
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
        renderStart();
        web.loadUrl("about:blank");
    }

    @Override
    protected void onMeasure(int width, int height) {
        boolean compact = MeasureSpec.getSize(width) < Ui.dp(activity, 520);
        for (View action : new View[] {forward, bookmark, home})
            action.setVisibility(compact ? GONE : VISIBLE);
        super.onMeasure(width, height);
    }

    private void showBrowserMenu() {
        PopupMenu menu = new PopupMenu(activity, more);
        if (forward.getVisibility() == GONE) {
            for (View action : new View[] {forward, bookmark, home}) {
                menu.getMenu()
                        .add(action.getContentDescription())
                        .setOnMenuItemClickListener(item -> action.performClick());
            }
        }
        boolean landscape =
                getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        menu.getMenu()
                .add(
                        landscape
                                ? Ui.t("竖屏浏览", "Browse in portrait")
                                : Ui.t("横屏浏览", "Browse in landscape"))
                .setOnMenuItemClickListener(
                        item -> {
                            toggleOrientation.run();
                            return true;
                        });
        menu.show();
    }

    private void renderStart() {
        sections.removeAllViews();
        sections.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView heading = Ui.text(activity, Ui.t("内置网页预览", "Web preview"), 24, palette.text);
        Ui.pad(heading, 16);
        sections.addView(heading, new LayoutParams(-2, -2));
        LinearLayout content = Ui.column(activity);
        sections.addView(content, new LayoutParams(-1, -2));
        LinearLayout ports =
                section(
                        content,
                        Ui.t("正在监听的端口", "Listening ports"),
                        Ui.t("刷新", "Refresh"),
                        this::renderStart);
        ((TramesApplication) activity.getApplication())
                .workspace.perform(
                        () -> {
                            org.json.JSONArray found =
                                    NativeBridge.request("ports").getJSONArray("ports");
                            activity.runOnUiThread(
                                    () -> {
                                        if (found.length() == 0)
                                            ports.addView(
                                                    Ui.text(
                                                            activity,
                                                            Ui.t(
                                                                    "当前没有监听中的本地端口",
                                                                    "No local ports are listening"),
                                                            14,
                                                            palette.muted));
                                        for (int n = 0; n < found.length(); n++) {
                                            String url = "http://127.0.0.1:" + found.optInt(n);
                                            ports.addView(
                                                    Ui.button(
                                                            activity,
                                                            url,
                                                            palette,
                                                            false,
                                                            () -> navigate(url)));
                                        }
                                    });
                        });
        LinearLayout favorites =
                section(content, Ui.t("收藏地址", "Bookmarks"), "+", () -> editBookmark(-1, ""));
        try {
            bookmarks =
                    new org.json.JSONArray(
                            activity.getSharedPreferences("browser", 0)
                                    .getString("bookmarks", DEFAULTS));
        } catch (org.json.JSONException e) {
            bookmarks = new org.json.JSONArray();
        }
        LinearLayout row = null;
        for (int i = 0; i < bookmarks.length(); i++) {
            if (i % 2 == 0) {
                row = Ui.row(activity);
                favorites.addView(row);
            }
            final int index = i;
            String url = bookmarks.optString(i);
            TextView link =
                    Ui.button(
                            activity,
                            url.replaceFirst("^https?://", ""),
                            palette,
                            false,
                            () -> navigate(url));
            link.setSingleLine(true);
            link.setEllipsize(android.text.TextUtils.TruncateAt.END);
            link.setOnLongClickListener(
                    v -> {
                        editBookmark(index, url);
                        return true;
                    });
            LayoutParams lp = new LayoutParams(0, -2, 1);
            lp.setMargins(
                    Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3));
            link.setPadding(Ui.dp(activity, 6), 0, Ui.dp(activity, 6), 0);
            row.addView(link, lp);
            if (i == bookmarks.length() - 1 && i % 2 == 0)
                row.addView(new View(activity), new LayoutParams(0, 1, 1));
        }
    }

    private LinearLayout section(LinearLayout parent, String label, String action, Runnable click) {
        LinearLayout card = Ui.column(activity);
        Ui.pad(card, 14);
        card.setBackground(Ui.shape(activity, palette.card, palette.line, 12));
        LayoutParams lp = new LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(activity, 14);
        parent.addView(card, lp);
        LinearLayout head = Ui.row(activity);
        head.addView(Ui.text(activity, label, 16, palette.text), new LayoutParams(0, -2, 1));
        head.addView(Ui.button(activity, action, palette, false, click));
        LayoutParams header = new LayoutParams(-1, -2);
        header.bottomMargin = Ui.dp(activity, 8);
        card.addView(head, header);
        return card;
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
    }

    void navigate(String raw) {
        String url = raw.trim();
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
