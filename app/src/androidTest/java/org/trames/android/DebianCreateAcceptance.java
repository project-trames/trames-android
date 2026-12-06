// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;

import org.json.*;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;

/** Exercise the product's actual pinned-image import and Debian provisioning. */
final class DebianCreateAcceptance {
    static void stage(Instrumentation test, String value) {
        Bundle b = new Bundle();
        b.putString("debian_stage", value);
        test.sendStatus(0, b);
    }

    static String digest(File f) throws Exception {
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) != -1) h.update(b, 0, n);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : h.digest()) out.append(String.format("%02x", b));
        return out.toString();
    }

    static void run(Instrumentation test, Bundle args, Bundle result) throws Exception {
        long until = SystemClock.uptimeMillis() + 15000;
        JSONArray images;
        while (true) {
            try {
                images = NativeBridge.request("images").getJSONArray("images");
                break;
            } catch (Exception e) {
                if (SystemClock.uptimeMillis() > until) throw e;
                Thread.sleep(40);
            }
        }
        JSONObject image = null;
        for (int i = 0; i < images.length(); i++)
            if ("debian".equals(images.getJSONObject(i).getString("distribution")))
                image = images.getJSONObject(i);
        if (image == null) throw new IllegalStateException("Debian image missing");
        String expected = image.getString("sha256");
        File archive =
                new File(test.getTargetContext().getCacheDir(), "debian-create-acceptance.tar.gz");
        if (!archive.isFile() || !expected.equals(digest(archive))) {
            stage(test, "downloading pinned Debian image");
            HttpURLConnection c =
                    (HttpURLConnection) new URL(image.getString("url")).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            try {
                if (c.getResponseCode() != 200)
                    throw new IOException("Debian download HTTP " + c.getResponseCode());
                try (InputStream in = c.getInputStream();
                        OutputStream out = new FileOutputStream(archive)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) != -1) out.write(b, 0, n);
                }
            } finally {
                c.disconnect();
            }
        }
        if (!expected.equals(digest(archive)))
            throw new IOException("Debian archive checksum mismatch");
        String packages = args.getString("packages", "standard"),
                boot = args.getString("boot", "shell");
        stage(test, "creating Debian: " + packages + " / " + boot);
        String id =
                NativeBridge.request(
                                "create",
                                "name",
                                args.getString("name", "Debian 创建验证"),
                                "distribution",
                                "debian",
                                "archive",
                                archive.getPath(),
                                "sha256",
                                expected,
                                "packages",
                                packages,
                                "boot",
                                boot)
                        .getString("id");
        result.putString("created_environment", id);
        result.putString("created_packages", packages);
        result.putString("created_boot", boot);
        stage(test, "environment published; checking installed packages");
        Bundle command = new Bundle();
        command.putString("id", id);
        command.putString("timeout_seconds", "600");
        String installed =
                switch (packages) {
                    case "minimal" -> "base-files";
                    case "standard" ->
                            "ca-certificates curl wget git openssh-client nano vim-tiny less procps"
                                + " psmisc iproute2 iputils-ping bind9-dnsutils netcat-openbsd"
                                + " rsync unzip zip xz-utils file bash-completion tzdata";
                    case "development" ->
                            "ca-certificates curl wget git openssh-client nano vim-tiny less procps"
                                + " psmisc iproute2 iputils-ping bind9-dnsutils netcat-openbsd"
                                + " rsync unzip zip xz-utils file bash-completion tzdata"
                                + " build-essential pkgconf python3 python3-venv python3-pip cmake"
                                + " ninja-build";
                    default -> throw new IllegalArgumentException("Unknown package profile");
                };
        if (boot.equals("systemd")) installed += " systemd dbus";
        String[] commands = {
            "cat /etc/resolv.conf && getent ahostsv4 deb.debian.org",
            "(for p in "
                    + installed
                    + "; do status=$(dpkg-query -W -f='${Status}' \"$p\") && test \"$status\" ="
                    + " 'install ok installed' || exit 1; printf '%s: %s\\n"
                    + "' \"$p\" \"$status\"; done) && printf 'DEBIAN_CREATE_OK\\n"
                    + "'"
        };
        command.putString(
                "commands", args.getString("commands", new JSONArray(commands).toString()));
        CommandAcceptance.run(test, command, result);
    }
}
