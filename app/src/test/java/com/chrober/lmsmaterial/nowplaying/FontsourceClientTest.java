package com.chrober.lmsmaterial.nowplaying;

import org.junit.Test;
import static org.junit.Assert.*;

public final class FontsourceClientTest {
    @Test public void restrictsNetworkToHttpsProviderHosts() {
        assertTrue(FontsourceClient.allowedUrl(FontsourceClient.CATALOGUE));
        assertTrue(FontsourceClient.allowedUrl("https://cdn.jsdelivr.net/fontsource/fonts/abel@5.0.0/latin-400-normal.woff"));
        for (String url : new String[]{"http://api.fontsource.org/v1/fonts",
                "https://api.fontsource.org.evil.test/", "https://api.fontsource.org@evil.test/",
                "https://cdn.jsdelivr.net:444/font", "file:///data/local/font"})
            assertFalse(url, FontsourceClient.allowedUrl(url));
    }

    @Test public void catalogueValidationRejectsInvalidOrDuplicateEntries() throws Exception {
        String good = "{\"id\":\"abel\",\"family\":\"Abel\",\"type\":\"google\"}";
        assertEquals(1, FontsourceClient.parseCatalogue("[" + good + "]").length());
        for (String bad : new String[]{"[]", "{}", "[" + good + "," + good + "]",
                "[{\"id\":\"../bad\",\"family\":\"Bad\",\"type\":\"google\"}]"}) {
            try { FontsourceClient.parseCatalogue(bad); fail(bad); }
            catch (org.json.JSONException expected) { }
        }
    }

    @Test public void refreshIntervalHandlesClockChanges() {
        FontCatalogueCache.Snapshot s = new FontCatalogueCache.Snapshot(null, "tag", 1000);
        assertTrue(s.fresh(1000));
        assertTrue(s.fresh(1000 + FontCatalogueCache.REFRESH_INTERVAL - 1));
        assertFalse(s.fresh(1000 + FontCatalogueCache.REFRESH_INTERVAL));
        assertFalse(s.fresh(999));
    }
}
