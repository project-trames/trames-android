// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;

import org.json.*;

import java.util.Arrays;

@SuppressLint("SetJavaScriptEnabled")
final class TerminalPane extends LinearLayout {
    final Workspace workspace;
    final Workspace.Tab tab;
    final WebView web;
    final Handler main = new Handler(Looper.getMainLooper());
    final byte[] output = new byte[65536];
    final TextView state;
    final TextView inputMode;
    boolean directInput;
    private final LinearLayout extendedPanel;
    private final ImageButton extendedToggle;
    private boolean restoreIme;
    private boolean imeWasVisible;

    TextView control;
    boolean ready, writing;
    volatile boolean disposed, ended;
    long lastStatus;
    final Runnable poll =
            new Runnable() {
                public void run() {
                    if (disposed) return;
                    if (ready && !writing) {
                        int count =
                                NativeBridge.terminalRead(tab.environment, tab.terminal, output);
                        if (count > 0) {
                            writing = true;
                            web.evaluateJavascript(
                                    "trames.write("
                                            + JSONObject.quote(
                                                    Base64.encodeToString(
                                                            Arrays.copyOf(output, count),
                                                            Base64.NO_WRAP))
                                            + ")",
                                    null);
                        }
                        if (SystemClock.uptimeMillis() - lastStatus > 1000) {
                            lastStatus = SystemClock.uptimeMillis();
                            status();
                        }
                    }
                    main.postDelayed(this, 32);
                }
            };

    TerminalPane(Activity activity, Workspace workspace, Workspace.Tab tab) {
        super(activity);
        this.workspace = workspace;
        this.tab = tab;
        setOrientation(VERTICAL);
        setBackgroundColor(Color.rgb(23, 27, 34));
        directInput =
                getContext().getSharedPreferences("appearance", 0).getBoolean("directInput", true);
        LinearLayout statusBar = Ui.row(activity);
        state =
                Ui.text(
                        activity,
                        Ui.t("正在连接终端…", "Connecting terminal…"),
                        12,
                        Color.rgb(163, 171, 185));
        state.setPadding(Ui.dp(activity, 14), 0, Ui.dp(activity, 14), 0);
        statusBar.addView(state, new LayoutParams(0, Ui.dp(activity, 32), 1));
        inputMode = Ui.text(activity, "", 12, Color.rgb(228, 155, 119));
        inputMode.setGravity(Gravity.CENTER);
        inputMode.setPadding(Ui.dp(activity, 12), 0, Ui.dp(activity, 12), 0);
        inputMode.setTag("terminal-input-mode");
        inputMode.setOnClickListener(
                v -> {
                    getContext()
                            .getSharedPreferences("appearance", 0)
                            .edit()
                            .putBoolean("directInput", !directInput)
                            .apply();
                    applyPreferences();
                    focusTerminal();
                });
        statusBar.addView(inputMode, new LayoutParams(-2, Ui.dp(activity, 32)));
        TextView keyboardToggle = Ui.text(activity, "⌨", 20, Color.rgb(228, 155, 119));
        keyboardToggle.setGravity(Gravity.CENTER);
        keyboardToggle.setContentDescription(Ui.t("切换软键盘", "Toggle software keyboard"));
        keyboardToggle.setOnClickListener(v -> toggleKeyboard());
        addView(statusBar);
        web =
                new WebView(activity) {
                    @Override
                    public InputConnection onCreateInputConnection(EditorInfo attributes) {
                        InputConnection connection = super.onCreateInputConnection(attributes);
                        // TYPE_NULL requests key events instead of IME composition, as
                        // used by character-oriented terminals. Text mode retains the
                        // WebView's original composition/Unicode input connection.
                        if (directInput) attributes.inputType = InputType.TYPE_NULL;
                        attributes.imeOptions |=
                                EditorInfo.IME_FLAG_NO_FULLSCREEN
                                        | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
                        return connection;
                    }
                };
        web.setBackgroundColor(Color.rgb(23, 27, 34));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setTextZoom(100);
        web.setWebViewClient(
                new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        return true;
                    }
                });
        web.addJavascriptInterface(
                new Object() {
                    @JavascriptInterface
                    public void ready() {
                        main.post(
                                () -> {
                                    ready = true;
                                    applyPreferences();
                                    if (isShown()) focusTerminal();
                                });
                    }

                    @JavascriptInterface
                    public int input(String base64) {
                        if (disposed || ended) return 0;
                        return NativeBridge.terminalInput(
                                tab.environment,
                                tab.terminal,
                                Base64.decode(base64, Base64.NO_WRAP));
                    }

                    @JavascriptInterface
                    public void resize(int rows, int columns) {
                        if (disposed || ended) return;
                        workspace.workers.execute(
                                () -> {
                                    if (disposed || ended) return;
                                    try {
                                        NativeBridge.request(
                                                "resize",
                                                "id",
                                                tab.environment,
                                                "terminal",
                                                tab.terminal,
                                                "rows",
                                                rows,
                                                "columns",
                                                columns);
                                    } catch (Exception failure) {
                                        if (!disposed && !ended) workspace.error(failure);
                                    }
                                });
                    }

                    @JavascriptInterface
                    public void drained() {
                        main.post(() -> writing = false);
                    }

                    @JavascriptInterface
                    public void controlReleased() {
                        main.post(
                                () -> {
                                    control.setSelected(false);
                                    control.setTextColor(Color.rgb(192, 199, 210));
                                });
                    }
                },
                "Android");
        addView(web, new LayoutParams(-1, 0, 1));
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout keys = Ui.row(activity);
        keys.setPadding(Ui.dp(activity, 5), 0, Ui.dp(activity, 5), 0);
        addKey(keys, "Esc", "\u001b");

        control =
                key(
                        keys,
                        "Ctrl",
                        () ->
                                web.evaluateJavascript(
                                        "trames.control()",
                                        v -> {
                                            control.setSelected("true".equals(v));
                                            control.setTextColor(
                                                    "true".equals(v)
                                                            ? Color.rgb(228, 155, 119)
                                                            : Color.rgb(192, 199, 210));
                                        }));
        addKey(keys, "⇥", "\t");
        for (String symbol : new String[] {"~", "|", "/", "-"}) addKey(keys, symbol, symbol);
        String[] functionCodes = {
            "OP", "OQ", "OR", "OS", "[15~", "[17~", "[18~", "[19~", "[20~", "[21~"
        };
        for (int i = 0; i < functionCodes.length; i++)
            addKey(keys, "F" + (i + 1), "\u001b" + functionCodes[i]);
        addKey(keys, "←", "\u001b[D");
        addKey(keys, "↓", "\u001b[B");
        addKey(keys, "↑", "\u001b[A");
        addKey(keys, "→", "\u001b[C");
        ImageButton mouse = toolbarIcon(keys, Ui.t("终端鼠标模式", "Terminal mouse mode"));
        mouse.setSelected(true);
        updateMouseIcon(mouse);
        mouse.setOnClickListener(
                v -> {
                    mouse.setSelected(!mouse.isSelected());
                    updateMouseIcon(mouse);
                    web.evaluateJavascript("trames.mouse(" + mouse.isSelected() + ")", null);
                });
        extendedToggle = toolbarIcon(keys, Ui.t("扩展功能键", "Extended keys"));
        extendedToggle.setImageResource(R.drawable.terminal_keyboard_expand);
        extendedToggle.setOnClickListener(v -> toggleExtended());
        scroll.addView(keys);
        LinearLayout row = Ui.row(activity);
        row.setTag("keyboard-accessory");
        scroll.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    int available = r - l - keys.getPaddingLeft() - keys.getPaddingRight();
                    int width =
                            Math.max(
                                    Ui.dp(activity, 44),
                                    available / keys.getChildCount() - 2 * Ui.dp(activity, 3));
                    for (int i = 0; i < keys.getChildCount(); i++) {
                        View k = keys.getChildAt(i);
                        LayoutParams params = (LayoutParams) k.getLayoutParams();
                        if (params.width != width) {
                            params.width = width;
                            k.setLayoutParams(params);
                        }
                    }
                });
        row.addView(scroll, new LayoutParams(0, -1, 1));
        row.addView(keyboardToggle, new LayoutParams(Ui.dp(activity, 44), -1));
        addView(row, new LayoutParams(-1, Ui.dp(activity, 44)));
        extendedPanel = buildExtendedPanel(functionCodes);
        extendedPanel.setVisibility(GONE);
        addView(extendedPanel, new LayoutParams(-1, -2));
        web.loadUrl("file:///android_asset/terminal/index.html");
        main.post(poll);
    }

    private ImageButton toolbarIcon(LinearLayout row, String description) {
        ImageButton button = new ImageButton(getContext());
        button.setContentDescription(description);
        button.setFocusable(false);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(Ui.shape(getContext(), Color.rgb(35, 40, 49), 0, 5));
        LayoutParams size = new LayoutParams(Ui.dp(getContext(), 44), Ui.dp(getContext(), 34));
        size.setMargins(
                Ui.dp(getContext(), 3),
                Ui.dp(getContext(), 5),
                Ui.dp(getContext(), 3),
                Ui.dp(getContext(), 5));
        row.addView(button, size);
        return button;
    }

    private void updateMouseIcon(ImageButton mouse) {
        boolean on = mouse.isSelected();
        mouse.setImageResource(on ? R.drawable.terminal_mouse_on : R.drawable.terminal_mouse_off);
        mouse.setBackground(
                Ui.shape(
                        getContext(),
                        on ? new Ui.Palette(getContext()).accent : Color.rgb(35, 40, 49),
                        0,
                        5));
        mouse.setStateDescription(on ? Ui.t("已开启", "On") : Ui.t("已关闭", "Off"));
    }

    private LinearLayout buildExtendedPanel(String[] functionCodes) {
        LinearLayout panel = Ui.column(getContext());
        String[][] labels = {
            {"F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10"},
            {"[", "]", "{", "}", "<", ">", "&", "ins", "home", "pgup"},
            {"+", "-", "*", "=", "%", "`", "\\", "⌦", "end", "pgdn"}
        };
        for (int r = 0; r < labels.length; r++) {
            LinearLayout row = Ui.row(getContext());
            panel.addView(row, new LayoutParams(-1, -2));
            for (int col = 0; col < labels[r].length; col++) {
                String label = labels[r][col];
                final String data = r == 0 ? "\u001b" + functionCodes[col] : label;
                TextView button =
                        key(
                                row,
                                label,
                                () ->
                                        web.evaluateJavascript(
                                                "trames.extended(" + JSONObject.quote(data) + ")",
                                                null));
                button.setFocusable(false);
                button.setMinWidth(0);
                button.setSingleLine(true);
                button.setPadding(0, 0, 0, 0);
                button.setTextSize(13);
                LayoutParams cell = new LayoutParams(0, Ui.dp(getContext(), 44), 1);
                int gap = Ui.dp(getContext(), 2);
                cell.setMargins(gap, gap, gap, gap);
                button.setLayoutParams(cell);
            }
        }
        return panel;
    }

    private void toggleExtended() {
        if (extendedPanel.getVisibility() == VISIBLE) {
            setExtended(false);
            if (restoreIme) keyboard();
        } else {
            WindowInsets insets = getRootWindowInsets();
            restoreIme = insets != null && insets.isVisible(WindowInsets.Type.ime());
            getContext()
                    .getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(web.getWindowToken(), 0);
            setExtended(true);
        }
    }

    private void setExtended(boolean open) {
        extendedPanel.setVisibility(open ? VISIBLE : GONE);
        extendedToggle.setSelected(open);
        extendedToggle.setImageResource(
                open ? R.drawable.terminal_keyboard_collapse : R.drawable.terminal_keyboard_expand);
        extendedToggle.setStateDescription(
                open ? Ui.t("已展开", "Expanded") : Ui.t("已收起", "Collapsed"));
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        boolean visible = insets.isVisible(WindowInsets.Type.ime());
        if (visible
                && !imeWasVisible
                && extendedPanel != null
                && extendedPanel.getVisibility() == VISIBLE) setExtended(false);
        imeWasVisible = visible;
        return super.onApplyWindowInsets(insets);
    }

    private TextView key(LinearLayout parent, String text, Runnable action) {
        TextView key = Ui.text(getContext(), text, 13, Color.rgb(192, 199, 210));
        key.setGravity(Gravity.CENTER);
        key.setMinWidth(Ui.dp(getContext(), 44));
        key.setPadding(Ui.dp(getContext(), 4), 0, Ui.dp(getContext(), 4), 0);
        key.setContentDescription(text);
        key.setBackground(Ui.shape(getContext(), Color.rgb(35, 40, 49), 0, 5));
        LayoutParams params = new LayoutParams(-2, Ui.dp(getContext(), 34));
        params.setMargins(
                Ui.dp(getContext(), 3),
                Ui.dp(getContext(), 5),
                Ui.dp(getContext(), 3),
                Ui.dp(getContext(), 5));
        parent.addView(key, params);
        key.setOnClickListener(v -> action.run());
        return key;
    }

    private void addKey(LinearLayout parent, String title, String data) {
        key(
                parent,
                title,
                () -> {
                    web.evaluateJavascript("trames.key(" + JSONObject.quote(data) + ")", null);
                    focusTerminal();
                });
    }

    void focusTerminal() {
        web.requestFocus();
        if (ready) web.evaluateJavascript("trames.focus()", null);
    }

    private void toggleKeyboard() {
        if (extendedPanel.getVisibility() == VISIBLE) {
            keyboard();
            return;
        }
        WindowInsets insets = getRootWindowInsets();
        if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
            getContext()
                    .getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(web.getWindowToken(), 0);
        } else {
            keyboard();
        }
    }

    void keyboard() {
        setExtended(false);
        focusTerminal();
        web.postDelayed(
                () ->
                        ((InputMethodManager)
                                        getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                                .showSoftInput(web, InputMethodManager.SHOW_IMPLICIT),
                80);
    }

    void applyPreferences() {
        boolean selected =
                getContext().getSharedPreferences("appearance", 0).getBoolean("directInput", true);
        boolean changed = directInput != selected;
        directInput = selected;
        inputMode.setText(directInput ? Ui.t("按键直通", "Direct keys") : Ui.t("文本输入", "Text input"));
        inputMode.setContentDescription(inputMode.getText());
        if (changed && web.hasFocus())
            ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                    .restartInput(web);
        if (ready)
            web.evaluateJavascript(
                    "trames.font("
                            + getContext()
                                    .getSharedPreferences("appearance", 0)
                                    .getInt("fontSize", 14)
                            + ")",
                    null);
        View keys = findViewWithTag("keyboard-accessory");
        keys.setVisibility(
                getContext().getSharedPreferences("appearance", 0).getBoolean("extraKeys", true)
                        ? VISIBLE
                        : GONE);
        if (keys.getVisibility() == GONE) setExtended(false);
    }

    private boolean clipboardAllowed() {
        boolean enabled =
                getContext()
                        .getSharedPreferences("interop", 0)
                        .getBoolean("clipboard-" + tab.environment, true);
        if (!enabled)
            Toast.makeText(
                            getContext(),
                            Ui.t(
                                    "此环境已关闭剪贴板快捷键",
                                    "Clipboard shortcuts are disabled for this environment"),
                            Toast.LENGTH_SHORT)
                    .show();
        return enabled;
    }

    void copy() {
        if (!clipboardAllowed()) return;
        if (!ready) return;
        web.evaluateJavascript(
                "trames.selection()",
                value -> {
                    try {
                        String text = new JSONArray("[" + value + "]").getString(0);
                        if (!text.isEmpty())
                            ((ClipboardManager)
                                            getContext()
                                                    .getSystemService(Context.CLIPBOARD_SERVICE))
                                    .setPrimaryClip(ClipData.newPlainText("Trames", text));
                    } catch (JSONException ignored) {
                    }
                });
    }

    void copyScreen() {
        if (!clipboardAllowed()) return;
        if (!ready) return;
        web.evaluateJavascript(
                "trames.text()",
                value -> {
                    try {
                        String text = new JSONArray("[" + value + "]").getString(0);
                        ((ClipboardManager)
                                        getContext().getSystemService(Context.CLIPBOARD_SERVICE))
                                .setPrimaryClip(ClipData.newPlainText("Trames", text));
                    } catch (JSONException ignored) {
                    }
                });
    }

    void paste() {
        if (!clipboardAllowed()) return;
        ClipboardManager clipboard =
                (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (ready && clipboard.hasPrimaryClip()) {
            CharSequence text = clipboard.getPrimaryClip().getItemAt(0).coerceToText(getContext());
            web.evaluateJavascript("trames.paste(" + JSONObject.quote(text.toString()) + ")", null);
        }
    }

    void status() {
        workspace.workers.execute(
                () -> {
                    try {
                        JSONObject status = NativeBridge.request("status", "id", tab.environment);
                        JSONArray terminals = status.getJSONArray("terminals");
                        for (int i = 0; i < terminals.length(); i++) {
                            JSONObject terminal = terminals.getJSONObject(i);
                            if (terminal.getLong("id") != tab.terminal) continue;
                            String phase = terminal.getString("phase");
                            String error =
                                    terminal.isNull("error") ? "" : terminal.optString("error", "");
                            main.post(
                                    () -> {
                                        if (disposed) return;
                                        state.setText(
                                                phase.equals("running")
                                                        ? Ui.t("终端 · ", "Terminal · ") + tab.title
                                                        : Ui.phase(phase)
                                                                + (error.isEmpty()
                                                                        ? ""
                                                                        : " · " + error));
                                        if (phase.equals("exited") || phase.equals("failed")) {
                                            ended = true;
                                            if (ready) web.evaluateJavascript("trames.end()", null);
                                        }
                                    });
                        }
                    } catch (Exception ignored) {
                    }
                });
    }

    void dispose() {
        disposed = true;
        main.removeCallbacks(poll);
        web.removeJavascriptInterface("Android");
        web.destroy();
    }
}
