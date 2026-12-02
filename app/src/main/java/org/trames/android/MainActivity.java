// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;

import org.json.*;

import java.io.*;
import java.util.*;

/** The iPad workspace model, presented with Android views and Android IME/insets. */
public final class MainActivity extends Activity {
    private Workspace workspace;
    private Ui.Palette palette;
    private LinearLayout root, header, body, progress;
    private final Map<String, View> pages = new HashMap<>();
    private boolean manager, settings, dirty;
    private String environment = "", detailTab = "overview";
    private TextView statusLabel;
    private EditText name, cpus, memory, shell, cwd;
    private String pendingName;
    private String transferEnvironment, exportName;
    private static final int IMPORT_FILE = 71, EXPORT_FILE = 72;
    private Workspace.Tab companion;
    private boolean floating;
    private float windowX = .85f, windowY = .12f;
    private long editVersion;
    private final Runnable autosave = () -> saveDraft(false);

    private boolean editingConfig() {
        return manager && !settings && "configuration".equals(detailTab) && name != null;
    }

    private String[] editorDraft;
    private String editorEnvironment = "";
    private static final int IMPORT_ROOTFS = 70;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        workspace = ((TramesApplication) getApplication()).workspace;
        if (state != null) {
            manager = state.getBoolean("manager");
            settings = state.getBoolean("settings");
            environment = state.getString("environment", "");
            detailTab = state.getString("detail", "overview");
            transferEnvironment = state.getString("transferEnvironment");
            exportName = state.getString("exportName");
            pendingName = state.getString("pending-import-name");
        }
        workspace.listener = this::changed;
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        build();
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            0,
                            () -> {
                                if (manager) leaveManager();
                                else moveTaskToBack(true);
                            });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("manager", manager);
        out.putBoolean("settings", settings);
        out.putString("environment", environment);
        out.putString("detail", detailTab);
        out.putString("transferEnvironment", transferEnvironment);
        out.putString("exportName", exportName);
        out.putString("pending-import-name", pendingName);
    }

    @Override
    protected void onStart() {
        super.onStart();
        workspace.lifecycle(false);
        for (View p : pages.values())
            if (p instanceof TerminalPane) ((TerminalPane) p).web.onResume();
    }

    // Native Activity fallback for API 30–32; API 33+ uses the platform dispatcher above.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        if (manager) leaveManager();
        else moveTaskToBack(true);
    }

    @Override
    protected void onStop() {
        if (dirty) saveDraft(false);
        if (!isChangingConfigurations()) {
            workspace.lifecycle(true);
            for (View p : pages.values())
                if (p instanceof TerminalPane) ((TerminalPane) p).web.onPause();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        workspace.main.removeCallbacks(autosave);
        workspace.listener = null;
        for (View p : pages.values()) dispose(p);
        pages.clear();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        if (dirty && name != null) {
            editorEnvironment = environment;
            editorDraft =
                    new String[] {
                        name.getText().toString(),
                        cpus.getText().toString(),
                        memory.getText().toString(),
                        shell.getText().toString(),
                        cwd.getText().toString()
                    };
        }
        super.onConfigurationChanged(config);
        build();
    }

    private void changed(String event) {
        if (isFinishing() || isDestroyed()) return;
        switch (event) {
            case "error":
                new AlertDialog.Builder(this)
                        .setTitle(Ui.t("操作未完成", "Couldn’t complete action"))
                        .setMessage(workspace.failure)
                        .setPositiveButton(Ui.t("好", "OK"), null)
                        .show();
                break;
            case "progress":
                renderProgress();
                break;
            case "tabs":
                manager = false;
                dirty = false;
                renderHeader();
                renderWorkspace();
                break;
            case "stopped":
                if (!manager) renderWorkspace();
                else if (!dirty) renderManager();
                renderHeader();
                break;
            case "created":
                environment = workspace.selectedEnvironment;
                detailTab = "overview";
                settings = false;
                if (manager && !dirty) renderManager();
                else if (!manager) renderWorkspace();
                renderHeader();
                break;
            case "ready":
            case "catalog":
                if (environment.isEmpty() || workspace.profile(environment) == null)
                    environment =
                            workspace.selectedEnvironment.isEmpty()
                                    ? (workspace.profiles.length() > 0
                                            ? workspace.profiles.optJSONObject(0).optString("id")
                                            : "")
                                    : workspace.selectedEnvironment;
                if (manager && !dirty && !editingConfig()) renderManager();
                else if (!manager) renderWorkspace();
                renderHeader();
                break;
            default:
                break;
        }
    }

    private void build() {
        palette = new Ui.Palette(this);
        setTheme(
                palette.dark
                        ? android.R.style.Theme_Material_NoActionBar
                        : android.R.style.Theme_Material_Light_NoActionBar);
        root = Ui.column(this);
        root.setBackgroundColor(palette.background);
        header = Ui.row(this);
        header.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        root.addView(header, new LinearLayout.LayoutParams(-1, Ui.dp(this, 58)));
        root.addView(Ui.line(this, palette));
        body = Ui.column(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        progress = Ui.row(this);
        root.addView(progress);
        root.setOnApplyWindowInsetsListener(
                (view, insets) -> {
                    android.graphics.Insets bars =
                            insets.getInsets(
                                    WindowInsets.Type.systemBars()
                                            | WindowInsets.Type.displayCutout());
                    int bottom =
                            Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                    view.setPadding(bars.left, bars.top, bars.right, bottom);
                    return insets;
                });
        root.post(
                () -> {
                    WindowInsetsController controller = root.getWindowInsetsController();
                    if (controller != null)
                        controller.setSystemBarsAppearance(
                                palette.dark
                                        ? 0
                                        : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                                | WindowInsetsController
                                                        .APPEARANCE_LIGHT_NAVIGATION_BARS,
                                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                });
        root.setKeepScreenOn(getSharedPreferences("appearance", 0).getBoolean("keepAwake", false));
        setContentView(root);
        root.requestApplyInsets();
        renderHeader();
        if (manager) renderManager();
        else renderWorkspace();
        renderProgress();
        for (View p : pages.values())
            if (p instanceof TerminalPane) ((TerminalPane) p).applyPreferences();
    }

    private void renderHeader() {
        header.removeAllViews();
        TextView brand = Ui.text(this, "TRAMES", 16, palette.accent);
        brand.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        brand.setLetterSpacing(.12f);
        brand.setPadding(0, 0, Ui.dp(this, 16), 0);
        header.addView(brand);
        if (manager) {
            TextView title =
                    Ui.text(this, Ui.t("环境与设置", "Environments & Settings"), 15, palette.text);
            header.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
            header.addView(Ui.button(this, Ui.t("完成", "Done"), palette, false, this::leaveManager));
            return;
        }
        boolean compact = getResources().getConfiguration().screenWidthDp < 600;
        brand.setText(compact ? "TRAMES ▾" : "TRAMES");
        brand.setOnClickListener(v -> showTabList(v));
        if (compact) {
            header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        } else {
            HorizontalScrollView tabs = new HorizontalScrollView(this);
            tabs.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = Ui.row(this);
            if (workspace.tabs.isEmpty())
                strip.addView(Ui.text(this, Ui.t("工作空间", "Workspace"), 13, palette.muted));
            for (Workspace.Tab tab : workspace.tabs) {
                LinearLayout item = Ui.row(this);
                item.setTag("tab-" + tab.key);
                item.setBackground(
                        Ui.shape(
                                this,
                                workspace.selected == tab ? palette.soft : Color.TRANSPARENT,
                                0,
                                8));
                TextView title =
                        Ui.text(
                                this,
                                (tab.browser ? "◎  " : "›_  ") + tab.title,
                                13,
                                workspace.selected == tab ? palette.accent : palette.muted);
                title.setSingleLine();
                title.setMaxWidth(Ui.dp(this, 205));
                title.setPadding(Ui.dp(this, 10), 0, 0, 0);
                title.setOnClickListener(v -> workspace.select(tab));
                title.setOnLongClickListener(
                        v -> {
                            tabMenu(v, tab);
                            return true;
                        });
                item.addView(title, new LinearLayout.LayoutParams(-2, Ui.dp(this, 42)));
                item.addView(
                        Ui.iconButton(
                                this,
                                "close",
                                Ui.t("关闭标签页", "Close tab"),
                                palette,
                                () -> workspace.close(tab)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.setMargins(0, 0, Ui.dp(this, 4), 0);
                strip.addView(item, lp);
            }
            tabs.addView(strip);
            header.addView(tabs, new LinearLayout.LayoutParams(0, -1, 1));
        }
        TextView count =
                Ui.button(
                        this,
                        String.valueOf(workspace.tabs.size()),
                        palette,
                        false,
                        this::showOverview);
        count.setContentDescription(Ui.t("标签总览", "Tab overview"));
        header.addView(count);
        View tools =
                Ui.iconButton(
                        this,
                        "settings",
                        Ui.t("环境与设置", "Environments and settings"),
                        palette,
                        () -> showManager(false));
        tools.setTag("open-manager");
        header.addView(tools);
        View add =
                Ui.iconButton(
                        this,
                        "plus",
                        Ui.t("新建", "New"),
                        palette,
                        () -> newMenu(header.getChildAt(header.getChildCount() - 1)));
        add.setTag("session-actions");
        header.addView(add);
    }

    private void showTabList(View anchor) {
        if (workspace.tabs.isEmpty()) {
            newMenu(anchor);
            return;
        }
        PopupMenu menu = new PopupMenu(this, anchor);
        for (Workspace.Tab tab : workspace.tabs) {
            menu.getMenu()
                    .add(tab.title)
                    .setCheckable(true)
                    .setChecked(tab == workspace.selected)
                    .setOnMenuItemClickListener(
                            item -> {
                                workspace.select(tab);
                                return true;
                            });
        }
        menu.show();
    }

    private void showOverview() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = Ui.column(this);
        Ui.pad(list, 16);
        scroll.addView(list);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle(Ui.t("标签总览", "Tab overview"))
                        .setView(scroll)
                        .setNegativeButton(Ui.t("完成", "Done"), null)
                        .create();
        for (Workspace.Tab tab : workspace.tabs) {
            LinearLayout row = Ui.row(this);
            row.setBackground(
                    Ui.shape(
                            this,
                            tab == workspace.selected ? palette.soft : palette.card,
                            palette.line,
                            10));
            TextView title =
                    Ui.text(this, (tab.browser ? "◎  " : "›_  ") + tab.title, 15, palette.text);
            Ui.pad(title, 12);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            title.setOnClickListener(
                    v -> {
                        dialog.dismiss();
                        workspace.select(tab);
                    });
            if (canSplit() && tab != workspace.selected) {
                row.addView(
                        Ui.button(
                                this,
                                Ui.t("并排", "Split"),
                                palette,
                                false,
                                () -> {
                                    floating = false;
                                    companion = tab;
                                    dialog.dismiss();
                                    renderWorkspace();
                                }));
                row.addView(
                        Ui.button(
                                this,
                                Ui.t("浮窗", "Float"),
                                palette,
                                false,
                                () -> {
                                    floating = true;
                                    companion = tab;
                                    dialog.dismiss();
                                    renderWorkspace();
                                }));
            }
            row.addView(
                    Ui.iconButton(
                            this,
                            "close",
                            Ui.t("关闭", "Close"),
                            palette,
                            () -> {
                                dialog.dismiss();
                                workspace.close(tab);
                            }));
            list.addView(row);
            gap(list, 6);
        }
        if (companion != null)
            list.addView(
                    Ui.button(
                            this,
                            Ui.t("单窗口", "Single window"),
                            palette,
                            false,
                            () -> {
                                companion = null;
                                dialog.dismiss();
                                renderWorkspace();
                            }));
        list.addView(
                Ui.button(
                        this,
                        Ui.t("新建终端", "New terminal"),
                        palette,
                        true,
                        () -> {
                            dialog.dismiss();
                            chooseTerminal();
                        }));
        list.addView(
                Ui.button(
                        this,
                        Ui.t("新建浏览器", "New browser"),
                        palette,
                        false,
                        () -> {
                            dialog.dismiss();
                            workspace.browser();
                        }));
        dialog.show();
    }

    private boolean canSplit() {
        return getResources().getConfiguration().screenWidthDp >= 600;
    }

    private void newMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu()
                .add(Ui.t("新建终端", "New terminal"))
                .setOnMenuItemClickListener(
                        i -> {
                            chooseTerminal();
                            return true;
                        });
        menu.getMenu()
                .add(Ui.t("内置浏览器", "Browser"))
                .setOnMenuItemClickListener(
                        i -> {
                            workspace.browser();
                            return true;
                        });
        menu.getMenu()
                .add(Ui.t("新建环境", "New environment"))
                .setOnMenuItemClickListener(
                        i -> {
                            create();
                            return true;
                        });
        menu.show();
    }

    private void tabMenu(View anchor, Workspace.Tab tab) {
        PopupMenu menu = new PopupMenu(this, anchor);
        View page = pages.get(tab.key);
        if (page instanceof TerminalPane) {
            TerminalPane terminal = (TerminalPane) page;
            menu.getMenu()
                    .add(Ui.t("复制所选文本", "Copy selection"))
                    .setOnMenuItemClickListener(
                            i -> {
                                terminal.copy();
                                return true;
                            });
            menu.getMenu()
                    .add(Ui.t("复制屏幕内容", "Copy screen"))
                    .setOnMenuItemClickListener(
                            i -> {
                                terminal.copyScreen();
                                return true;
                            });
            menu.getMenu()
                    .add(Ui.t("粘贴", "Paste"))
                    .setOnMenuItemClickListener(
                            i -> {
                                terminal.paste();
                                return true;
                            });
        }
        menu.getMenu()
                .add(Ui.t("关闭标签页", "Close tab"))
                .setOnMenuItemClickListener(
                        i -> {
                            workspace.close(tab);
                            return true;
                        });
        menu.show();
    }

    private void chooseTerminal() {
        if (!workspace.ready) return;
        if (workspace.profiles.length() == 0) {
            create();
            return;
        }
        String selected = workspace.selectedEnvironment;
        if (workspace.profile(selected) != null) {
            workspace.open(selected);
            return;
        }
        String[] names = new String[workspace.profiles.length()];
        for (int i = 0; i < names.length; i++)
            names[i] = workspace.profiles.optJSONObject(i).optString("name");
        new AlertDialog.Builder(this)
                .setTitle(Ui.t("选择环境", "Choose environment"))
                .setItems(
                        names,
                        (d, index) ->
                                workspace.open(
                                        workspace.profiles.optJSONObject(index).optString("id")))
                .show();
    }

    private void renderWorkspace() {
        body.removeAllViews();
        Set<String> existing = new HashSet<>();
        for (Workspace.Tab t : workspace.tabs) existing.add(t.key);
        for (String key : new ArrayList<>(pages.keySet()))
            if (!existing.contains(key)) {
                dispose(pages.remove(key));
            }
        if (workspace.tabs.isEmpty()) {
            LinearLayout empty = Ui.column(this);
            empty.setGravity(Gravity.CENTER);
            Ui.pad(empty, 32);
            ImageView logo = new ImageView(this);
            logo.setImageResource(org.trames.android.R.drawable.brand);
            empty.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 72)));
            TextView title =
                    Ui.text(this, Ui.t("你的 Linux 工作空间", "Your Linux workspace"), 24, palette.text);
            title.setTypeface(null, Typeface.BOLD);
            title.setGravity(Gravity.CENTER);
            gap(empty, 20);
            empty.addView(title);
            TextView text =
                    Ui.text(
                            this,
                            !workspace.ready
                                    ? Ui.t("正在读取环境…", "Loading environments…")
                                    : workspace.profiles.length() == 0
                                            ? Ui.t(
                                                    "创建一个环境，从终端开始。",
                                                    "Create an environment and open a terminal.")
                                            : Ui.t(
                                                    "打开终端，继续你的工作。",
                                                    "Open a terminal to continue your work."),
                            15,
                            palette.muted);
            text.setGravity(Gravity.CENTER);
            gap(empty, 10);
            empty.addView(text);
            gap(empty, 28);
            TextView button =
                    Ui.button(
                            this,
                            workspace.profiles.length() == 0
                                    ? Ui.t("新建环境", "Create environment")
                                    : Ui.t("打开终端", "Open terminal"),
                            palette,
                            true,
                            () -> {
                                if (workspace.profiles.length() == 0) create();
                                else chooseTerminal();
                            });
            button.setTag("empty-open");
            button.setEnabled(workspace.ready);
            empty.addView(button);
            gap(empty, 14);
            TextView manage =
                    Ui.text(this, Ui.t("环境与设置", "Environments & Settings"), 14, palette.accent);
            manage.setPadding(16, 16, 16, 16);
            manage.setOnClickListener(v -> showManager(false));
            empty.addView(manage);
            body.addView(empty, new LinearLayout.LayoutParams(-1, -1));
            return;
        }
        if (!workspace.tabs.contains(companion) || companion == workspace.selected)
            companion = null;
        LinearLayout canvas = Ui.row(this);
        for (Workspace.Tab tab : workspace.tabs) {
            View page = pages.get(tab.key);
            if (page == null) {
                page =
                        tab.browser
                                ? new BrowserPane(this, palette)
                                : new TerminalPane(this, workspace, tab);
                pages.put(tab.key, page);
            }
            Ui.detach(page);
            boolean visible = tab == workspace.selected || (canSplit() && tab == companion);
            page.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
                if (tab == companion) size.setMarginEnd(Ui.dp(this, 2));
                canvas.addView(page, tab == companion ? 0 : canvas.getChildCount(), size);
            }
        }
        FrameLayout stage = new FrameLayout(this);
        stage.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
        if (canSplit() && floating && companion != null) {
            View page = pages.get(companion.key);
            Ui.detach(page);
            addFloatingWindow(stage, page);
        }
        body.addView(stage, new LinearLayout.LayoutParams(-1, -1));
        View selectedPage = pages.get(workspace.selected.key);
        if (selectedPage instanceof TerminalPane) {
            ((TerminalPane) selectedPage).applyPreferences();
            ((TerminalPane) selectedPage).focusTerminal();
        }
    }

    private void addFloatingWindow(FrameLayout stage, View page) {
        LinearLayout window = Ui.column(this);
        window.setBackground(Ui.shape(this, palette.card, palette.line, 12));
        window.setClipToOutline(true);
        window.setElevation(Ui.dp(this, 6));
        LinearLayout bar = Ui.row(this);
        TextView grip = Ui.text(this, "⠿  " + companion.title, 14, palette.accent);
        Ui.pad(grip, 8);
        bar.addView(grip, new LinearLayout.LayoutParams(0, -1, 1));
        bar.addView(
                Ui.button(
                        this,
                        Ui.t("收起", "Minimize"),
                        palette,
                        false,
                        () -> {
                            companion = null;
                            renderWorkspace();
                        }));
        window.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        window.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        stage.addView(window, new FrameLayout.LayoutParams(1, 1));
        stage.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldL, oldT, oldR, oldB) -> {
                    int width = right - left, height = bottom - top;
                    int w = Math.round(width * .56f), h = Math.round(height * .70f);
                    FrameLayout.LayoutParams size =
                            (FrameLayout.LayoutParams) window.getLayoutParams();
                    if (size.width != w || size.height != h) {
                        size.width = w;
                        size.height = h;
                        window.setLayoutParams(size);
                    }
                    window.setTranslationX(windowX * (width - w));
                    window.setTranslationY(windowY * (height - h));
                });
        grip.setOnTouchListener(
                new View.OnTouchListener() {
                    float dx, dy;

                    public boolean onTouch(View v, MotionEvent event) {
                        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                            dx = event.getRawX() - window.getTranslationX();
                            dy = event.getRawY() - window.getTranslationY();
                            return true;
                        }
                        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                            int xmax = Math.max(1, stage.getWidth() - window.getWidth());
                            int ymax = Math.max(1, stage.getHeight() - window.getHeight());
                            windowX = Math.max(0, Math.min(1, (event.getRawX() - dx) / xmax));
                            windowY = Math.max(0, Math.min(1, (event.getRawY() - dy) / ymax));
                            window.setTranslationX(windowX * xmax);
                            window.setTranslationY(windowY * ymax);
                        }
                        return true;
                    }
                });
    }

    private void showManager(boolean settings) {
        if (dirty) {
            discard(
                    () -> {
                        this.settings = settings;
                        manager = true;
                        renderHeader();
                        renderManager();
                    });
            return;
        }
        this.settings = settings;
        manager = true;
        if (workspace.profile(environment) == null) environment = workspace.selectedEnvironment;
        renderHeader();
        renderManager();
        workspace.refresh();
    }

    private void leaveManager() {
        discard(
                () -> {
                    manager = false;
                    renderHeader();
                    renderWorkspace();
                });
    }

    private void discard(Runnable action) {
        if (dirty && !saveDraft(true)) return;
        dirty = false;
        editorDraft = null;
        action.run();
    }

    private boolean saveDraft(boolean showError) {
        workspace.main.removeCallbacks(autosave);
        if (!dirty || !editingConfig()) return true;
        String title = name.getText().toString().trim();
        String path = shell.getText().toString().trim();
        String directory = cwd.getText().toString().trim();
        int cpu = number(cpus), mib = number(memory);
        EditText invalid =
                title.isEmpty() || title.codePointCount(0, title.length()) > 80
                        ? name
                        : cpu < 1 || cpu > 32
                                ? cpus
                                : mib < 128 || mib > 8192
                                        ? memory
                                        : !path.isEmpty() && !path.startsWith("/")
                                                ? shell
                                                : !directory.isEmpty() && !directory.startsWith("/")
                                                        ? cwd
                                                        : null;
        if (invalid != null) {
            if (showError) {
                invalid.requestFocus();
                invalid.setError(Ui.t("请检查此项", "Check this value"));
            }
            return false;
        }
        String id = environment;
        long revision = editVersion;
        workspace.update(
                id,
                title,
                cpu,
                mib,
                path,
                directory,
                () -> {
                    if (revision == editVersion && id.equals(environment)) {
                        dirty = false;
                        editorDraft = null;
                    }
                });
        return true;
    }

    private int number(EditText field) {
        try {
            return Integer.parseInt(field.getText().toString());
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private void renderManager() {
        body.removeAllViews();
        boolean wide = getResources().getConfiguration().screenWidthDp >= 760;
        LinearLayout split = Ui.row(this);
        split.setGravity(Gravity.TOP);
        body.addView(split, new LinearLayout.LayoutParams(-1, -1));
        if (wide || (!settings && environment.isEmpty())) {
            View navigation = navigation();
            split.addView(
                    navigation, new LinearLayout.LayoutParams(wide ? Ui.dp(this, 276) : -1, -1));
            if (wide) {
                View divider = new View(this);
                divider.setBackgroundColor(palette.line);
                split.addView(divider, new LinearLayout.LayoutParams(Ui.dp(this, 1), -1));
            }
        }
        if (wide || settings || !environment.isEmpty()) {
            LinearLayout details = Ui.column(this);
            split.addView(details, new LinearLayout.LayoutParams(0, -1, 1));
            if (!wide) {
                TextView back =
                        Ui.text(this, "‹  " + Ui.t("所有环境", "All environments"), 14, palette.accent);
                Ui.pad(back, 16);
                back.setOnClickListener(
                        v ->
                                discard(
                                        () -> {
                                            settings = false;
                                            environment = "";
                                            renderManager();
                                        }));
                details.addView(back);
            }
            if (settings) renderSettings(details);
            else if (workspace.profile(environment) != null)
                renderEnvironment(details, workspace.profile(environment));
            else {
                TextView empty =
                        Ui.text(this, Ui.t("选择一个环境", "Choose an environment"), 20, palette.muted);
                empty.setGravity(Gravity.CENTER);
                details.addView(empty, new LinearLayout.LayoutParams(-1, -1));
            }
        }
    }

    private View navigation() {
        LinearLayout navigation = Ui.column(this);
        navigation.setBackgroundColor(palette.panel);
        LinearLayout items = Ui.column(this);
        Ui.pad(items, 14);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(items);
        navigation.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        label(items, Ui.t("环境", "ENVIRONMENTS"));
        for (int i = 0; i < workspace.profiles.length(); i++) {
            JSONObject p = workspace.profiles.optJSONObject(i);
            String id = p.optString("id");
            LinearLayout row = Ui.row(this);
            Ui.pad(row, 12);
            row.setTag("environment-" + id);
            row.setBackground(
                    Ui.shape(
                            this,
                            !settings && environment.equals(id) ? palette.soft : Color.TRANSPARENT,
                            0,
                            9));
            Ui.Icon icon = new Ui.Icon(this, "terminal", palette.accent);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
            LinearLayout titles = Ui.column(this);
            titles.addView(Ui.text(this, p.optString("name"), 15, palette.text));
            TextView subtitle =
                    Ui.text(
                            this,
                            imageName(p.optString("distribution"))
                                    + " · "
                                    + Ui.phase(p.optString("phase")),
                            11,
                            palette.muted);
            titles.addView(subtitle);
            row.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
            row.setOnClickListener(
                    v ->
                            discard(
                                    () -> {
                                        environment = id;
                                        settings = false;
                                        detailTab = "overview";
                                        renderManager();
                                    }));
            items.addView(row);
            gap(items, 4);
        }
        gap(items, 24);
        label(items, Ui.t("工具与设置", "TOOLS & SETTINGS"));
        TextView preferences = Ui.text(this, "☷   " + Ui.t("通用设置", "General"), 15, palette.text);
        Ui.pad(preferences, 14);
        preferences.setTag("manager-settings");
        preferences.setBackground(
                Ui.shape(this, settings ? palette.soft : Color.TRANSPARENT, 0, 9));
        preferences.setOnClickListener(
                v ->
                        discard(
                                () -> {
                                    settings = true;
                                    renderManager();
                                }));
        items.addView(preferences);
        TextView create =
                Ui.button(
                        this,
                        "+  " + Ui.t("新建环境", "New environment"),
                        palette,
                        false,
                        this::create);
        create.setTag("create-environment");
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-1, -2);
        button.setMargins(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 18));
        navigation.addView(create, button);
        return navigation;
    }

    private void renderEnvironment(LinearLayout container, JSONObject profile) {
        LinearLayout title = Ui.row(this);
        Ui.pad(title, 22);
        LinearLayout heading = Ui.column(this);
        TextView displayName = Ui.text(this, profile.optString("name"), 23, palette.text);
        displayName.setTypeface(null, Typeface.BOLD);
        heading.addView(displayName);
        heading.addView(
                Ui.text(
                        this,
                        imageName(profile.optString("distribution")) + " · ARM64",
                        13,
                        palette.muted));
        title.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView open =
                Ui.button(
                        this,
                        Ui.t("打开终端", "Open terminal"),
                        palette,
                        true,
                        () -> discard(() -> workspace.open(profile.optString("id"))));
        open.setTag("open-environment");
        title.addView(open);
        container.addView(title);
        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 22), Ui.dp(this, 14));
        for (String key : new String[] {"overview", "configuration", "files", "host", "activity"}) {
            String text;
            switch (key) {
                case "overview":
                    text = Ui.t("概览", "Overview");
                    break;
                case "configuration":
                    text = Ui.t("配置", "Configuration");
                    break;
                case "files":
                    text = Ui.t("文件与共享", "Files & sharing");
                    break;
                case "host":
                    text = Ui.t("宿主互通", "Host access");
                    break;
                default:
                    text = Ui.t("活动", "Activity");
            }
            TextView item =
                    Ui.text(this, text, 14, detailTab.equals(key) ? palette.accent : palette.muted);
            item.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            item.setBackground(
                    Ui.shape(this, detailTab.equals(key) ? palette.soft : Color.TRANSPARENT, 0, 8));
            item.setOnClickListener(
                    v ->
                            discard(
                                    () -> {
                                        detailTab = key;
                                        renderManager();
                                    }));
            tabs.addView(item);
        }
        HorizontalScrollView sectionScroll = new HorizontalScrollView(this);
        sectionScroll.setHorizontalScrollBarEnabled(false);
        sectionScroll.addView(tabs);
        container.addView(sectionScroll);
        container.addView(Ui.line(this, palette));
        LinearLayout content = scroll(container);
        String id = profile.optString("id");
        boolean active =
                Arrays.asList("running", "starting", "stopping")
                        .contains(profile.optString("phase"));
        if ("files".equals(detailTab)) {
            if (active) {
                LinearLayout info = card(content, "/mnt/Android/Shared");
                info.addView(
                        Ui.text(
                                this,
                                Ui.t(
                                        "请先停止环境，再导入或导出文件。",
                                        "Stop the environment to import or export files."),
                                14,
                                palette.muted));
            } else sharedFiles(content, id);
            return;
        }
        if ("host".equals(detailTab)) {
            LinearLayout network = card(content, Ui.t("网络", "Network"));
            Switch toggle = new Switch(this);
            toggle.setText(Ui.t("使用宿主网络", "Use host network"));
            toggle.setChecked("host".equals(profile.optString("network")));
            toggle.setEnabled(!active);
            network.addView(toggle);
            if (active)
                network.addView(
                        Ui.text(
                                this,
                                Ui.t(
                                        "停止环境后可修改网络模式。",
                                        "Stop the environment to change network mode."),
                                13,
                                palette.muted));
            toggle.setOnCheckedChangeListener(
                    (button, checked) -> {
                        toggle.setEnabled(false);
                        workspace.perform(
                                () -> {
                                    try {
                                        NativeBridge.request(
                                                "network",
                                                "id",
                                                id,
                                                "mode",
                                                checked ? "host" : "none");
                                    } finally {
                                        workspace.refresh();
                                    }
                                });
                    });
            LinearLayout clipboard = card(content, Ui.t("剪贴板", "Clipboard"));
            Switch access = new Switch(this);
            access.setText(Ui.t("允许终端快捷键复制和粘贴", "Allow terminal copy and paste shortcuts"));
            access.setChecked(
                    getSharedPreferences("interop", 0).getBoolean("clipboard-" + id, true));
            access.setOnCheckedChangeListener(
                    (view, on) ->
                            getSharedPreferences("interop", 0)
                                    .edit()
                                    .putBoolean("clipboard-" + id, on)
                                    .apply());
            clipboard.addView(access);
            return;
        }
        if ("activity".equals(detailTab)) {
            LinearLayout sessions = card(content, Ui.t("终端会话", "Terminal sessions"));
            value(
                    sessions,
                    Ui.t("环境状态", "Environment status"),
                    Ui.phase(profile.optString("phase")));
            int count = 0;
            for (Workspace.Tab tab : workspace.tabs)
                if (id.equals(tab.environment)) {
                    count++;
                    sessions.addView(
                            Ui.button(
                                    this, tab.title, palette, false, () -> workspace.select(tab)));
                }
            value(sessions, Ui.t("打开的终端", "Open terminals"), String.valueOf(count));
            sessions.addView(
                    Ui.button(this, Ui.t("刷新", "Refresh"), palette, false, workspace::refresh));
            return;
        }
        if (detailTab.equals("overview")) {
            LinearLayout card = card(content, Ui.t("环境状态", "Environment"));
            statusLabel = value(card, Ui.t("状态", "Status"), Ui.phase(profile.optString("phase")));
            value(card, Ui.t("发行版", "Distribution"), imageName(profile.optString("distribution")));
            value(card, Ui.t("架构", "Architecture"), "ARM64");
            value(card, "UUID", id).setTextIsSelectable(true);
            value(
                    card,
                    Ui.t("网络", "Network"),
                    "host".equals(profile.optString("network"))
                            ? Ui.t("宿主网络", "Host network")
                            : Ui.t("已隔离", "Isolated"));
            card = card(content, Ui.t("资源与会话", "Resources & Session"));
            value(card, Ui.t("处理器", "Processors"), profile.optInt("cpus") + " vCPU");
            value(card, Ui.t("内存上限", "Memory limit"), profile.optInt("memory_mib") + " MiB");
            value(
                    card,
                    Ui.t("登录 Shell", "Login shell"),
                    profile.optString("shell").isEmpty()
                            ? Ui.t("使用环境默认值", "Environment default")
                            : profile.optString("shell"));
            value(card, Ui.t("持久化文件", "Persistent files"), Ui.t("保存在此设备", "Stored on this device"));
            LinearLayout actions = Ui.row(this);
            String phase = profile.optString("phase");
            if (phase.equals("running") || phase.equals("starting")) {
                TextView stop =
                        Ui.button(
                                this,
                                Ui.t("停止环境", "Stop environment"),
                                palette,
                                false,
                                () ->
                                        new AlertDialog.Builder(this)
                                                .setTitle(Ui.t("停止环境？", "Stop environment?"))
                                                .setMessage(
                                                        Ui.t(
                                                                "此环境中的终端和程序将关闭，已写入的文件会保留。",
                                                                "Terminals and programs in this"
                                                                    + " environment will close."
                                                                    + " Saved files are retained."))
                                                .setNegativeButton(Ui.t("取消", "Cancel"), null)
                                                .setPositiveButton(
                                                        Ui.t("停止", "Stop"),
                                                        (d, w) ->
                                                                workspace.stop(
                                                                        profile.optString("id")))
                                                .show());
                stop.setTag("stop-environment");
                actions.addView(stop);
            } else {
                TextView remove =
                        Ui.button(
                                this,
                                Ui.t("删除环境…", "Delete environment…"),
                                palette,
                                false,
                                () -> delete(profile));
                remove.setTextColor(palette.danger);
                remove.setTag("delete-environment");
                actions.addView(remove);
            }
            content.addView(actions);
            gap(content, 12);
            TextView note =
                    Ui.text(
                            this,
                            Ui.t(
                                    "每个环境拥有独立的软件、文件和配置。",
                                    "Each environment has its own software, files and"
                                            + " configuration."),
                            12,
                            palette.muted);
            content.addView(note);
        } else {
            TextView note =
                    Ui.text(
                            this,
                            Ui.t(
                                    "停止环境后可修改资源和启动配置。",
                                    "Stop the environment to edit resources and startup settings."),
                            13,
                            palette.muted);
            content.addView(note);
            gap(content, 20);
            LinearLayout card = card(content, Ui.t("基本配置", "Configuration"));
            name = field(card, Ui.t("名称", "Name"), draft(0, profile.optString("name")), false);
            cpus =
                    field(
                            card,
                            Ui.t("处理器数量 · 1–32", "Processors · 1–32"),
                            draft(1, "" + profile.optInt("cpus")),
                            true);
            memory =
                    field(
                            card,
                            Ui.t("内存上限 · MiB", "Memory limit · MiB"),
                            draft(2, "" + profile.optInt("memory_mib")),
                            true);
            card = card(content, Ui.t("终端会话", "Terminal session"));
            shell =
                    field(
                            card,
                            Ui.t("Shell 路径 · 留空使用默认值", "Shell path · blank for default"),
                            draft(3, profile.optString("shell")),
                            false);
            cwd =
                    field(
                            card,
                            Ui.t("工作目录 · 留空使用主目录", "Working directory · blank for home"),
                            draft(4, profile.optString("cwd")),
                            false);
            boolean editable =
                    !Arrays.asList("running", "starting", "stopping")
                            .contains(profile.optString("phase"));
            for (EditText input : new EditText[] {name, cpus, memory, shell, cwd})
                input.setEnabled(editable);

            dirty = editorDraft != null && editorEnvironment.equals(environment);
        }
    }

    private void sharedFiles(LinearLayout content, String id) {
        LinearLayout files = card(content, "/mnt/Android/Shared");
        files.addView(
                Ui.button(
                        this,
                        Ui.t("从 Android 导入文件", "Import from Android"),
                        palette,
                        true,
                        () -> {
                            transferEnvironment = id;
                            Intent pick =
                                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                            .addCategory(Intent.CATEGORY_OPENABLE)
                                            .setType("*/*");
                            startActivityForResult(pick, IMPORT_FILE);
                        }));
        files.addView(Ui.button(this, Ui.t("刷新", "Refresh"), palette, false, this::renderManager));
        workspace.perform(
                () -> {
                    JSONArray entries =
                            NativeBridge.request("shared_files", "id", id).getJSONArray("files");
                    runOnUiThread(
                            () -> {
                                if (!files.isAttachedToWindow()) return;
                                if (entries.length() == 0)
                                    files.addView(
                                            Ui.text(
                                                    this,
                                                    Ui.t("共享目录为空", "Shared directory is empty"),
                                                    14,
                                                    palette.muted));
                                for (int i = 0; i < entries.length(); i++) {
                                    String filename = entries.optString(i);
                                    files.addView(
                                            Ui.button(
                                                    this,
                                                    filename,
                                                    palette,
                                                    false,
                                                    () -> {
                                                        transferEnvironment = id;
                                                        exportName = filename;
                                                        Intent target =
                                                                new Intent(
                                                                                Intent
                                                                                        .ACTION_CREATE_DOCUMENT)
                                                                        .addCategory(
                                                                                Intent
                                                                                        .CATEGORY_OPENABLE)
                                                                        .setType(
                                                                                "application/octet-stream");
                                                        target.putExtra(
                                                                Intent.EXTRA_TITLE, exportName);
                                                        startActivityForResult(target, EXPORT_FILE);
                                                    }));
                                }
                            });
                });
    }

    private void transferFile(int request, Uri uri) {
        final String id = transferEnvironment, export = exportName;
        workspace.perform(
                () -> {
                    if (request == IMPORT_FILE) {
                        String title = null;
                        try (android.database.Cursor cursor =
                                getContentResolver()
                                        .query(
                                                uri,
                                                new String[] {
                                                    android.provider.OpenableColumns.DISPLAY_NAME
                                                },
                                                null,
                                                null,
                                                null)) {
                            if (cursor != null && cursor.moveToFirst()) title = cursor.getString(0);
                        }
                        if (title == null
                                || title.isEmpty()
                                || !new File(title).getName().equals(title)
                                || title.equals("..")
                                || title.equals(".")) throw new IOException("Invalid filename");
                        File staged = File.createTempFile("transfer-", ".part", getCacheDir());
                        try {
                            try (InputStream in = getContentResolver().openInputStream(uri);
                                    OutputStream out = new FileOutputStream(staged)) {
                                copyFile(in, out);
                            }
                            NativeBridge.request(
                                    "import_file",
                                    "id",
                                    id,
                                    "name",
                                    title,
                                    "stage",
                                    staged.getPath());
                        } finally {
                            staged.delete();
                        }
                    } else {
                        if (export == null || !new File(export).getName().equals(export))
                            throw new IOException("Invalid filename");
                        File staged = File.createTempFile("transfer-", ".part", getCacheDir());
                        try {
                            NativeBridge.request(
                                    "export_file",
                                    "id",
                                    id,
                                    "name",
                                    export,
                                    "stage",
                                    staged.getPath());
                            try (InputStream in = new FileInputStream(staged);
                                    OutputStream out =
                                            getContentResolver().openOutputStream(uri, "wt")) {
                                copyFile(in, out);
                            }
                        } finally {
                            staged.delete();
                        }
                    }
                    runOnUiThread(
                            () -> {
                                if (!isDestroyed()
                                        && manager
                                        && id.equals(environment)
                                        && "files".equals(detailTab)) renderManager();
                            });
                });
    }

    private static void copyFile(InputStream in, OutputStream out) throws IOException {
        if (in == null || out == null) throw new IOException("Cannot open document");
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
    }

    private String draft(int index, String fallback) {
        return editorDraft != null && editorEnvironment.equals(environment)
                ? editorDraft[index]
                : fallback;
    }

    private void renderSettings(LinearLayout container) {
        TextView title = Ui.text(this, Ui.t("通用设置", "General"), 23, palette.text);
        title.setTypeface(null, Typeface.BOLD);
        Ui.pad(title, 24);
        container.addView(title);
        LinearLayout content = scroll(container);
        LinearLayout card = card(content, Ui.t("外观", "Appearance"));
        String style = getSharedPreferences("appearance", 0).getString("style", "system");
        LinearLayout choices = Ui.row(this);
        String[] modes = {"system", "light", "dark"};
        String[] labels = {Ui.t("跟随系统", "System"), Ui.t("亮色", "Light"), Ui.t("暗色", "Dark")};
        for (int i = 0; i < modes.length; i++) {
            String mode = modes[i];
            TextView choice =
                    Ui.button(
                            this,
                            labels[i],
                            palette,
                            mode.equals(style),
                            () -> {
                                getSharedPreferences("appearance", 0)
                                        .edit()
                                        .putString("style", mode)
                                        .apply();
                                build();
                            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            choices.addView(choice, lp);
        }
        card.addView(choices);
        card = card(content, Ui.t("终端", "Terminal"));
        int size = getSharedPreferences("appearance", 0).getInt("fontSize", 14);
        TextView font = Ui.text(this, Ui.t("字体大小 · ", "Font size · ") + size, 14, palette.text);
        card.addView(font);
        SeekBar slider = new SeekBar(this);
        slider.setMin(10);
        slider.setMax(24);
        slider.setProgress(size);
        card.addView(slider);
        slider.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar b, int n, boolean user) {
                        font.setText(Ui.t("字体大小 · ", "Font size · ") + n);
                        if (user) {
                            getSharedPreferences("appearance", 0)
                                    .edit()
                                    .putInt("fontSize", n)
                                    .apply();
                            for (View p : pages.values())
                                if (p instanceof TerminalPane)
                                    ((TerminalPane) p).applyPreferences();
                        }
                    }

                    public void onStartTrackingTouch(SeekBar b) {}

                    public void onStopTrackingTouch(SeekBar b) {}
                });
        preference(card, Ui.t("显示扩展按键栏", "Show extra keys"), "extraKeys", true);
        preference(card, Ui.t("使用时保持屏幕常亮", "Keep screen awake while open"), "keepAwake", false);
        card = card(content, Ui.t("关于", "About"));
        value(card, "Trames Android", BuildConfig.VERSION_NAME);
        value(card, Ui.t("开源许可", "License"), "GPL-3.0-or-later");
        TextView licenses =
                Ui.button(
                        this, Ui.t("第三方许可", "Third-party notices"), palette, false, this::licenses);
        card.addView(licenses);
    }

    private void preference(LinearLayout card, String text, String key, boolean fallback) {
        Switch toggle = new Switch(this);
        toggle.setText(text);
        toggle.setTextSize(14);
        toggle.setTextColor(palette.text);
        toggle.setMinHeight(Ui.dp(this, 52));
        toggle.setChecked(getSharedPreferences("appearance", 0).getBoolean(key, fallback));
        toggle.setOnCheckedChangeListener(
                (v, checked) -> {
                    getSharedPreferences("appearance", 0).edit().putBoolean(key, checked).apply();
                    root.setKeepScreenOn(
                            getSharedPreferences("appearance", 0).getBoolean("keepAwake", false));
                    for (View p : pages.values())
                        if (p instanceof TerminalPane) ((TerminalPane) p).applyPreferences();
                });
        card.addView(toggle);
    }

    private void licenses() {
        workspace.perform(
                () -> {
                    StringBuilder text = new StringBuilder();
                    for (String file :
                            new String[] {
                                "notices/Trames-GPL3.txt",
                                "notices/Rust-dependencies-NOTICES.txt",
                                "terminal/vendor/xterm-LICENSE.txt",
                                "terminal/vendor/addon-fit-LICENSE.txt",
                                "notices/musl-LICENSE.txt",
                                "notices/bionic-LICENSE.txt",
                                "notices/glibc-LICENSE.txt"
                            }) {
                        text.append("\n===== ")
                                .append(file.substring(file.lastIndexOf('/') + 1))
                                .append(" =====\n");
                        try (java.io.InputStream input = getAssets().open(file)) {
                            text.append(readText(input));
                        }
                    }
                    runOnUiThread(
                            () -> {
                                TextView view = Ui.text(this, text.toString(), 12, palette.text);
                                view.setTextIsSelectable(true);
                                Ui.pad(view, 20);
                                ScrollView scroll = new ScrollView(this);
                                scroll.addView(view);
                                new AlertDialog.Builder(this)
                                        .setTitle(Ui.t("第三方许可", "Third-party notices"))
                                        .setView(scroll)
                                        .setPositiveButton(Ui.t("完成", "Done"), null)
                                        .show();
                            });
                });
    }

    private String readText(java.io.InputStream input) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] bytes = new byte[8192];
        for (int n; (n = input.read(bytes)) != -1; ) out.write(bytes, 0, n);
        return out.toString("UTF-8");
    }

    private void create() {
        if (!workspace.ready || workspace.installing) return;
        discard(this::showCreate);
    }

    private void showCreate() {
        LinearLayout fields = Ui.column(this);
        Ui.pad(fields, 22);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint(Ui.t("环境名称", "Environment name"));
        input.setTextColor(palette.text);
        input.setText("Alpine");
        fields.addView(input);
        TextView caption =
                Ui.text(
                        this,
                        Ui.t("选择 ARM64 Linux 发行版", "Choose an ARM64 Linux distribution"),
                        13,
                        palette.muted);
        gap(fields, 18);
        fields.addView(caption);
        Spinner spinner = new Spinner(this);
        ArrayList<String> options = new ArrayList<>();
        for (int i = 0; i < workspace.images.length(); i++) {
            JSONObject image = workspace.images.optJSONObject(i);
            options.add(image.optString("name") + " · " + image.optString("version"));
        }
        options.add(Ui.t("导入 rootfs 压缩包…", "Import a rootfs archive…"));
        spinner.setAdapter(
                new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options));
        fields.addView(spinner);
        TextView detail =
                Ui.text(
                        this,
                        Ui.t(
                                "文件保存在应用的私有存储中。发行版将在创建时下载。",
                                "Files stay in the app’s private storage. The distribution is"
                                        + " downloaded when created."),
                        12,
                        palette.muted);
        gap(fields, 14);
        fields.addView(detail);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle(Ui.t("新建环境", "New environment"))
                        .setView(fields)
                        .setNegativeButton(Ui.t("取消", "Cancel"), null)
                        .setPositiveButton(Ui.t("创建", "Create"), null)
                        .create();
        dialog.setOnShowListener(
                d ->
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                                .setOnClickListener(
                                        v -> {
                                            String title = input.getText().toString().trim();
                                            if (title.isEmpty()) {
                                                input.setError(Ui.t("请输入环境名称", "Enter a name"));
                                                return;
                                            }
                                            int index = spinner.getSelectedItemPosition();
                                            dialog.dismiss();
                                            if (index == workspace.images.length()) {
                                                pendingName = title;
                                                Intent pick =
                                                        new Intent(Intent.ACTION_OPEN_DOCUMENT);
                                                pick.addCategory(Intent.CATEGORY_OPENABLE);
                                                pick.setType("*/*");
                                                startActivityForResult(pick, IMPORT_ROOTFS);
                                            } else
                                                workspace.create(
                                                        title,
                                                        workspace.images.optJSONObject(index),
                                                        null);
                                        }));
        dialog.show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request == IMPORT_FILE || request == EXPORT_FILE)
                && result == RESULT_OK
                && data != null
                && data.getData() != null) {
            transferFile(request, data.getData());
            return;
        }
        if (request == IMPORT_ROOTFS && result == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null && pendingName != null) workspace.create(pendingName, null, uri);
            pendingName = null;
        }
    }

    private void delete(JSONObject profile) {
        new AlertDialog.Builder(this)
                .setTitle(Ui.t("删除环境？", "Delete environment?"))
                .setMessage(
                        Ui.t("将删除「", "Delete “")
                                + profile.optString("name")
                                + Ui.t(
                                        "」及其中的软件和文件。其他环境会保留。",
                                        "” and its software and files. Other environments are"
                                                + " retained."))
                .setNegativeButton(Ui.t("取消", "Cancel"), null)
                .setPositiveButton(
                        Ui.t("删除", "Delete"),
                        (d, w) -> {
                            environment = "";
                            workspace.delete(profile.optString("id"));
                        })
                .show();
    }

    private void renderProgress() {
        progress.removeAllViews();
        progress.setVisibility(workspace.installing ? View.VISIBLE : View.GONE);
        if (!workspace.installing) return;
        progress.setBackgroundColor(palette.soft);
        progress.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        ProgressBar bar = new ProgressBar(this);
        progress.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView label =
                Ui.text(
                        this,
                        workspace.progress.isEmpty()
                                ? Ui.t("正在准备环境…", "Preparing environment…")
                                : workspace.progress,
                        13,
                        palette.text);
        label.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        progress.addView(label, new LinearLayout.LayoutParams(0, Ui.dp(this, 32), 1));
        if (workspace.canCancel()) {
            TextView cancel = Ui.text(this, Ui.t("取消", "Cancel"), 13, palette.accent);
            cancel.setOnClickListener(v -> workspace.cancelDownload());
            progress.addView(cancel);
        }
    }

    private LinearLayout scroll(LinearLayout container) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = Ui.column(this);
        Ui.pad(content, 22);
        scroll.addView(content);
        container.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return content;
    }

    private LinearLayout card(LinearLayout content, String title) {
        LinearLayout card = Ui.column(this);
        Ui.pad(card, 18);
        card.setBackground(Ui.shape(this, palette.card, palette.line, 12));
        TextView heading = Ui.text(this, title, 14, palette.text);
        heading.setTypeface(null, Typeface.BOLD);
        card.addView(heading);
        gap(card, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, Ui.dp(this, 18));
        content.addView(card, lp);
        return card;
    }

    private TextView value(LinearLayout card, String label, String value) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(this, 40));
        row.addView(
                Ui.text(this, label, 13, palette.muted), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Ui.text(this, value, 13, palette.text);
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        v.setMaxWidth(Ui.dp(this, 300));
        row.addView(v);
        card.addView(row);
        return v;
    }

    private EditText field(LinearLayout card, String label, String value, boolean numeric) {
        card.addView(Ui.text(this, label, 12, palette.muted));
        EditText edit = new EditText(this);
        edit.setTextColor(palette.text);
        edit.setTextSize(15);
        edit.setSingleLine(true);
        if (numeric) edit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edit.setText(value);
        edit.setTag(label);
        edit.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        edit.setBackground(Ui.shape(this, palette.background, palette.line, 7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 44));
        lp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 16));
        card.addView(edit, lp);
        edit.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int a, int c, int f) {}

                    public void onTextChanged(CharSequence s, int a, int b, int c) {
                        dirty = true;
                        editVersion++;
                        workspace.main.removeCallbacks(autosave);
                        workspace.main.postDelayed(autosave, 400);
                    }

                    public void afterTextChanged(Editable e) {}
                });
        return edit;
    }

    private void label(LinearLayout parent, String text) {
        TextView label = Ui.text(this, text, 11, palette.muted);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), 0, Ui.dp(this, 10));
        parent.addView(label);
    }

    private void gap(LinearLayout parent, int size) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(1, Ui.dp(this, size)));
    }

    private String imageName(String distribution) {
        switch (distribution) {
            case "alpine":
                return "Alpine Linux";
            case "debian":
                return "Debian";
            default:
                return Ui.t("自定义 Linux", "Custom Linux");
        }
    }

    private void dispose(View page) {
        if (page instanceof TerminalPane) ((TerminalPane) page).dispose();
        else if (page instanceof BrowserPane) ((BrowserPane) page).dispose();
    }

    @Override
    public boolean onKeyDown(int key, android.view.KeyEvent event) {
        if (event.isCtrlPressed() && event.isShiftPressed()) {
            if (key == android.view.KeyEvent.KEYCODE_T) {
                chooseTerminal();
                return true;
            }
            if (key == android.view.KeyEvent.KEYCODE_W && workspace.selected != null) {
                workspace.close(workspace.selected);
                return true;
            }
        }
        if (event.isCtrlPressed()
                && key == android.view.KeyEvent.KEYCODE_TAB
                && !workspace.tabs.isEmpty()) {
            int at = workspace.tabs.indexOf(workspace.selected);
            workspace.select(
                    workspace.tabs.get(
                            (at + (event.isShiftPressed() ? workspace.tabs.size() - 1 : 1))
                                    % workspace.tabs.size()));
            return true;
        }
        return super.onKeyDown(key, event);
    }
}
