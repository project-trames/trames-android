// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

public final class NativeBridge {
    static {
        System.loadLibrary("trames_android");
    }

    private NativeBridge() {}

    public static native String cpuProbe();

    private static native byte[] nativeRequest(byte[] request);

    public static native int terminalInput(String environment, long terminal, byte[] bytes);

    public static native int terminalRead(String environment, long terminal, byte[] bytes);

    static JSONObject request(String action, Object... fields) throws Exception {
        JSONObject request = new JSONObject();
        request.put("action", action);
        for (int i = 0; i < fields.length; i += 2) request.put((String) fields[i], fields[i + 1]);
        JSONObject reply =
                new JSONObject(
                        new String(
                                nativeRequest(request.toString().getBytes(StandardCharsets.UTF_8)),
                                StandardCharsets.UTF_8));
        if (!reply.getBoolean("ok")) throw new IllegalStateException(reply.getString("error"));
        return reply.getJSONObject("value");
    }
}
