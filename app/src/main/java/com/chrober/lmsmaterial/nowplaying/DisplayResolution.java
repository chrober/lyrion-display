package com.chrober.lmsmaterial.nowplaying;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.os.Build;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Optional window-scoped HDMI mode preference; never changes global TV settings. */
final class DisplayResolution {
    private DisplayResolution() { }

    static boolean isTv(Context context) {
        PackageManager pm = context.getPackageManager();
        return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                || pm.hasSystemFeature("amazon.hardware.fire_tv");
    }

    @SuppressWarnings("deprecation")
    static Display display(Activity activity) {
        return activity.getWindowManager().getDefaultDisplay();
    }

    static List<DisplayResolutionPolicy.Mode> supported(Activity activity) {
        if (Build.VERSION.SDK_INT < 23 || !isTv(activity)) return Collections.emptyList();
        try { return Api23.modes(display(activity)); }
        catch (RuntimeException | LinkageError unavailable) { return Collections.emptyList(); }
    }

    static List<DisplayResolutionPolicy.Mode> choices(Activity activity) {
        List<DisplayResolutionPolicy.Mode> modes = supported(activity);
        return DisplayResolutionPolicy.available(isTv(activity), Build.VERSION.SDK_INT, modes)
                ? DisplayResolutionPolicy.resolutions(modes) : Collections.emptyList();
    }

    static int apply(Activity activity, String preference) {
        if (Build.VERSION.SDK_INT < 23 || !isTv(activity)) return 0;
        try {
            List<DisplayResolutionPolicy.Mode> modes = supported(activity);
            int id = DisplayResolutionPolicy.available(true, Build.VERSION.SDK_INT, modes)
                    ? DisplayResolutionPolicy.preferredModeId(preference, modes, Api23.current(display(activity))) : 0;
            Api23.request(activity.getWindow(), id);
            return id;
        } catch (RuntimeException | LinkageError unavailable) {
            // A vendor may reject a supported mode request. Restore the
            // system preference if possible; rendering must remain usable.
            try { Api23.request(activity.getWindow(), 0); }
            catch (RuntimeException | LinkageError ignored) { }
            return 0;
        }
    }

    static String actual(Activity activity) {
        try {
            Display display = display(activity);
            if (Build.VERSION.SDK_INT >= 23) {
                DisplayResolutionPolicy.Mode mode = Api23.current(display);
                if (mode != null) return "actual=" + mode.resolution()
                        + " refreshHz=" + mode.refreshRate + " modeId=" + mode.id;
            }
            Point size = new Point();
            display.getRealSize(size);
            return "displaySize=" + size.x + "x" + size.y + " refreshHz=" + display.getRefreshRate()
                    + " modeId=unavailable";
        } catch (RuntimeException | LinkageError unavailable) {
            return "actual=unavailable";
        }
    }

    static String requestStatus(Activity activity, String preference, int requestedId) {
        if (DisplayResolutionPolicy.SYSTEM_DEFAULT.equals(preference)) return "system-default";
        if (requestedId == 0 || Build.VERSION.SDK_INT < 23) return "unavailable";
        try {
            DisplayResolutionPolicy.Mode mode = Api23.current(display(activity));
            return mode != null && mode.resolution().equals(preference)
                    ? "resolution-matched" : "not-matched";
        } catch (RuntimeException | LinkageError unavailable) {
            return "unavailable";
        }
    }

    // Keep references to Android 6.0 classes and fields isolated from API 22.
    @TargetApi(23)
    private static final class Api23 {
        static DisplayResolutionPolicy.Mode convert(Display.Mode mode) {
            return new DisplayResolutionPolicy.Mode(mode.getModeId(), mode.getPhysicalWidth(),
                    mode.getPhysicalHeight(), mode.getRefreshRate());
        }

        static List<DisplayResolutionPolicy.Mode> modes(Display display) {
            List<DisplayResolutionPolicy.Mode> result = new ArrayList<>();
            for (Display.Mode mode : display.getSupportedModes()) result.add(convert(mode));
            return result;
        }

        static DisplayResolutionPolicy.Mode current(Display display) {
            Display.Mode mode = display.getMode();
            return mode == null ? null : convert(mode);
        }

        static void request(Window window, int id) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            if (attributes.preferredDisplayModeId == id) return;
            attributes.preferredDisplayModeId = id;
            window.setAttributes(attributes);
        }
    }
}
