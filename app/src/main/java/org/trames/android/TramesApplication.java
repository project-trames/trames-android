// SPDX-License-Identifier: GPL-3.0-or-later
package org.trames.android;

import android.app.Application;

public final class TramesApplication extends Application {
    Workspace workspace;

    @Override
    public void onCreate() {
        super.onCreate();
        workspace = new Workspace(this);
    }
}
