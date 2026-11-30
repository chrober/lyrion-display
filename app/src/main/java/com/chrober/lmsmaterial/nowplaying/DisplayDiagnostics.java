package com.chrober.lmsmaterial.nowplaying;

import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Point;
import android.os.Build;
import android.view.Display;

/** Read-only display diagnostics; never requests a display mode. */
final class DisplayDiagnostics {
    private DisplayDiagnostics() { }

    @SuppressWarnings("deprecation")
    static Display display(Activity activity) {
        return activity.getWindowManager().getDefaultDisplay();
    }

    static String actual(Activity activity) {
        try {
            Display display = display(activity);
            if (Build.VERSION.SDK_INT >= 23) {
                String report = Api23.actual(display);
                if (report != null) return report;
            }
            Point size = new Point();
            display.getRealSize(size);
            return "displaySize=" + size.x + "x" + size.y + " refreshHz=" + display.getRefreshRate()
                    + " modeId=unavailable";
        } catch (RuntimeException | LinkageError unavailable) {
            return "actual=unavailable";
        }
    }

    @TargetApi(23)
    private static final class Api23 {
        static String actual(Display display) {
            Display.Mode mode = display.getMode();
            return mode == null ? null : "actual=" + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight()
                    + " refreshHz=" + mode.getRefreshRate() + " modeId=" + mode.getModeId();
        }
    }
}
