// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.WebView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** On-demand real touch input against an explicitly selected existing environment. */
final class ReleaseScrollAcceptance {
  private final Instrumentation test;
  private Activity activity;

  private ReleaseScrollAcceptance(Instrumentation test) {
    this.test = test;
  }

  private View tagged(View view, String tag) {
    if (!view.isShown()) return null;
    if (tag.equals(view.getTag())) return view;
    if (view instanceof ViewGroup)
      for (int n = 0; n < ((ViewGroup) view).getChildCount(); n++) {
        View found = tagged(((ViewGroup) view).getChildAt(n), tag);
        if (found != null) return found;
      }
    return null;
  }

  private WebView web(View view) {
    if (!view.isShown()) return null;
    if (view instanceof WebView) return (WebView) view;
    if (view instanceof ViewGroup)
      for (int n = 0; n < ((ViewGroup) view).getChildCount(); n++) {
        WebView found = web(((ViewGroup) view).getChildAt(n));
        if (found != null) return found;
      }
    return null;
  }

  // The phone can open straight into the selected profile. A wide layout
  // shows both panes. Resolve the exact requested profile on every refresh.
  private void openTerminal(String id) throws Exception {
    long end = SystemClock.uptimeMillis() + 15000;
    while (SystemClock.uptimeMillis() < end) {
      AtomicReference<Boolean> opened = new AtomicReference<>(false);
      test.runOnMainSync(
          () -> {
            View root = activity.findViewById(android.R.id.content);
            View details = tagged(root, "details-" + id);
            if (details != null) {
              View open = tagged(details, "open-environment");
              if (open != null && open.isEnabled()) opened.set(open.performClick());
              return;
            }
            for (String tag : new String[] {"environment-" + id, "all-environments", "open-manager"}) {
              View action = tagged(root, tag);
              if (action != null && action.isEnabled()) {
                action.performClick();
                return;
              }
            }
          });
      if (opened.get()) return;
      Thread.sleep(100);
    }
    throw new IllegalStateException("Could not open the selected environment");
  }

  private String js(String source) throws Exception {
    AtomicReference<String> value = new AtomicReference<>();
    CountDownLatch done = new CountDownLatch(1);
    test.runOnMainSync(
        () -> {
          WebView terminal = web(activity.findViewById(android.R.id.content));
          if (terminal == null) {
            done.countDown();
            return;
          }
          terminal.evaluateJavascript(
              source,
              result -> {
                value.set(result);
                done.countDown();
              });
        });
    if (!done.await(5, TimeUnit.SECONDS))
      throw new IllegalStateException("Terminal did not respond");
    return value.get();
  }

  private String text() throws Exception {
    return new JSONArray("[" + js("trames.text()") + "]").getString(0);
  }

  private void screenshot(File folder, String name) throws Exception {
    Bitmap image = test.getUiAutomation().takeScreenshot();
    if (image == null) throw new IllegalStateException("No native screenshot");
    try (FileOutputStream stream = new FileOutputStream(new File(folder, name))) {
      image.compress(Bitmap.CompressFormat.PNG, 100, stream);
    } finally {
      image.recycle();
    }
  }

  static void run(Instrumentation test, Bundle arguments, Bundle result) throws Exception {
    new ReleaseScrollAcceptance(test).execute(arguments, result);
  }

  private void execute(Bundle arguments, Bundle result) throws Exception {
    String id = arguments.getString("id"), token = arguments.getString("qa_token");
    if (id == null || token == null)
      throw new IllegalArgumentException("Explicit environment and token required");
    JSONArray environments = NativeBridge.request("list").getJSONArray("environments");
    boolean found = false;
    for (int n = 0; n < environments.length(); n++)
      found |= id.equals(environments.getJSONObject(n).getString("id"));
    if (!found) throw new IllegalArgumentException("Unknown existing environment");
    activity =
        test.startActivitySync(
            new Intent(test.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    test.waitForIdleSync();
    File folder =
        new File(test.getTargetContext().getExternalFilesDir(null), "acceptance/release-scroll");
    if (!folder.mkdirs() && !folder.isDirectory())
      throw new IllegalStateException("No evidence directory");
    try {
      openTerminal(id);
      long deadline = SystemClock.uptimeMillis() + 30000;
      while (!"\"object\"".equals(js("typeof window.trames"))) {
        if (SystemClock.uptimeMillis() > deadline)
          throw new IllegalStateException("Terminal startup timeout");
        Thread.sleep(100);
      }
      js(
          "trames.focus();trames.key("
              + JSONObject.quote(
                  "for i in $(seq 1 160); do printf 'QA-ROW-%03d\\n"
                      + "' \"$i\"; done; printf 'QA-END\\n"
                      + "'\n")
              + ")");
      while (!text().contains("QA-ROW-160\nQA-END")) {
        if (SystemClock.uptimeMillis() > deadline)
          throw new IllegalStateException("160 real output rows did not arrive");
        Thread.sleep(100);
      }
      test.runOnMainSync(
          () -> activity.getWindow().getInsetsController().hide(WindowInsets.Type.ime()));
      Thread.sleep(300);
      String before = text();
      screenshot(folder, "scroll-before.png");
      int[] box = new int[4];
      test.runOnMainSync(
          () -> {
            WebView terminal = web(activity.findViewById(android.R.id.content));
            if (terminal == null) return;
            int[] origin = new int[2];
            terminal.getLocationOnScreen(origin);
            box[0] = origin[0];
            box[1] = origin[1];
            box[2] = terminal.getWidth();
            box[3] = terminal.getHeight();
          });
      if (box[2] <= 0 || box[3] <= 0)
        throw new IllegalStateException("Terminal not visible for touch input");
      float x = box[0] + box[2] * .5f, from = box[1] + box[3] * .3f, to = box[1] + box[3] * .8f;
      long down = SystemClock.uptimeMillis();
      for (int step = 0; step <= 20; step++) {
        int action =
            step == 0
                ? MotionEvent.ACTION_DOWN
                : step == 20 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
        MotionEvent event =
            MotionEvent.obtain(
                down, SystemClock.uptimeMillis(), action, x, from + (to - from) * step / 20f, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
          if (!test.getUiAutomation().injectInputEvent(event, true))
            throw new IllegalStateException("Native touch injection failed");
        } finally {
          event.recycle();
        }
        Thread.sleep(15);
      }
      Thread.sleep(300);
      String after = text();
      screenshot(folder, "scroll-after.png");
      boolean changed = !before.equals(after) && after.contains("QA-ROW-");
      boolean focus =
          "true".equals(js("document.activeElement.classList.contains('xterm-helper-textarea')"));
      if (!changed || !focus)
        throw new IllegalStateException(
            "Touch scrolling/focus failed: changed=" + changed + ", focus=" + focus);
      JSONObject assertions =
          new JSONObject()
              .put("real_touch_gesture", true)
              .put("viewport_changed", changed)
              .put("keyboard_focus_retained", focus);
      result.putString(
          "release_qa_json",
          new JSONObject()
              .put("id", "ux.android-terminal-scroll")
              .put("token", token)
              .put("status", "completed")
              .put("assertions", assertions)
              .put("before", before)
              .put("after", after)
              .toString());
    } finally {
      NativeBridge.request("stop", "id", id);
    }
  }
}
