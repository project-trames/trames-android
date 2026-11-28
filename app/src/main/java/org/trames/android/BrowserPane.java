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

    BrowserPane(Activity activity, Ui.Palette palette) {
        super(activity);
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
        bar.addView(
                Ui.iconButton(
                        activity,
                        "forward",
                        Ui.t("前进", "Forward"),
                        palette,
                        () -> {
                            if (web.canGoForward()) web.goForward();
                        }));
        address = new EditText(activity);
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setTextColor(palette.text);
        address.setHintTextColor(palette.muted);
        address.setHint(Ui.t("输入网址，或打开本地服务", "Enter a URL or local service"));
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
        web.loadUrl("about:blank");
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
