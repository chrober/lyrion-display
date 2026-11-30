package com.chrober.lmsmaterial.nowplaying;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Pure policy: persisted resolutions are dimensions, never unstable display mode IDs. */
final class DisplayResolutionPolicy {
    static final String SYSTEM_DEFAULT = "default";

    static final class Mode {
        final int id, width, height;
        final float refreshRate;

        Mode(int id, int width, int height, float refreshRate) {
            this.id = id;
            this.width = width;
            this.height = height;
            this.refreshRate = refreshRate;
        }

        String resolution() { return width + "x" + height; }
    }

    private DisplayResolutionPolicy() { }

    static boolean available(boolean tv, int sdk, List<Mode> modes) {
        return tv && sdk >= 23 && resolutions(modes).size() > 1;
    }

    static List<Mode> resolutions(List<Mode> modes) {
        List<Mode> result = new ArrayList<>();
        for (Mode mode : modes) {
            if (mode.id <= 0 || mode.width <= 0 || mode.height <= 0
                    || !(mode.refreshRate > 0) || Float.isInfinite(mode.refreshRate)) continue;
            boolean found = false;
            for (Mode existing : result)
                if (existing.width == mode.width && existing.height == mode.height) {
                    found = true;
                    break;
                }
            if (!found) result.add(mode);
        }
        Collections.sort(result, new Comparator<Mode>() {
            @Override public int compare(Mode a, Mode b) {
                int area = Long.compare((long) a.width * a.height, (long) b.width * b.height);
                return area != 0 ? area : Integer.compare(a.width, b.width);
            }
        });
        return result;
    }

    static int preferredModeId(String resolution, List<Mode> modes, Mode current) {
        if (resolution == null || SYSTEM_DEFAULT.equals(resolution)) return 0;
        Mode best = null;
        float targetRate = current == null ? 60f : current.refreshRate;
        for (Mode mode : modes) {
            if (mode.id <= 0 || !mode.resolution().equals(resolution)
                    || !(mode.refreshRate > 0) || Float.isInfinite(mode.refreshRate)) continue;
            if (current != null && mode.id == current.id) return mode.id;
            float delta = Math.abs(mode.refreshRate - targetRate);
            float bestDelta = best == null ? Float.POSITIVE_INFINITY
                    : Math.abs(best.refreshRate - targetRate);
            if (best == null || delta < bestDelta
                    || (delta == bestDelta && mode.refreshRate > best.refreshRate)
                    || (delta == bestDelta && mode.refreshRate == best.refreshRate && mode.id < best.id))
                best = mode;
        }
        return best == null ? 0 : best.id;
    }

    static String label(Mode mode) {
        String name = mode.width == 1280 && mode.height == 720 ? "720p (HD)"
                : mode.width == 1920 && mode.height == 1080 ? "1080p (Full HD)"
                : mode.width == 3840 && mode.height == 2160 ? "2160p (4K UHD)"
                : mode.width + " × " + mode.height;
        return name;
    }
}
