// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;

import org.json.*;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

/** Explicit test-owned prepared images and product boot modes; no alternate runtime. */
final class EnvironmentAcceptance {
    static void run(Instrumentation test, Bundle args, Bundle result) throws Exception {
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
        String id = args.getString("id");
        if (id == null) {
            id =
                    NativeBridge.request(
                                    "create",
                                    "name",
                                    args.getString("name"),
                                    "distribution",
                                    "debian",
                                    "archive",
                                    args.getString("archive"),
                                    "sha256",
                                    args.getString("sha256"),
                                    "packages",
                                    "minimal",
                                    "boot",
                                    "shell")
                            .getString("id");
            result.putString("created_environment", id);
        }
        if (args.containsKey("boot")
                || args.containsKey("cpus")
                || args.containsKey("memory_mib")) {
            JSONObject document =
                    NativeBridge.request("config", "id", id).getJSONObject("document");
            if (args.containsKey("boot"))
                document.getJSONObject("boot").put("mode", args.getString("boot"));
            JSONObject resources = document.getJSONObject("resources");
            if (args.containsKey("cpus"))
                resources.put("cpus", Integer.parseInt(args.getString("cpus")));
            if (args.containsKey("memory_mib")) {
                String memory = args.getString("memory_mib") + "MiB";
                resources.put("memory", memory);
                resources.put("memory_limit", memory);
            }
            NativeBridge.request("configure", "id", id, "document", document);
        }
        result.putString("selected_environment", id);
        if (Boolean.parseBoolean(args.getString("shutdown", "false"))) {
            long terminal = NativeBridge.request("open", "id", id).getLong("terminal");
            String command =
                    "test \"$(cat /proc/1/comm)\" = systemd && printf 'SYSTEMD_%s\\n"
                            + "' READY_FOR_POWEROFF && systemctl poweroff\n";
            byte[] bytes = command.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            int sent = 0;
            long until = SystemClock.uptimeMillis() + 90000;
            java.io.ByteArrayOutputStream transcript = new java.io.ByteArrayOutputStream();
            boolean stopped = false;
            while (SystemClock.uptimeMillis() < until) {
                if (sent < bytes.length)
                    sent +=
                            NativeBridge.terminalInput(
                                    id,
                                    terminal,
                                    java.util.Arrays.copyOfRange(bytes, sent, bytes.length));
                byte[] buffer = new byte[65536];
                int count = NativeBridge.terminalRead(id, terminal, buffer);
                if (count > 0) transcript.write(buffer, 0, count);
                String phase = NativeBridge.request("status", "id", id).getString("phase");
                if (phase.equals("stopped")) {
                    stopped = true;
                    break;
                }
                if (phase.equals("failed")) break;
                Thread.sleep(100);
            }
            String text = transcript.toString("UTF-8");
            result.putString("shutdown_transcript", text);
            result.putBoolean("shutdown_stopped", stopped);
            result.putString("shutdown_state", NativeBridge.request("status", "id", id).toString());
            if (!stopped || !text.contains("SYSTEMD_READY_FOR_POWEROFF"))
                throw new Exception("Guest systemd did not power off normally");
            result.putBoolean("systemd_poweroff", true);
        }
        if (args.containsKey("commands")) {
            Bundle commands = new Bundle(args);
            commands.putString("id", id);
            CommandAcceptance.run(test, commands, result);
        }
        if (args.containsKey("exports")) {
            File output = new File(test.getTargetContext().getExternalFilesDir(null), "acceptance");
            if (!output.isDirectory() && !output.mkdirs())
                throw new Exception("Cannot create artifact directory");
            JSONArray names = new JSONArray(args.getString("exports"));
            for (int i = 0; i < names.length(); i++) {
                String name = names.getString(i);
                File stage =
                        new File(
                                test.getTargetContext().getCacheDir(),
                                "transfer-" + UUID.randomUUID());
                Files.createFile(stage.toPath());
                NativeBridge.request(
                        "export_file", "id", id, "name", name, "stage", stage.getPath());
                Files.copy(
                        stage.toPath(),
                        new File(output, name).toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (Boolean.parseBoolean(args.getString("inline_exports", "false"))) {
                    result.putString(
                            "export_data_" + name,
                            android.util.Base64.encodeToString(
                                    Files.readAllBytes(new File(output, name).toPath()),
                                    android.util.Base64.NO_WRAP));
                }
                Files.delete(stage.toPath());
            }
            result.putString("exported_artifacts", names.toString());
        }
    }
}
