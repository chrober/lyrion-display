package com.chrober.lmsmaterial.nowplaying;

import org.junit.Test;
import static org.junit.Assert.*;

public final class DisplayFontsTest {
    @Test public void defaultAndUnknownKeysKeepOriginalMaterialTypography() {
        String nativeScript = NowPlayingDisplayOptions.script(0, true, false, true,
                false, false, false, true, true);
        for (String key : new String[]{null, "default", "invalid", "x');alert(1)//"}) {
            assertEquals(nativeScript, NowPlayingDisplayOptions.script(0, true, false, true,
                    false, false, false, true, true, key));
        }
    }

    @Test public void catalogUsesOnlyLocalScopedFontFaces() {
        assertEquals(14, DisplayFonts.KEYS.length);
        assertEquals(DisplayFonts.KEYS.length, DisplayFonts.LABELS.length);
        for (int i=1;i<DisplayFonts.KEYS.length;i++) {
            String key = DisplayFonts.KEYS[i];
            StringBuilder css = new StringBuilder();
            DisplayFonts.appendCss(css, key);
            assertTrue(css.toString().contains("#np-track-info{font-family:LyrionDisplay-" + key));
            assertTrue(css.toString().contains(DisplayFonts.REQUEST_PREFIX + key + "/regular.ttf"));
            assertFalse(css.toString().contains("https:"));
            assertFalse(css.toString().contains("font-size"));
            assertEquals("fonts/" + key + "/regular.ttf",
                    DisplayFonts.assetForPath(DisplayFonts.REQUEST_PREFIX + key + "/regular.ttf"));
        }
        assertNull(DisplayFonts.assetForPath(DisplayFonts.REQUEST_PREFIX + "boogaloo/bold.ttf"));
        assertNull(DisplayFonts.assetForPath(DisplayFonts.REQUEST_PREFIX + "../style-script/regular.ttf"));
        assertNull(DisplayFonts.assetForPath(DisplayFonts.REQUEST_PREFIX + "arya/OFL.txt"));
        assertEquals("fonts/arya/bold.ttf", DisplayFonts.assetForPath(DisplayFonts.REQUEST_PREFIX + "arya/bold.ttf"));
    }
}
