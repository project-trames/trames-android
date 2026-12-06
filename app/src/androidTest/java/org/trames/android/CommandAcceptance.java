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
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Diagnostics in an explicitly selected existing environment; never provisions an image; every
 * command must exit successfully.
 */
final class CommandAcceptance {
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
        JSONArray initial = NativeBridge.request("list").getJSONArray("environments");
        if ("debian".equals(arguments.getString("distribution"))) {
            for (int n = 0; n < initial.length(); n++) {
                JSONObject profile = initial.getJSONObject(n);
                if ("debian".equals(profile.getString("distribution"))) {
                    id = profile.getString("id");
                    break;
                }
            }
            if (id == null) {
                JSONArray images = NativeBridge.request("images").getJSONArray("images");
                String sha = null;
                for (int n = 0; n < images.length(); n++)
                    if ("debian".equals(images.getJSONObject(n).getString("distribution")))
                        sha = images.getJSONObject(n).getString("sha256");
                id =
                        NativeBridge.request(
                                        "create",
                                        "name",
                                        "Debian Geekbench",
                                        "distribution",
                                        "debian",
                                        "archive",
                                        arguments.getString("archive"),
                                        "sha256",
                                        sha)
                                .getString("id");
                result.putBoolean("created_environment", true);
            }
        }
        if (id == null) throw new IllegalArgumentException("Pass an existing environment id");
        result.putString("selected_environment", id);
        result.putInt("environments_initial", initial.length());
        JSONArray before = NativeBridge.request("list").getJSONArray("environments");
        result.putInt("environments_before", before.length());
        boolean found = false;
        for (int i = 0; i < before.length(); i++)
            found |= id.equals(before.getJSONObject(i).getString("id"));
        if (!found) throw new IllegalArgumentException("Environment does not exist");
        JSONObject original = null;
        for (int n = 0; n < before.length(); n++)
            if (id.equals(before.getJSONObject(n).getString("id")))
                original = before.getJSONObject(n);
        File backup =
                new File(
                        instrumentation.getTargetContext().getExternalFilesDir(null),
                        "acceptance/benchmark-profile.json");
        backup.getParentFile().mkdirs();
        if (backup.isFile()) {
            JSONObject saved =
                    new JSONObject(
                            new String(
                                    java.nio.file.Files.readAllBytes(backup.toPath()),
                                    StandardCharsets.UTF_8));
            if (!id.equals(saved.getString("id")))
                throw new IllegalStateException("Another benchmark profile requires restoration");
            update(saved, saved.getInt("cpus"), saved.getInt("memory_mib"));
            if (!backup.delete()) throw new IOException("Profile backup cleanup failed");
            original = saved;
        }
        if (Boolean.parseBoolean(arguments.getString("restore_only", "false"))) {
            result.putString("restored_profile", original.toString());
            return;
        }
        if (arguments.containsKey("cpus") || arguments.containsKey("memory_mib")) {
            java.nio.file.Files.write(
                    backup.toPath(), original.toString().getBytes(StandardCharsets.UTF_8));
            update(
                    original,
                    Integer.parseInt(arguments.getString("cpus", "" + original.getInt("cpus"))),
                    Integer.parseInt(
                            arguments.getString("memory_mib", "" + original.getInt("memory_mib"))));
        }
        result.putString("original_profile", original.toString());
        result.putString(
                "benchmark_profiles",
                NativeBridge.request("list").getJSONArray("environments").toString());
        long timeout = Long.parseLong(arguments.getString("timeout_seconds", "1800")) * 1000;
        if (timeout < 1000 || timeout > 21600000)
            throw new IllegalArgumentException("timeout_seconds must be 1–21600");
        long terminal = NativeBridge.request("open", "id", id).getLong("terminal");
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        try {
            JSONArray selected = new JSONArray(arguments.getString("commands"));
            String[] commands = new String[selected.length()];
            for (int n = 0; n < selected.length(); n++) commands[n] = selected.getString(n);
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
                long end = SystemClock.uptimeMillis() + timeout;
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
                    if (count > 0) {
                        transcript.write(buffer, 0, count);
                        Bundle chunk = new Bundle();
                        chunk.putString(
                                "guest_output",
                                new String(buffer, 0, count, StandardCharsets.UTF_8));
                        instrumentation.sendStatus(0, chunk);
                    }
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
                        File stop =
                                new File(
                                        instrumentation
                                                .getTargetContext()
                                                .getExternalFilesDir(null),
                                        "acceptance/command-stop");
                        if (stop.isFile()) {
                            stop.delete();
                            result.putBoolean("stopped_by_host", true);
                            throw new IllegalStateException("Diagnostic stopped by host");
                        }
                        if (state.optBoolean("paused")
                                || !java.util.Arrays.asList("starting", "running")
                                        .contains(state.optString("phase")))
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
            JSONArray after = NativeBridge.request("list").getJSONArray("environments");
            result.putInt("environments_after", after.length());
            if (after.length() != before.length())
                throw new IllegalStateException("Environment count changed");
            if (arguments.containsKey("browser_url"))
                GraphicalAcceptance.run(instrumentation, activity, arguments, terminal, result);
        } finally {
            result.putString("guest_transcript", transcript.toString("UTF-8"));
            result.putString("guest_status", NativeBridge.request("status", "id", id).toString());
            NativeBridge.request("close", "id", id, "terminal", terminal);
            NativeBridge.request("stop", "id", id);
            if (backup.isFile()) {
                update(original, original.getInt("cpus"), original.getInt("memory_mib"));
                if (!backup.delete()) throw new IOException("Profile backup cleanup failed");
                result.putString("restored_profile", original.toString());
            }
            instrumentation.runOnMainSync(
                    () ->
                            activity.getWindow()
                                    .clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        }
    }

    private static void update(JSONObject p, int cpus, int memory) throws Exception {
        NativeBridge.request(
                "update",
                "id",
                p.getString("id"),
                "name",
                p.getString("name"),
                "cpus",
                cpus,
                "memory_mib",
                memory,
                "shell",
                p.getString("shell"),
                "cwd",
                p.getString("cwd"));
    }
}
