package org.trames.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;

import org.json.JSONObject;

/**
 * Run on a real app UID and a non-debuggable validation APK. Shell/root CPU probes and a successful
 * cross-build are not device acceptance.
 */
public final class CpuAcceptance extends Instrumentation {
    private Bundle arguments;

    @Override
    public void onCreate(Bundle arguments) {
        this.arguments = arguments == null ? new Bundle() : arguments;
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            int uid = android.os.Process.myUid();
            boolean debuggable =
                    (getTargetContext().getApplicationInfo().flags
                                    & ApplicationInfo.FLAG_DEBUGGABLE)
                            != 0;
            if (uid < 10000 || debuggable)
                throw new IllegalStateException(
                        "Requires ordinary app UID and non-debuggable target");
            String raw = NativeBridge.cpuProbe();
            JSONObject report = new JSONObject(raw);
            if (report.getInt("status") != 0
                    || report.getLong("native_instructions") != 5
                    || report.getInt("schema") != 2
                    || (report.getInt("flags") & 384) != 384
                    || report.getLong("guest_page_size") != 4096
                    || report.getLong("instructions") != 5) throw new IllegalStateException(raw);
            result.putString("cpu_report", raw);
            result.putInt("app_uid", uid);
            result.putBoolean("debuggable", debuggable);
            String suite = arguments.getString("suite", "cpu");
            if (suite.equals("release_scroll")) ReleaseScrollAcceptance.run(this, arguments, result);
            if (suite.equals("workspace") || suite.equals("catalog"))
                WorkspaceAcceptance.run(this, arguments, result);
            if (suite.equals("network")) NetworkAcceptance.run(this, arguments, result);
            if (suite.equals("command")) CommandAcceptance.run(this, arguments, result);
            if (suite.equals("environment")) EnvironmentAcceptance.run(this, arguments, result);
            if (suite.equals("debian_create")) DebianCreateAcceptance.run(this, arguments, result);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
