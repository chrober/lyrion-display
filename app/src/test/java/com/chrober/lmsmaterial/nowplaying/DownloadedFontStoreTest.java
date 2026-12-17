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

    @Test public void acceptsNumberedUnicodeSubsetAliasesWithoutWeakeningValidation() throws Exception {
        org.json.JSONObject ranges=new org.json.JSONObject();
        ranges.put("[0]","U+f9ca-fa0b,U+ff03-ff05");
        ranges.put("latin","U+0000-00FF, U+0131");
        assertEquals("0",DownloadedFontStore.subsetFileKey("[0]"));
        assertEquals("U+f9ca-fa0b,U+ff03-ff05",DownloadedFontStore.subsetRange(ranges,"0"));
        assertEquals("U+f9ca-fa0b,U+ff03-ff05",DownloadedFontStore.subsetRange(ranges,"[0]"));
        assertEquals("U+0000-00FF, U+0131",DownloadedFontStore.subsetRange(ranges,"latin"));
        assertFalse(DownloadedFontStore.rangeValid("U+00FF;display:none"));
        assertFalse(DownloadedFontStore.rangeValid("U+00FF,"));
        StringBuilder many=new StringBuilder("U+0000");
        for(int i=0;i<1500;i++)many.append(",U+1234");
        assertTrue(DownloadedFontStore.rangeValid(many.toString()));
    }

    @Test public void preflightUsesPinnedUnicodeMetadataBeforeAnyFontDownload() throws Exception {
        String base="https://cdn.jsdelivr.net/fontsource/fonts/42dot-sans@5.3.1/";
        org.json.JSONObject urls=new org.json.JSONObject();
        urls.put("woff",base+"0-400-normal.woff");
        urls.put("woff2",base+"0-400-normal.woff2");
        org.json.JSONObject latin=new org.json.JSONObject();
        latin.put("woff",base+"latin-400-normal.woff");
        latin.put("woff2",base+"latin-400-normal.woff2");
        latin.put("ttf",base+"latin-400-normal.ttf");
        org.json.JSONObject normal=new org.json.JSONObject();
        normal.put("0",new org.json.JSONObject().put("url",urls));
        normal.put("latin",new org.json.JSONObject().put("url",latin));
        org.json.JSONObject detail=new org.json.JSONObject()
                .put("id","42dot-sans").put("family","42dot Sans").put("type","google")
                .put("unicodeRange",new org.json.JSONObject().put("latin","U+0000-00FF"))
                .put("variants",new org.json.JSONObject().put("400",new org.json.JSONObject().put("normal",normal)));
        java.util.List<String> requested=new java.util.ArrayList<>();
        DownloadedFontStore.Plan plan=DownloadedFontStore.prepare("42dot-sans",(url,etag,limit)->{
            requested.add(url);
            String data;
            if(url.endsWith("/42dot-sans"))data=detail.toString();
            else if(url.endsWith("@5.3.1/unicode.json"))data="{\"[0]\":\"U+f9ca-fa0b\"}";
            else throw new java.io.IOException("Unexpected binary download: "+url);
            return new FontsourceClient.Response(200,null,data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        assertEquals(2,requested.size());assertEquals(2,plan.faces.size());
        assertEquals("0",plan.faces.get(0).subset);
        assertEquals("U+f9ca-fa0b",plan.faces.get(0).range);
        assertEquals("latin",plan.preview().subset);
        assertEquals(base+"latin-400-normal.ttf",plan.preview().ttf);
    }
}
