package com.chrober.lmsmaterial.nowplaying;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public final class DisplayResolutionPolicyTest {
    private static DisplayResolutionPolicy.Mode mode(int id, int w, int h, float hz) {
        return new DisplayResolutionPolicy.Mode(id, w, h, hz);
    }

    @Test public void requiresTvApi23AndDistinctResolutions() {
        List<DisplayResolutionPolicy.Mode> modes = Arrays.asList(
                mode(1, 1920, 1080, 60), mode(2, 1920, 1080, 50),
                mode(3, 3840, 2160, 60));
        assertFalse(DisplayResolutionPolicy.available(false, 35, modes));
        assertFalse(DisplayResolutionPolicy.available(true, 22, modes));
        assertFalse(DisplayResolutionPolicy.available(true, 25, modes.subList(0, 2)));
        assertFalse(DisplayResolutionPolicy.available(true, 35, Collections.emptyList()));
        assertTrue(DisplayResolutionPolicy.available(true, 23, modes));
        List<DisplayResolutionPolicy.Mode> resolutions = DisplayResolutionPolicy.resolutions(modes);
        assertEquals(2, resolutions.size());
        assertEquals("1080p (Full HD)", DisplayResolutionPolicy.label(resolutions.get(0)));
        assertEquals("2160p (4K UHD)", DisplayResolutionPolicy.label(resolutions.get(1)));
    }

    @Test public void preservesRefreshRateAndUsesCurrentModeWhenPossible() {
        List<DisplayResolutionPolicy.Mode> modes = Arrays.asList(
                mode(1, 1920, 1080, 24), mode(2, 1920, 1080, 59.94f),
                mode(3, 1920, 1080, 60), mode(4, 3840, 2160, 59.94f));
        assertEquals(2, DisplayResolutionPolicy.preferredModeId("1920x1080", modes, modes.get(3)));
        assertEquals(3, DisplayResolutionPolicy.preferredModeId("1920x1080", modes, modes.get(2)));
        assertEquals(4, DisplayResolutionPolicy.preferredModeId("3840x2160", modes, modes.get(2)));
        assertEquals(3, DisplayResolutionPolicy.preferredModeId("1920x1080", modes, null));
    }

    @Test public void unavailableAndDefaultSelectionsNeverForceAMode() {
        List<DisplayResolutionPolicy.Mode> modes = Arrays.asList(mode(1, 1920, 1080, 60),
                mode(2, 3840, 2160, 60));
        assertEquals(0, DisplayResolutionPolicy.preferredModeId("default", modes, modes.get(1)));
        assertEquals(0, DisplayResolutionPolicy.preferredModeId("1280x720", modes, modes.get(1)));
        assertEquals(0, DisplayResolutionPolicy.preferredModeId("invalid", modes, null));
        assertEquals(0, DisplayResolutionPolicy.preferredModeId(null, modes, null));
    }
}
