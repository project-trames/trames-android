// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;

import org.json.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import javax.net.ssl.HttpsURLConnection;

/**
 * Diagnostics in an explicitly selected existing environment; never provisions an image; every
 * command must exit successfully.
 */
final class NetworkAcceptance {
    static void run(Instrumentation instrumentation, Bundle arguments, Bundle result)
            throws Exception {
        Activity activity =
                instrumentation.startActivitySync(
                        new Intent(instrumentation.getTargetContext(), MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.runOnMainSync(
                () -> {
                    activity.setTurnScreenOn(true);
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                });
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (true) {
            try {
                NativeBridge.request("images");
                break;
            } catch (Exception e) {
                if (SystemClock.uptimeMillis() > deadline) throw e;
                Thread.sleep(40);
            }
        }
        String id = arguments.getString("id");
        if (id == null) throw new IllegalArgumentException("Pass an existing environment id");
        JSONArray before = NativeBridge.request("list").getJSONArray("environments");
        result.putInt("environments_before", before.length());
        boolean found = false;
        for (int i = 0; i < before.length(); i++)
            found |= id.equals(before.getJSONObject(i).getString("id"));
        if (!found) throw new IllegalArgumentException("Environment does not exist");
        String url = "https://dl-cdn.alpinelinux.org/alpine/v3.22/main/aarch64/APKINDEX.tar.gz";
        JSONObject host = new JSONObject();
        try {
            host.put(
                    "addresses",
                    Arrays.toString(InetAddress.getAllByName("dl-cdn.alpinelinux.org")));
            HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(12000);
            try {
                host.put("status", connection.getResponseCode());
                long bytes = 0;
                byte[] chunk = new byte[65536];
                try (InputStream in = connection.getInputStream()) {
                    for (int count; (count = in.read(chunk)) != -1; ) bytes += count;
                }
                host.put("bytes", bytes);
            } finally {
                connection.disconnect();
            }
        } catch (Exception e) {
            host.put("error", e.toString());
        }
        result.putString("android_https", host.toString());
        Bundle step = new Bundle();
        step.putString("android_https", host.toString());
        instrumentation.sendStatus(0, step);
        long terminal = NativeBridge.request("open", "id", id).getLong("terminal");
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        try {
            String[] commands = {
                "date -u; cat /etc/resolv.conf; cat /etc/apk/repositories",
                "timeout 12 nslookup dl-cdn.alpinelinux.org",
                "timeout 30 wget -S -O /dev/null " + url,
                "timeout 120 apk --force-refresh --timeout 12 update"
            };
            if (arguments.containsKey("commands")) {
                JSONArray selected = new JSONArray(arguments.getString("commands"));
                commands = new String[selected.length()];
                for (int n = 0; n < selected.length(); n++) commands[n] = selected.getString(n);
            }
            JSONArray codes = new JSONArray();
            for (int index = 0; index < commands.length; index++) {
                String nonce = "trames-net-" + System.nanoTime() + "-" + index;
                byte[] input =
                        (commands[index]
                                        + "; result=$?; printf '\\n"
                                        + nonce
                                        + ":%s\\n' \"$result\"\n")
                                .getBytes(StandardCharsets.UTF_8);
                int sent = 0;
                long end = SystemClock.uptimeMillis() + 180000;
                String output = "";
                long nextStatus = 0;
                while (SystemClock.uptimeMillis() < end) {
                    if (sent < input.length)
                        sent +=
                                NativeBridge.terminalInput(
                                        id,
                                        terminal,
                                        Arrays.copyOfRange(input, sent, input.length));
                    int count = NativeBridge.terminalRead(id, terminal, buffer);
                    if (count > 0) transcript.write(buffer, 0, count);
                    output = transcript.toString("UTF-8");
                    int mark = output.indexOf("\n" + nonce + ":");
                    if (mark >= 0) {
                        int finish = output.indexOf('\n', mark + 1);
                        if (finish >= 0) {
                            codes.put(output.substring(mark + nonce.length() + 2, finish).trim());
                            break;
                        }
                    }
                    if (SystemClock.uptimeMillis() >= nextStatus) {
                        JSONObject state = NativeBridge.request("status", "id", id);
                        if (state.optBoolean("paused") || state.optString("phase").equals("failed"))
                            throw new IllegalStateException("Guest unavailable: " + state);
                        nextStatus = SystemClock.uptimeMillis() + 1000;
                    }
                    Thread.sleep(20);
                }
                if (codes.length() != index + 1)
                    throw new IllegalStateException("Guest command timeout " + index);
                Bundle update = new Bundle();
                update.putString("guest_command", commands[index]);
                update.putString("exit", codes.getString(index));
                instrumentation.sendStatus(0, update);
            }
            result.putString("guest_exit_codes", codes.toString());
            for (int index = 0; index < codes.length(); index++) {
                if (!"0".equals(codes.getString(index)))
                    throw new IllegalStateException("Guest command failed: " + commands[index]);
            }
            if (host.optInt("status") != 200 || host.optLong("bytes") <= 0)
                throw new IllegalStateException("Android HTTPS control failed: " + host);
            JSONArray after = NativeBridge.request("list").getJSONArray("environments");
            result.putInt("environments_after", after.length());
            if (after.length() != before.length())
                throw new IllegalStateException("Environment count changed");
        } finally {
            result.putString("guest_transcript", transcript.toString("UTF-8"));
            result.putString("guest_status", NativeBridge.request("status", "id", id).toString());
            NativeBridge.request("close", "id", id, "terminal", terminal);
            NativeBridge.request("stop", "id", id);
            instrumentation.runOnMainSync(
                    () ->
                            activity.getWindow()
                                    .clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        }
    }
}
