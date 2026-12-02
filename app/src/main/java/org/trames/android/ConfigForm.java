// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.*;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.view.*;
import android.widget.*;

import org.json.*;

import java.util.*;

final class ConfigForm {
    private final Activity host;
    private final Workspace workspace;
    private final Ui.Palette palette;
    private final String id;
    private final boolean editable;
    private final LinearLayout body;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable save = this::flush;
    private JSONObject document;
    private boolean dirty;

    private interface Change {
        void set(String value) throws Exception;
    }

    ConfigForm(
            Activity host,
            Workspace workspace,
            Ui.Palette palette,
            String id,
            boolean editable,
            LinearLayout body) {
        this.host = host;
        this.workspace = workspace;
        this.palette = palette;
        this.id = id;
        this.editable = editable;
        this.body = body;
    }

    void load() {
        workspace.control(
                id,
                () -> {
                    JSONObject doc =
                            NativeBridge.request("config", "id", id).getJSONObject("document");
                    main.post(
                            () -> {
                                if (!body.isAttachedToWindow()) return;
                                document = doc;
                                try {
                                    render();
                                } catch (Exception failure) {
                                    workspace.error(failure);
                                }
                            });
                });
    }

    private LinearLayout section(String title) {
        LinearLayout card = Ui.column(host);
        Ui.pad(card, 16);
        card.setBackground(Ui.shape(host, palette.card, palette.line, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(host, 12);
        body.addView(card, lp);
        TextView heading = Ui.text(host, title, 16, palette.text);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(heading);
        return card;
    }

    private void render() throws Exception {
        body.removeAllViews();
        JSONObject identity = document.getJSONObject("environment"),
                res = document.getJSONObject("resources"),
                session = document.getJSONObject("session"),
                network = document.getJSONObject("network"),
                boot = document.getJSONObject("boot");
        String distro = document.getJSONObject("image").getString("distribution");
        if (!editable)
            body.addView(
                    Ui.text(
                            host,
                            Ui.t("停止环境后可编辑配置。", "Stop the environment to edit configuration."),
                            14,
                            palette.muted));
        LinearLayout resources = section(Ui.t("计算资源", "Compute resources"));
        text(
                resources,
                Ui.t("名称", "Name"),
                identity.getString("name"),
                value -> {
                    if (value.trim().isEmpty()) throw new Exception();
                    identity.put("name", value.trim());
                });
        ArrayList<String> cores = new ArrayList<>();
        cores.add("all");
        for (int n = 1;
                n <= Math.max(Runtime.getRuntime().availableProcessors(), res.optInt("cpus"));
                n++) {
            if (n > 32) break;
            cores.add("" + n);
        }
        choice(
                resources,
                Ui.t("CPU 核心", "CPU cores"),
                cores,
                res.optString("cpus"),
                v -> res.put("cpus", v.equals("all") ? (Object) "all" : Integer.valueOf(v)));
        ArrayList<String> sizes =
                new ArrayList<>(
                        Arrays.asList(
                                "auto", "128MiB", "256MiB", "512MiB", "1GiB", "2GiB", "4GiB",
                                "8GiB"));
        String mem =
                res.isNull("memory_limit")
                        ? res.getString("memory")
                        : res.getString("memory_limit");
        if (!sizes.contains(mem)) sizes.add(mem);
        choice(
                resources,
                Ui.t("内存", "Memory"),
                sizes,
                mem,
                v -> {
                    res.put("memory", v);
                    res.remove("memory_limit");
                });
        LinearLayout login = section(Ui.t("启动与会话", "Boot and session"));
        if (distro.equals("android"))
            login.addView(Ui.text(host, "Android init", 15, palette.text));
        else {
            choice(
                    login,
                    Ui.t("启动方式", "Boot mode"),
                    distro.equals("alpine")
                            ? Arrays.asList("shell")
                            : Arrays.asList("shell", "systemd"),
                    boot.getString("mode"),
                    v -> boot.put("mode", v));
            text(
                    login,
                    Ui.t("登录用户", "Login user"),
                    session.getString("user"),
                    v -> session.put("user", v));
            text(
                    login,
                    Ui.t("工作目录", "Working directory"),
                    session.getString("cwd"),
                    v -> {
                        if (!v.isEmpty() && !v.startsWith("/")) throw new Exception();
                        session.put("cwd", v);
                    });
            JSONArray args = session.getJSONArray("shell");
            text(
                    login,
                    Ui.t("启动命令及参数（每行一项）", "Shell and arguments (one per line)"),
                    join(args),
                    v -> {
                        JSONArray a = new JSONArray();
                        if (!v.isEmpty()) {
                            String[] lines = v.split("\\n", -1);
                            if (!lines[0].startsWith("/")) throw new Exception();
                            for (String line : lines) a.put(line);
                        }
                        session.put("shell", a);
                    });
        }
        LinearLayout net = section(Ui.t("网络连接", "Network"));
        choice(
                net,
                Ui.t("网络模式", "Network mode"),
                Arrays.asList("host", "none"),
                network.getString("mode"),
                v -> {
                    network.put("mode", v);
                    network.remove("bridge");
                    network.put("publish", new JSONArray());
                });
        LinearLayout components = section(Ui.t("原生组件", "Native components"));
        components.addView(
                Ui.text(
                        host,
                        Ui.t(
                                "Android 宿主尚未接入应用窗口、Vulkan、VA-API、音频或麦克风。",
                                "Guest app windows, Vulkan, VA-API, audio and microphone adapters"
                                    + " are unavailable on this host."),
                        14,
                        palette.muted));
        JSONObject flags = document.getJSONObject("flags");
        for (String key : new String[] {"jit_regions", "jit_shared_memory", "jit_memory_groups"}) {
            Switch sw = new Switch(host);
            sw.setText(key);
            sw.setChecked(flags.optBoolean(key));
            sw.setEnabled(editable);
            components.addView(sw);
            sw.setOnCheckedChangeListener((b, on) -> change(v -> flags.put(key, on), ""));
        }
        body.addView(Ui.button(host, Ui.t("编辑 TOML", "Edit TOML"), palette, false, this::raw));
    }

    private static String join(JSONArray a) {
        ArrayList<String> s = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return TextUtils.join("\n", s);
    }

    private boolean change(Change update, String v) {
        try {
            update.set(v);
            dirty = true;
            main.removeCallbacks(save);
            main.postDelayed(save, 400);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void text(LinearLayout card, String title, String initial, Change setter) {
        card.addView(Ui.text(host, title, 13, palette.muted));
        EditText e = new EditText(host);
        e.setTag(title);
        e.setSingleLine(!title.contains("每行") && !title.contains("per line"));
        e.setText(initial);
        e.setEnabled(editable);
        card.addView(e);
        e.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int st, int count, int after) {}

                    public void afterTextChanged(Editable x) {}

                    public void onTextChanged(CharSequence s, int st, int before, int count) {
                        if (!change(setter, s.toString())) e.setError(Ui.t("值无效", "Invalid value"));
                    }
                });
    }

    private void choice(
            LinearLayout card, String title, List<String> items, String selected, Change setter) {
        LinearLayout row = Ui.row(host);
        row.addView(
                Ui.text(host, title, 14, palette.text), new LinearLayout.LayoutParams(0, -2, 1));
        Spinner s = new Spinner(host);
        s.setAdapter(
                new ArrayAdapter<>(host, android.R.layout.simple_spinner_dropdown_item, items));
        s.setSelection(Math.max(0, items.indexOf(selected)));
        s.setEnabled(editable);
        row.addView(s);
        card.addView(row);
        s.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    String value = selected;

                    public void onNothingSelected(AdapterView<?> parent) {}

                    public void onItemSelected(AdapterView<?> parent, View v, int i, long l) {
                        String next = items.get(i);
                        if (!next.equals(value)) {
                            value = next;
                            change(setter, next);
                        }
                    }
                });
    }

    boolean flush() {
        main.removeCallbacks(save);
        if (!dirty || document == null) return true;
        final String snapshot = document.toString();
        dirty = false;
        workspace.control(
                id,
                () -> {
                    NativeBridge.request(
                            "configure", "id", id, "document", new JSONObject(snapshot));
                    workspace.refresh();
                });
        return true;
    }

    private void raw() {
        flush();
        workspace.control(
                id,
                () -> {
                    String value = NativeBridge.request("config", "id", id).getString("toml");
                    main.post(
                            () -> {
                                if (!body.isAttachedToWindow()) return;
                                EditText text = new EditText(host);
                                text.setTypeface(android.graphics.Typeface.MONOSPACE);
                                text.setTextSize(13);
                                text.setText(value);
                                text.setEnabled(editable);
                                AlertDialog d =
                                        new AlertDialog.Builder(host)
                                                .setTitle("env.toml")
                                                .setView(text)
                                                .setPositiveButton(Ui.t("完成", "Done"), null)
                                                .create();
                                final String[] last = {value};
                                Runnable apply =
                                        () -> {
                                            String current = text.getText().toString();
                                            if (last[0].equals(current)) return;
                                            try {
                                                document =
                                                        NativeBridge.request(
                                                                "parse_config", "toml", current);
                                                dirty = true;
                                                flush();
                                                last[0] = current;
                                                text.setError(null);
                                            } catch (Exception e) {
                                                text.setError(e.getMessage());
                                            }
                                        };
                                text.addTextChangedListener(
                                        new TextWatcher() {
                                            public void beforeTextChanged(
                                                    CharSequence s, int st, int count, int after) {}

                                            public void afterTextChanged(Editable v) {
                                                main.removeCallbacks(apply);
                                                main.postDelayed(apply, 500);
                                            }

                                            public void onTextChanged(
                                                    CharSequence s, int st, int b, int c) {}
                                        });
                                d.setOnDismissListener(
                                        x -> {
                                            main.removeCallbacks(apply);
                                            apply.run();
                                            load();
                                        });
                                d.show();
                            });
                });
    }
}
