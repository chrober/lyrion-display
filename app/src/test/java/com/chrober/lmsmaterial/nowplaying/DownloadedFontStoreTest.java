package com.chrober.lmsmaterial.nowplaying;

import org.junit.Test;
import static org.junit.Assert.*;

public final class DownloadedFontStoreTest {
    @Test public void onlyExactStaticVersionsAndExpectedFilesAreAllowed() throws Exception {
        String base="https://cdn.jsdelivr.net/fontsource/fonts/abel@";
        assertEquals("5.0.0",DownloadedFontStore.exactVersion(base+"5.0.0/latin-400-normal.woff",
                "abel","latin",400,"woff"));
        for(String url:new String[]{base+"latest/latin-400-normal.woff",
                base+"5.0.0/latin-500-normal.woff",base+"5.0.0/latin-400-normal.woff?x=1",
                base+"6.0.0/latin-400-normal.woff"}) {
            try { DownloadedFontStore.exactVersion(url,"abel","latin",400,"woff");fail(url); }
            catch(java.io.IOException expected) {}
        }
    }
    @Test public void invalidFontBytesAreRejected() throws Exception {
        byte[] bytes=new byte[44];bytes[0]='w';bytes[1]='O';bytes[2]='F';bytes[3]='F';bytes[11]=44;
        DownloadedFontStore.validateFont(bytes,"woff");
        try { DownloadedFontStore.validateFont(bytes,"woff2");fail(); }
        catch(java.io.IOException expected) {}
        bytes[11]=43;
        try { DownloadedFontStore.validateFont(bytes,"woff");fail(); }
        catch(java.io.IOException expected) {}
    }
}
