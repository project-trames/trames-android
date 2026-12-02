// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;

/** Product control/state only. Runtime owns execution, PTYs and durable guest files. */
final class Workspace {
    interface Listener {
        void changed(String event);
    }

    interface Work {
        void run() throws Exception;
    }

    static final class Tab {
        final String key = UUID.randomUUID().toString();
        final String environment;
        final long terminal;
        final boolean browser;
        String title;

        Tab(String environment, long terminal, String title, boolean browser) {
            this.environment = environment;
            this.terminal = terminal;
            this.title = title;
            this.browser = browser;
        }
    }

    final Application application;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService workers = Executors.newFixedThreadPool(2);
    final ArrayList<Tab> tabs = new ArrayList<>();
    JSONArray profiles = new JSONArray(), images = new JSONArray();
    Tab selected;
    Listener listener;
    boolean ready, installing;
    String progress = "", failure = "", selectedEnvironment = "";
    private volatile boolean cancelDownload;
    private volatile boolean downloading;
    private final Map<String, CompletableFuture<Void>> controls = new HashMap<>();
    final Set<String> stopping = new HashSet<>();

    Workspace(Application application) {
        this.application = application;
        perform(
                () -> {
                    cleanInterruptedImports();
                    NativeBridge.request(
                            "initialize",
                            "root",
                            new File(application.getFilesDir(), "Trames").getPath(),
                            "cache",
                            new File(application.getCacheDir(), "rootfs").getPath());
                    JSONArray data = NativeBridge.request("images").getJSONArray("images");
                    JSONArray profiles = NativeBridge.request("list").getJSONArray("environments");
                    main.post(
                            () -> {
                                this.images = data;
                                this.profiles = profiles;
                                ready = true;
                                changed("ready");
                            });
                });
    }

    private void cleanInterruptedImports() throws IOException {
        File environments = new File(application.getFilesDir(), "Trames/environments");
        File[] entries = environments.listFiles();
        if (entries != null)
            for (File entry : entries) {
                if (entry.isDirectory()
                        && entry.getName().matches("[0-9a-fA-F-]{36}")
                        && !new File(entry, "profile.json").isFile()) {
                    java.nio.file.Files.walkFileTree(
                            entry.toPath(),
                            new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                                @Override
                                public java.nio.file.FileVisitResult visitFile(
                                        java.nio.file.Path path,
                                        java.nio.file.attribute.BasicFileAttributes attributes)
                                        throws IOException {
                                    java.nio.file.Files.delete(path);
                                    return java.nio.file.FileVisitResult.CONTINUE;
                                }

                                @Override
                                public java.nio.file.FileVisitResult postVisitDirectory(
                                        java.nio.file.Path path, IOException error)
                                        throws IOException {
                                    if (error != null) throw error;
                                    java.nio.file.Files.delete(path);
                                    return java.nio.file.FileVisitResult.CONTINUE;
                                }
                            });
                }
            }
        File[] downloads =
                application
                        .getCacheDir()
                        .listFiles(
                                (directory, name) ->
                                        name.startsWith("rootfs-") && name.endsWith(".archive"));
        if (downloads != null)
            for (File file : downloads) java.nio.file.Files.deleteIfExists(file.toPath());
    }

    void changed(String event) {
        if (listener != null) listener.changed(event);
    }

    void error(Exception error) {
        main.post(
                () -> {
                    failure = error.getMessage() == null ? error.toString() : error.getMessage();
                    changed("error");
                });
    }

    void perform(Work work) {
        workers.execute(
                () -> {
                    try {
                        work.run();
                    } catch (Exception error) {
                        error(error);
                    }
                });
    }

    void control(String id, Work work) {
        CompletableFuture<Void> previous =
                controls.getOrDefault(id, CompletableFuture.completedFuture(null));
        CompletableFuture<Void> next =
                previous.handle((v, e) -> null)
                        .thenRunAsync(
                                () -> {
                                    try {
                                        work.run();
                                    } catch (Exception error) {
                                        error(error);
                                    }
                                },
                                workers);
        controls.put(id, next);
        next.whenComplete(
                (v, e) ->
                        main.post(
                                () -> {
                                    if (controls.get(id) == next) controls.remove(id);
                                }));
    }

    JSONObject profile(String id) {
        for (int i = 0; i < profiles.length(); i++) {
            JSONObject profile = profiles.optJSONObject(i);
            if (profile != null && id.equals(profile.optString("id"))) return profile;
        }
        return null;
    }

    void refresh() {
        refresh("catalog");
    }

    private void refresh(String event) {
        perform(
                () -> {
                    JSONArray data = NativeBridge.request("list").getJSONArray("environments");
                    main.post(
                            () -> {
                                profiles = data;
                                changed(event);
                            });
                });
    }

    void open(String id) {
        if (!ready || stopping.contains(id)) return;
        control(
                id,
                () -> {
                    long terminal = NativeBridge.request("open", "id", id).getLong("terminal");
                    main.post(
                            () -> {
                                if (stopping.contains(id)) return;
                                JSONObject profile = profile(id);
                                String title =
                                        profile == null ? "Linux" : profile.optString("name");
                                long existing =
                                        tabs.stream().filter(t -> id.equals(t.environment)).count();
                                Tab tab =
                                        new Tab(
                                                id,
                                                terminal,
                                                existing == 0
                                                        ? title
                                                        : title + " · " + (existing + 1),
                                                false);
                                tabs.add(tab);
                                selected = tab;
                                selectedEnvironment = id;
                                changed("tabs");
                                refresh();
                            });
                });
    }

    void browser() {
        Tab tab = new Tab("", 0, Ui.t("浏览器", "Browser"), true);
        tabs.add(tab);
        selected = tab;
        changed("tabs");
    }

    void select(Tab tab) {
        selected = tab;
        if (!tab.browser) selectedEnvironment = tab.environment;
        changed("tabs");
    }

    void close(Tab tab) {
        int index = tabs.indexOf(tab);
        tabs.remove(tab);
        if (selected == tab)
            selected = tabs.isEmpty() ? null : tabs.get(Math.min(index, tabs.size() - 1));
        if (!tab.browser)
            control(
                    tab.environment,
                    () ->
                            NativeBridge.request(
                                    "close", "id", tab.environment, "terminal", tab.terminal));
        changed("tabs");
    }

    void stop(String id) {
        if (!stopping.add(id)) return;
        control(
                id,
                () -> {
                    try {
                        NativeBridge.request("stop", "id", id);
                        main.post(
                                () -> {
                                    tabs.removeIf(tab -> id.equals(tab.environment));
                                    if (selected != null && id.equals(selected.environment))
                                        selected =
                                                tabs.isEmpty() ? null : tabs.get(tabs.size() - 1);
                                    changed("stopped");
                                    refresh();
                                });
                    } finally {
                        main.post(() -> stopping.remove(id));
                    }
                });
    }

    void lifecycle(boolean paused) {
        if (ready) {
            try {
                NativeBridge.request("lifecycle", "paused", paused);
            } catch (Exception e) {
                error(e);
            }
        }
    }

    void delete(String id) {
        control(
                id,
                () -> {
                    NativeBridge.request("delete", "id", id);
                    refresh();
                });
    }

    void update(
            String id, String name, int cpus, int memory, String shell, String cwd, Runnable done) {
        control(
                id,
                () -> {
                    NativeBridge.request(
                            "update",
                            "id",
                            id,
                            "name",
                            name,
                            "cpus",
                            cpus,
                            "memory_mib",
                            memory,
                            "shell",
                            shell,
                            "cwd",
                            cwd);
                    main.post(
                            () -> {
                                done.run();
                                refresh();
                            });
                });
    }

    boolean canCancel() {
        return downloading;
    }

    void cancelDownload() {
        cancelDownload = true;
    }

    private void progress(String message) {
        main.post(
                () -> {
                    progress = message;
                    changed("progress");
                });
    }

    void create(String name, JSONObject image, Uri custom) {
        create(name, image, custom, "shell", "minimal", "", "");
    }

    void create(
            String name,
            JSONObject image,
            Uri custom,
            String boot,
            String packages,
            String digest,
            String toml) {
        if (installing) return;
        installing = true;
        cancelDownload = false;
        changed("progress");
        perform(
                () -> {
                    File archive =
                            File.createTempFile("rootfs-", ".archive", application.getCacheDir());
                    try {
                        downloading = true;
                        if (custom != null) {
                            progress(Ui.t("正在导入压缩包…", "Importing archive…"));
                            try (InputStream input =
                                            application
                                                    .getContentResolver()
                                                    .openInputStream(custom);
                                    OutputStream output = new FileOutputStream(archive)) {
                                copy(input, output, -1);
                            }
                        } else {
                            progress(Ui.t("正在下载 ", "Downloading ") + image.getString("name") + "…");
                            HttpURLConnection connection =
                                    (HttpURLConnection)
                                            new URL(image.getString("url")).openConnection();
                            connection.setConnectTimeout(15000);
                            connection.setReadTimeout(15000);
                            try {
                                if (connection.getResponseCode() != 200)
                                    throw new IOException(
                                            Ui.t("下载失败，HTTP ", "Download failed, HTTP ")
                                                    + connection.getResponseCode());
                                try (InputStream input = connection.getInputStream();
                                        OutputStream output = new FileOutputStream(archive)) {
                                    copy(input, output, connection.getContentLengthLong());
                                }
                            } finally {
                                connection.disconnect();
                            }
                        }
                        if (cancelDownload)
                            throw new InterruptedIOException(Ui.t("已取消下载", "Download cancelled"));
                        if ("android".equals(boot)) downloadAndroidImages(archive);
                        downloading = false;
                        progress(Ui.t("正在安装环境…", "Installing environment…"));
                        String distribution =
                                custom != null
                                        ? ("android".equals(boot) ? "android" : "custom")
                                        : image.getString("distribution");
                        String sha = custom != null ? digest : image.getString("sha256");
                        String id =
                                NativeBridge.request(
                                                "create",
                                                "name",
                                                name,
                                                "distribution",
                                                distribution,
                                                "boot",
                                                boot,
                                                "packages",
                                                packages,
                                                "toml",
                                                toml,
                                                "archive",
                                                archive.getPath(),
                                                "sha256",
                                                sha)
                                        .getString("id");
                        main.post(
                                () -> {
                                    selectedEnvironment = id;
                                    refresh("created");
                                });
                    } finally {
                        downloading = false;
                        if (!archive.delete() && archive.exists()) archive.deleteOnExit();
                        main.post(
                                () -> {
                                    installing = false;
                                    progress = "";
                                    changed("progress");
                                });
                    }
                });
    }

    private void downloadAndroidImages(File archive) throws Exception {
        JSONArray images =
                NativeBridge.request("android_plan", "archive", archive.getPath())
                        .getJSONArray("images");
        File cache = new File(application.getCacheDir(), "rootfs/android-images");
        if (!cache.mkdirs() && !cache.isDirectory())
            throw new IOException("Cannot open image cache");
        for (int i = 0; i < images.length(); i++) {
            JSONObject image = images.getJSONObject(i);
            File target = new File(cache, image.getString("filename"));
            long expected = image.getLong("size");
            if (target.isFile()
                    && target.length() == expected
                    && checksum(target).equals(image.getString("sha256"))) continue;
            progress(
                    Ui.t("下载 Android 镜像 · ", "Downloading Android image · ")
                            + image.getString("image_name"));
            File tmp = File.createTempFile("image-", ".part", cache);
            HttpURLConnection conn =
                    (HttpURLConnection) new URL(image.getString("url")).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            try {
                try (InputStream in = conn.getInputStream();
                        OutputStream out = new FileOutputStream(tmp)) {
                    copy(in, out, expected);
                }
                if (tmp.length() != expected || !checksum(tmp).equals(image.getString("sha256")))
                    throw new IOException("Android image checksum mismatch");
                java.nio.file.Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                conn.disconnect();
                tmp.delete();
            }
        }
    }

    private static String checksum(File file) throws Exception {
        java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[65536];
            for (int n; (n = in.read(bytes)) != -1; ) hash.update(bytes, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : hash.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
        return hex.toString();
    }

    private void copy(InputStream input, OutputStream output, long total) throws IOException {
        if (input == null) throw new IOException(Ui.t("无法读取文件", "Cannot read archive"));
        byte[] bytes = new byte[65536];
        long copied = 0;
        int last = -1;
        for (int n; (n = input.read(bytes)) != -1; ) {
            if (cancelDownload)
                throw new InterruptedIOException(Ui.t("已取消下载", "Download cancelled"));
            copied += n;
            if (copied > 1024L * 1024 * 1024)
                throw new IOException(Ui.t("压缩包超过 1 GiB", "Archive exceeds 1 GiB"));
            output.write(bytes, 0, n);
            int percent = total > 0 ? (int) (copied * 100 / total) : (int) (copied / 1048576);
            if (percent != last) {
                last = percent;
                progress(
                        Ui.t("正在准备环境 · ", "Preparing environment · ")
                                + (total > 0 ? percent + "%" : percent + " MiB"));
            }
        }
    }
}
