// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;

import org.json.*;

import java.io.*;

final class CreateSheet {
    static final int TOML = 81, ARCHIVE = 82;
    final Activity host;
    final Workspace workspace;
    final Ui.Palette palette;
    final LinearLayout form;
    final EditText name, sha;
    final Spinner distro, boot, packages, system;
    final TextView distroLabel;
    final TextView bootLabel, packageLabel, archiveButton;
    Uri archive;
    String toml = "";

    CreateSheet(Activity h, Workspace w, Ui.Palette p) {
        host = h;
        workspace = w;
        palette = p;
        form = Ui.column(h);
        Ui.pad(form, 18);
        form.addView(
                Ui.button(
                        h, Ui.t("从 TOML 配置创建…", "Create from TOML…"), p, false, () -> pick(TOML)));
        name = new EditText(h);
        name.setHint(Ui.t("环境名称", "Environment name"));
        name.setSingleLine();
        name.setText("Debian");
        form.addView(name);
        label(Ui.t("系统", "System"));
        system = spinner("Linux", "Android");
        distroLabel = label(Ui.t("发行版", "Distribution"));
        distro = spinner("Debian 13", "Alpine", Ui.t("自定义 rootfs", "Custom rootfs"));
        bootLabel = label(Ui.t("启动方式", "Boot mode"));
        boot = spinner("Shell", "systemd");
        packageLabel = label(Ui.t("预装软件", "Preinstalled software"));
        packages =
                spinner(
                        Ui.t("日常工具", "Standard tools"),
                        Ui.t("开发工具", "Development tools"),
                        Ui.t("基础环境", "Minimal"));
        archiveButton =
                Ui.button(
                        h,
                        Ui.t("选择 rootfs 压缩包", "Choose rootfs archive"),
                        p,
                        false,
                        () -> pick(ARCHIVE));
        form.addView(archiveButton);
        sha = new EditText(h);
        sha.setSingleLine();
        sha.setHint(Ui.t("SHA-256（可选）", "SHA-256 (optional)"));
        form.addView(sha);
        distro.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    public void onNothingSelected(AdapterView<?> a) {}

                    public void onItemSelected(AdapterView<?> a, View v, int i, long l) {
                        refresh(i);
                    }
                });
        system.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    public void onNothingSelected(AdapterView<?> a) {}

                    public void onItemSelected(AdapterView<?> a, View v, int i, long l) {
                        refresh(distro.getSelectedItemPosition());
                    }
                });
        refresh(0);
    }

    void refresh(int i) {
        boolean android = system.getSelectedItemPosition() == 1;
        distroLabel.setVisibility(android ? View.GONE : View.VISIBLE);
        distro.setVisibility(distroLabel.getVisibility());
        if (android) i = 3;
        if (toml.isEmpty()
                && java.util.Arrays.asList("Linux", "Alpine", "Debian", "Android")
                        .contains(name.getText().toString()))
            name.setText(new String[] {"Debian", "Alpine", "Linux", "Android"}[i]);
        bootLabel.setVisibility(i == 1 || android ? View.GONE : View.VISIBLE);
        boot.setVisibility(bootLabel.getVisibility());
        packageLabel.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        packages.setVisibility(packageLabel.getVisibility());
        archiveButton.setText(
                archive == null
                        ? (android
                                ? Ui.t(
                                        "选择 Android ARM64 适配包",
                                        "Choose Android ARM64 adapter package")
                                : Ui.t("选择 rootfs 压缩包", "Choose rootfs archive"))
                        : archive.getLastPathSegment());
        sha.setVisibility(i >= 2 ? View.VISIBLE : View.GONE);
        archiveButton.setVisibility(sha.getVisibility());
    }

    private TextView label(String title) {
        TextView v = Ui.text(host, title, 13, palette.muted);
        form.addView(v);
        return v;
    }

    private Spinner spinner(String... choices) {
        Spinner s = new Spinner(host);
        s.setAdapter(
                new ArrayAdapter<>(host, android.R.layout.simple_spinner_dropdown_item, choices));
        form.addView(s);
        return s;
    }

    private void pick(int code) {
        host.startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE),
                code);
    }

    void picked(int code, Uri uri) {
        if (code == ARCHIVE) {
            archive = uri;
            archiveButton.setText(uri.getLastPathSegment());
            return;
        }
        try (InputStream in = host.getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] block = new byte[4096];
            int n;
            while ((n = in.read(block)) != -1) {
                if (out.size() + n > 65536) throw new IOException("TOML exceeds 64 KiB");
                out.write(block, 0, n);
            }
            String text = out.toString("UTF-8");
            JSONObject doc = NativeBridge.request("parse_config", "toml", text);
            JSONObject image = doc.getJSONObject("image");
            String d = image.getString("distribution");
            int index = d.equals("debian") ? 0 : d.equals("alpine") ? 1 : 2;
            toml = text;
            system.setSelection(d.equals("android") ? 1 : 0);
            system.setEnabled(false);
            distro.setSelection(index);
            distro.setEnabled(false);
            name.setText(doc.getJSONObject("environment").optString("name", d));
            boot.setSelection(
                    "systemd".equals(doc.getJSONObject("boot").optString("mode")) ? 1 : 0);
            sha.setText(image.optString("sha256"));
            refresh(index);
        } catch (Exception e) {
            Toast.makeText(host, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    void show() {
        ScrollView scroll = new ScrollView(host);
        scroll.addView(form);
        AlertDialog d =
                new AlertDialog.Builder(host)
                        .setTitle(Ui.t("创建环境", "Create environment"))
                        .setView(scroll)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(Ui.t("创建", "Create"), null)
                        .create();
        d.setOnShowListener(
                x ->
                        d.getButton(-1)
                                .setOnClickListener(
                                        v -> {
                                            int i =
                                                    system.getSelectedItemPosition() == 1
                                                            ? 3
                                                            : distro.getSelectedItemPosition();
                                            String title = name.getText().toString().trim(),
                                                    sum = sha.getText().toString().trim();
                                            if (title.isEmpty()) {
                                                name.setError(Ui.t("请输入名称", "Enter a name"));
                                                return;
                                            }
                                            if (i >= 2 && archive == null) {
                                                pick(ARCHIVE);
                                                return;
                                            }
                                            if (i >= 2
                                                    && !sum.isEmpty()
                                                    && !sum.matches("(?i)[0-9a-f]{64}")) {
                                                sha.setError("SHA-256");
                                                return;
                                            }
                                            JSONObject selected = null;
                                            for (int k = 0; k < workspace.images.length(); k++) {
                                                JSONObject image =
                                                        workspace.images.optJSONObject(k);
                                                if (image.optString("distribution")
                                                        .equals(i == 0 ? "debian" : "alpine"))
                                                    selected = image;
                                            }
                                            workspace.create(
                                                    title,
                                                    selected,
                                                    i >= 2 ? archive : null,
                                                    i == 3
                                                            ? "android"
                                                            : i != 1
                                                                            && boot
                                                                                            .getSelectedItemPosition()
                                                                                    == 1
                                                                    ? "systemd"
                                                                    : "shell",
                                                    i == 0
                                                            ? new String[] {
                                                                        "standard",
                                                                        "development",
                                                                        "minimal"
                                                                    }
                                                                    [
                                                                    packages
                                                                            .getSelectedItemPosition()]
                                                            : "minimal",
                                                    sum.toLowerCase(java.util.Locale.ROOT),
                                                    toml);
                                            d.dismiss();
                                        }));
        d.show();
    }
}
