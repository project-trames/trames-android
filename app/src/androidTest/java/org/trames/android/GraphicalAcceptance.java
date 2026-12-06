// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import org.json.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Real product browser tab displaying guest X11 over loopback noVNC. */
final class GraphicalAcceptance {
    private static BrowserPane find(View v) {
        if (v instanceof BrowserPane && v.isShown()) return (BrowserPane) v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                BrowserPane p = find(((ViewGroup) v).getChildAt(i));
                if (p != null) return p;
            }
        return null;
    }

    private static String js(Instrumentation test, BrowserPane pane, String source)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<String> value = new AtomicReference<>();
        test.runOnMainSync(
                () ->
                        pane.web.evaluateJavascript(
                                source,
                                v -> {
                                    value.set(v);
                                    ready.countDown();
                                }));
        if (!ready.await(5, TimeUnit.SECONDS)) throw new Exception("WebView JavaScript timeout");
        return value.get();
    }

    static void run(
            Instrumentation test, Activity activity, Bundle args, long terminalId, Bundle result)
            throws Exception {
        AtomicReference<BrowserPane> selected = new AtomicReference<>();
        test.runOnMainSync(
                () -> {
                    ((TramesApplication) activity.getApplication()).workspace.browser();
                    BrowserPane pane = find(activity.findViewById(android.R.id.content));
                    if (pane == null)
                        throw new IllegalStateException("Product browser tab missing");
                    selected.set(pane);
                    pane.navigate(args.getString("browser_url"));
                });
        BrowserPane pane = selected.get();
        long deadline = SystemClock.uptimeMillis() + 30000;
        boolean connected = false;
        String state = "";
        while (SystemClock.uptimeMillis() < deadline) {
            state =
                    js(
                            test,
                            pane,
                            "JSON.stringify({connected:document.documentElement.classList.contains('noVNC_connected'),url:location.href,title:document.title,status:document.querySelector('#noVNC_status')?.textContent,width:document.querySelector('canvas')?.width,height:document.querySelector('canvas')?.height})");
            Object decoded = new JSONTokener(state).nextValue();
            if (decoded instanceof String
                    && new JSONObject((String) decoded).optBoolean("connected")) {
                connected = true;
                break;
            }
            Thread.sleep(200);
        }
        result.putString("gui_web_state", state);
        if (!connected)
            throw new Exception("Guest desktop not connected in product WebView: " + state);
        String keyboard = args.getString("vnc_keyboard_text", "vnc-ok");
        boolean terminal = args.containsKey("vnc_keyboard_text");
        String clear =
                terminal
                        ? ""
                        : "r.sendKey(0xffe3,'ControlLeft',true);r.sendKey(0x61);r.sendKey(0xffe3,'ControlLeft',false);r.sendKey(0xff08);";
        js(
                test,
                pane,
                "import('./app/ui.js').then(m=>{let r=m.default.rfb;"
                        + clear
                        + "for(let c of "
                        + JSONObject.quote(keyboard)
                        + ")r.sendKey(c.charCodeAt(0));"
                        + (terminal ? "r.sendKey(0xff0d);" : "")
                        + "})");
        boolean input = false;
        deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline) {
            if (terminal) {
                String probe =
                        "v=; IFS= read -r v < /tmp/trames-vnc-input; [ \"$v\" = vnc-ok ] && printf"
                            + " 'TRAMES_VNC_%s\\n"
                            + "' INPUT_OK\n";
                NativeBridge.terminalInput(
                        args.getString("id"), terminalId, probe.getBytes(StandardCharsets.UTF_8));
                Thread.sleep(250);
                byte[] bytes = new byte[65536];
                int count = NativeBridge.terminalRead(args.getString("id"), terminalId, bytes);
                input =
                        count > 0
                                && new String(bytes, 0, count, StandardCharsets.UTF_8)
                                        .contains("\nTRAMES_VNC_INPUT_OK");
            } else {
                HttpURLConnection c =
                        (HttpURLConnection) new URL("http://127.0.0.1:6081/state").openConnection();
                c.setConnectTimeout(1000);
                c.setReadTimeout(1000);
                try (InputStream in = c.getInputStream()) {
                    input = "vnc-ok".equals(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                } finally {
                    c.disconnect();
                }
            }
            if (input) break;
            Thread.sleep(200);
        }
        result.putBoolean("gui_vnc_keyboard", input);
        Thread.sleep(500);
        Bitmap shot = test.getUiAutomation().takeScreenshot();
        if (shot == null) throw new Exception("Android screenshot unavailable");
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "acceptance");
        folder.mkdirs();
        try (OutputStream out = new FileOutputStream(new File(folder, "android-vnc.png"))) {
            shot.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        shot.recycle();
        if (!input) throw new Exception("VNC keyboard did not reach Linux application");
        result.putString("gui_android_screenshot", new File(folder, "android-vnc.png").getPath());
    }
}
