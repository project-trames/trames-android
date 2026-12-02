// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.webkit.WebView;
import android.widget.*;

import org.json.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Real target app UID, HTTP image install, Android views, WebView terminal and the full selected
 * Runtime. No shell/root guest runner substitutes for it.
 */
final class WorkspaceAcceptance {
    interface Check {
        boolean ready() throws Exception;
    }

    interface Main<T> {
        T get() throws Exception;
    }

    private final Instrumentation instrumentation;
    private Activity activity;
    private String id;
    private File artifacts;
    private final JSONArray checks = new JSONArray();

    private WorkspaceAcceptance(Instrumentation instrumentation) {
        this.instrumentation = instrumentation;
    }

    static void run(Instrumentation instrumentation, Bundle arguments, Bundle result)
            throws Exception {
        WorkspaceAcceptance test = new WorkspaceAcceptance(instrumentation);
        try {
            test.execute(arguments, result);
        } finally {
            result.putString("application_checks", test.checks.toString());
            if (test.id != null) result.putString("environment_id", test.id);
            if (test.artifacts != null)
                result.putString("artifacts", test.artifacts.getAbsolutePath());
        }
    }

    private <T> T main(Main<T> call) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(
                () -> {
                    try {
                        result.set(call.get());
                    } catch (Exception e) {
                        failure.set(e);
                    }
                });
        if (failure.get() != null) throw failure.get();
        return result.get();
    }

    private void until(String description, long timeout, Check check) throws Exception {
        long end = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < end) {
            if (check.ready()) {
                checks.put(description);
                Bundle step = new Bundle();
                step.putString("step", description);
                instrumentation.sendStatus(0, step);
                return;
            }
            Thread.sleep(40);
        }
        throw new IllegalStateException("Timeout: " + description);
    }

    private void clickTag(String tag) throws Exception {
        main(
                () -> {
                    View view = visibleTag(activity.findViewById(android.R.id.content), tag);
                    if (view == null) throw new IllegalStateException("Missing UI action " + tag);
                    view.performClick();
                    return null;
                });
    }

    private View visibleTag(View view, String tag) {
        if (!view.isShown()) return null;
        if (tag.equals(view.getTag())) return view;
        if (view instanceof ViewGroup)
            for (int n = 0; n < ((ViewGroup) view).getChildCount(); n++) {
                View match = visibleTag(((ViewGroup) view).getChildAt(n), tag);
                if (match != null) return match;
            }
        return null;
    }

    private void click(String... titles) throws Exception {
        until(
                "UI action " + titles[0],
                5000,
                () -> {
                    AccessibilityNodeInfo root =
                            instrumentation.getUiAutomation().getRootInActiveWindow();
                    if (root == null) return false;
                    for (String title : titles)
                        for (AccessibilityNodeInfo node :
                                root.findAccessibilityNodeInfosByText(title)) {
                            if (node.getText() != null
                                    && !node.getText().toString().contains(title)) continue;
                            for (AccessibilityNodeInfo target = node;
                                    target != null;
                                    target = target.getParent())
                                if (target.isClickable())
                                    return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        }
                    return false;
                });
    }

    private AccessibilityNodeInfo edit(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && "android.widget.EditText".contentEquals(node.getClassName()))
            return node;
        for (int n = 0; n < node.getChildCount(); n++) {
            AccessibilityNodeInfo found = edit(node.getChild(n));
            if (found != null) return found;
        }
        return null;
    }

    private WebView terminal(View view) {
        if (!view.isShown()) return null;
        if (view instanceof WebView && ((WebView) view).getSettings().getBlockNetworkLoads())
            return (WebView) view;
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                WebView result = terminal(((ViewGroup) view).getChildAt(i));
                if (result != null) return result;
            }
        return null;
    }

    private String javascript(String script) throws Exception {
        CountDownLatch complete = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        main(
                () -> {
                    WebView web = terminal(activity.findViewById(android.R.id.content));
                    if (web == null) throw new IllegalStateException("No visible terminal");
                    web.evaluateJavascript(
                            script,
                            value -> {
                                result.set(value);
                                complete.countDown();
                            });
                    return null;
                });
        if (!complete.await(5, TimeUnit.SECONDS))
            throw new IllegalStateException("WebView did not answer");
        return result.get();
    }

    private String text() throws Exception {
        return new JSONArray("[" + javascript("trames.text()") + "]").getString(0);
    }

    private void command(String command) throws Exception {
        javascript("trames.key(" + JSONObject.quote(command + "\n") + ")");
    }

    private void screenshot(String name) throws Exception {
        instrumentation.waitForIdleSync();
        Thread.sleep(650);
        Bitmap image = instrumentation.getUiAutomation().takeScreenshot();
        if (image == null) throw new IOException("No screenshot");
        try (FileOutputStream file = new FileOutputStream(new File(artifacts, name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, file);
        } finally {
            image.recycle();
        }
    }

    private JSONObject profile(String name) throws Exception {
        JSONArray profiles = NativeBridge.request("list").getJSONArray("environments");
        for (int n = 0; n < profiles.length(); n++) {
            JSONObject profile = profiles.getJSONObject(n);
            if (name.equals(profile.getString("name"))) return profile;
        }
        return null;
    }

    private void manager() throws Exception {
        boolean button =
                main(
                        () ->
                                activity.findViewById(android.R.id.content)
                                                .findViewWithTag("open-manager")
                                        != null);
        if (button) clickTag("open-manager");
    }

    private EditText nameField() {
        View content = activity.findViewById(android.R.id.content);
        EditText view = content.findViewWithTag("名称");
        return view == null ? content.findViewWithTag("Name") : view;
    }

    private boolean containsText(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText()))
            return true;
        if (view instanceof ViewGroup)
            for (int n = 0; n < ((ViewGroup) view).getChildCount(); n++)
                if (containsText(((ViewGroup) view).getChildAt(n), value)) return true;
        return false;
    }

    private void execute(Bundle arguments, Bundle result) throws Exception {
        Context context = instrumentation.getTargetContext();
        artifacts = new File(context.getExternalFilesDir(null), "acceptance");
        if (!artifacts.mkdirs() && !artifacts.isDirectory())
            throw new IOException("Cannot create artifact directory");
        Intent launch =
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = instrumentation.startActivitySync(launch);
        final int originalOrientation = main(() -> activity.getRequestedOrientation());
        main(
                () -> {
                    activity.setTurnScreenOn(true);
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    return null;
                });
        until(
                "activity visible",
                10000,
                () ->
                        main(
                                () ->
                                        activity.getWindow().getDecorView().isShown()
                                                && activity.hasWindowFocus()));
        String environmentName = "验收 " + System.currentTimeMillis() + " 😀";
        try {
            until(
                    "application initialized",
                    15000,
                    () -> {
                        try {
                            return NativeBridge.request("images").getJSONArray("images").length()
                                    == 2;
                        } catch (Exception e) {
                            return false;
                        }
                    });
            if ("catalog".equals(arguments.getString("suite"))) {
                result.putString(
                        "environments",
                        NativeBridge.request("list").getJSONArray("environments").toString());
                return;
            }
            screenshot("workspace-empty");
            manager();
            // Narrow displays initially show the list; wider displays keep it alongside detail.
            clickTag("create-environment");
            click("Debian 13");
            click("Alpine");
            until(
                    "create dialog",
                    5000,
                    () -> {
                        AccessibilityNodeInfo input =
                                edit(instrumentation.getUiAutomation().getRootInActiveWindow());
                        if (input == null) return false;
                        Bundle value = new Bundle();
                        value.putCharSequence(
                                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                                environmentName);
                        return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value);
                    });
            click("创建", "Create");
            until(
                    "real Alpine install and UTF-8 profile",
                    120000,
                    () -> {
                        JSONObject profile = profile(environmentName);
                        if (profile == null) return false;
                        id = profile.getString("id");
                        return true;
                    });
            until(
                    "environment UI",
                    10000,
                    () ->
                            main(
                                    () ->
                                            containsText(
                                                            activity.findViewById(
                                                                    android.R.id.content),
                                                            environmentName)
                                                    && activity.findViewById(android.R.id.content)
                                                                    .findViewWithTag(
                                                                            "open-environment")
                                                            != null));
            screenshot("environment-overview");
            clickTag("open-environment");
            until(
                    "offline xterm ready",
                    20000,
                    () -> {
                        try {
                            return "\"object\"".equals(javascript("typeof window.trames"));
                        } catch (Exception e) {
                            return false;
                        }
                    });
            command(
                    "printf '\\n"
                            + "android-%s\\n"
                            + "' ready; uname -m; echo persisted-on-android >"
                            + " /root/.trames-acceptance");
            until(
                    "native shell displayed through WebView",
                    15000,
                    () -> text().contains("android-ready") && text().contains("aarch64"));
            screenshot("terminal-portrait");
            clickTag("session-actions");
            click("新建终端", "New terminal");
            until(
                    "second terminal",
                    10000,
                    () ->
                            NativeBridge.request("status", "id", id)
                                            .getJSONArray("terminals")
                                            .length()
                                    == 2);
            Thread.sleep(500);
            command("cat /root/.trames-acceptance; printf '\\nshared-%s\\n' ready");
            until(
                    "two terminals share guest files",
                    10000,
                    () ->
                            text().contains("shared-ready")
                                    && text().contains("persisted-on-android"));
            javascript("trames.focus()");
            // Character mode must preserve ASCII key events despite the phone's
            // currently selected Chinese IME. Do not change the user's IME.
            instrumentation.sendStringSync("printf '\\ndirect-%s\\n' keys\n");
            until("direct Android key events", 10000, () -> text().contains("direct-keys"));
            clickTag("terminal-input-mode");
            main(
                    () -> {
                        WebView web = terminal(activity.findViewById(android.R.id.content));
                        web.requestFocus();
                        ((android.view.inputmethod.InputMethodManager)
                                        context.getSystemService(Context.INPUT_METHOD_SERVICE))
                                .showSoftInput(web, 0);
                        return null;
                    });
            until(
                    "IME visible",
                    7000,
                    () ->
                            main(
                                    () ->
                                            activity.getWindow()
                                                    .getDecorView()
                                                    .getRootWindowInsets()
                                                    .isVisible(WindowInsets.Type.ime())));
            android.view.inputmethod.EditorInfo attributes =
                    new android.view.inputmethod.EditorInfo();
            android.view.inputmethod.InputConnection connection =
                    main(
                            () ->
                                    terminal(activity.findViewById(android.R.id.content))
                                            .onCreateInputConnection(attributes));
            if (connection == null
                    || (attributes.inputType & android.text.InputType.TYPE_MASK_CLASS)
                            != android.text.InputType.TYPE_CLASS_TEXT)
                throw new IllegalStateException("Text mode did not retain a text input connection");
            Handler inputHandler = connection.getHandler();
            if (inputHandler == null) inputHandler = new Handler(Looper.getMainLooper());
            CountDownLatch committed = new CountDownLatch(1);
            inputHandler.post(
                    () -> {
                        connection.setComposingText("候选", 1);
                        connection.setComposingText("中文😀", 1);
                        connection.commitText("中文😀", 1);
                        committed.countDown();
                    });
            if (!committed.await(5, TimeUnit.SECONDS))
                throw new IllegalStateException("IME callback did not finish");
            until("Chinese and emoji composition committed", 10000, () -> text().contains("中文😀"));
            command("\u0015printf '\\ntext-%s\\n' '中文😀'");
            until("UTF-8 text reaches guest shell", 10000, () -> text().contains("text-中文😀"));
            screenshot("terminal-text-input");
            clickTag("terminal-input-mode");
            Thread.sleep(500);
            JSONObject size = new JSONObject(javascript("trames.size()"));
            String expected = "geometry-" + size.getInt("rows") + " " + size.getInt("columns");
            command("printf '\\ngeometry-%s\\n' \"$(stty size)\"");
            until("PTY follows keyboard viewport", 10000, () -> text().contains(expected));
            main(
                    () -> {
                        activity.getWindow().getInsetsController().hide(WindowInsets.Type.ime());
                        return null;
                    });
            main(
                    () -> {
                        activity.moveTaskToBack(true);
                        return null;
                    });
            until(
                    "background pauses execution",
                    5000,
                    () -> NativeBridge.request("status", "id", id).getBoolean("paused"));
            context.startActivity(
                    new Intent(context, MainActivity.class)
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            until(
                    "foreground resumes execution",
                    10000,
                    () -> !NativeBridge.request("status", "id", id).getBoolean("paused"));
            command("printf '\\nresume-%s\\n' ready");
            until("session survives background", 10000, () -> text().contains("resume-ready"));
            manager();
            clickTag("stop-environment");
            click("停止", "Stop");
            until(
                    "clean source shutdown",
                    15000,
                    () ->
                            "stopped"
                                    .equals(
                                            NativeBridge.request("status", "id", id)
                                                    .getString("phase")));
            click("配置", "Configuration");
            main(
                    () -> {
                        EditText input = nameField();
                        if (input == null) throw new IllegalStateException("No configuration form");
                        input.setText("自动保存的名称 😀");
                        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                        return null;
                    });
            until(
                    "landscape editor keeps draft",
                    10000,
                    () ->
                            main(
                                    () ->
                                            activity.getResources().getConfiguration().orientation
                                                            == Configuration.ORIENTATION_LANDSCAPE
                                                    && nameField() != null
                                                    && "自动保存的名称 😀"
                                                            .contentEquals(nameField().getText())));
            screenshot("environment-landscape");
            main(
                    () -> {
                        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                        return null;
                    });
            until(
                    "portrait editor keeps draft",
                    10000,
                    () ->
                            main(
                                    () ->
                                            activity.getResources().getConfiguration().orientation
                                                            == Configuration.ORIENTATION_PORTRAIT
                                                    && nameField() != null
                                                    && "自动保存的名称 😀"
                                                            .contentEquals(nameField().getText())));
            click("完成", "Done");
            until("configuration autosaved", 10000, () -> {
                JSONObject saved = profile("自动保存的名称 😀");
                return saved != null && id.equals(saved.optString("id"));
            });
            manager();
            clickTag("open-environment");
            Thread.sleep(800);
            command(
                    "cat /root/.trames-acceptance; rm /root/.trames-acceptance; printf '\\n"
                            + "reopen-%s\\n"
                            + "' ready");
            until(
                    "persistent store survives restart",
                    15000,
                    () ->
                            text().contains("persisted-on-android")
                                    && text().contains("reopen-ready"));
            screenshot("terminal-reopened");
            NativeBridge.request("stop", "id", id);
            if ("true".equals(arguments.getString("keep"))) {
                NativeBridge.request(
                        "update",
                        "id",
                        id,
                        "name",
                        "Alpine",
                        "cpus",
                        2,
                        "memory_mib",
                        512,
                        "shell",
                        "",
                        "cwd",
                        "");
            } else {
                NativeBridge.request("delete", "id", id);
                id = null;
            }
            result.putString("application_checks", checks.toString());
            result.putString("artifacts", artifacts.getAbsolutePath());
            result.putString("device", android.os.Build.MODEL);
            result.putInt("sdk", android.os.Build.VERSION.SDK_INT);
        } catch (Exception failure) {
            try {
                result.putString("terminal_at_failure", text());
                screenshot("failure");
            } catch (Exception diagnostic) {
                failure.addSuppressed(diagnostic);
            }
            throw failure;
        } finally {
            main(
                    () -> {
                        activity.setRequestedOrientation(originalOrientation);
                        activity.setTurnScreenOn(false);
                        activity.getWindow()
                                .clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        return null;
                    });
            if (id != null) {
                try {
                    NativeBridge.request("stop", "id", id);
                    if (!"true".equals(arguments.getString("keep"))) {
                        NativeBridge.request("delete", "id", id);
                        id = null;
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }
}
