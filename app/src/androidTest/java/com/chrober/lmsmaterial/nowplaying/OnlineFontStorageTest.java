package com.chrober.lmsmaterial.nowplaying;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public final class OnlineFontStorageTest {
    private static File directory() throws Exception {
        File f=File.createTempFile("font-test-","",ApplicationProvider.getApplicationContext().getCacheDir());
        assertTrue(f.delete()); assertTrue(f.mkdir()); return f;
    }
    private static void clean(File f){
        File[] children=f.listFiles();if(children!=null)for(File c:children)clean(c);f.delete();
    }
    private static byte[] utf8(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static final String CATALOGUE="[{\"id\":\"abel\",\"family\":\"Abel\",\"type\":\"google\"}]";

    /** Build a real compressed WOFF fixture from the bundled licensed TTF. */
    static byte[] fixtureWoff() throws Exception {
        byte[] source;
        try(java.io.InputStream input=ApplicationProvider.getApplicationContext().getAssets().open("fonts/arya/regular.ttf")){
            source=FontsourceClient.read(input,FontsourceClient.MAX_FONT);
        }
        java.nio.ByteBuffer t=java.nio.ByteBuffer.wrap(source).order(java.nio.ByteOrder.BIG_ENDIAN);
        int count=t.getShort(4)&0xffff, sfntSize=12+count*16;
        byte[][] data=new byte[count][];
        int[] lengths=new int[count];int total=44+count*20;
        for(int i=0;i<count;i++){
            int at=12+16*i,offset=t.getInt(at+8),length=t.getInt(at+12);
            lengths[i]=length;sfntSize+=(length+3)&~3;
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            try(java.util.zip.DeflaterOutputStream zip=new java.util.zip.DeflaterOutputStream(bytes)){
                zip.write(source,offset,length);
            }
            byte[] compressed=bytes.toByteArray();
            data[i]=compressed.length<length?compressed:java.util.Arrays.copyOfRange(source,offset,offset+length);
            total+=(data[i].length+3)&~3;
        }
        java.nio.ByteBuffer w=java.nio.ByteBuffer.allocate(total).order(java.nio.ByteOrder.BIG_ENDIAN);
        w.putInt(0x774f4646).putInt(t.getInt(0)).putInt(total).putShort((short)count)
                .putShort((short)0).putInt(sfntSize);
        w.position(44);int offset=44+count*20;
        for(int i=0;i<count;i++){
            int at=12+16*i;w.putInt(t.getInt(at)).putInt(offset).putInt(data[i].length)
                    .putInt(lengths[i]).putInt(t.getInt(at+4));
            offset+=(data[i].length+3)&~3;
        }
        offset=44+count*20;
        for(byte[] table:data){w.position(offset);w.put(table);offset+=(table.length+3)&~3;}
        return w.array();
    }

    @Test public void installedWoffConvertsLocallyIntoNativePreview() throws Exception {
        File dir=directory();
        try{
            byte[] fixture=fixtureWoff();
            assertNotNull(WoffPreview.load(fixture,dir));
            assertEquals(0,dir.list().length); // Temporary SFNT is deleted.
            fixture[8]=127;
            try{WoffPreview.decode(fixture);fail("Invalid length must fail closed");}
            catch(IOException expected){}
        }finally{clean(dir);}
    }

    @Test public void cacheUsesEtagAndPreservesLastValidSnapshot() throws Exception {
        File dir=directory();
        try{
            FontCatalogueCache cache=new FontCatalogueCache(dir);
            assertNull(cache.load());
            AtomicInteger requests=new AtomicInteger();
            FontsourceClient.Transport first=(url,tag,limit)->{
                assertEquals(FontsourceClient.CATALOGUE,url);assertNull(tag);requests.incrementAndGet();
                return new FontsourceClient.Response(200,"\"v1\"",utf8(CATALOGUE));
            };
            assertEquals(1,cache.refresh(first,false,1000).fonts.length());
            assertEquals("\"v1\"",cache.load().etag);
            cache.refresh(first,false,2000);assertEquals(1,requests.get());
            FontsourceClient.Transport unchanged=(url,tag,limit)->{
                assertEquals("\"v1\"",tag);requests.incrementAndGet();
                return new FontsourceClient.Response(304,null,new byte[0]);
            };
            long later=1000+FontCatalogueCache.REFRESH_INTERVAL;
            cache.refresh(unchanged,false,later);
            assertEquals(2,requests.get());assertEquals(later,cache.load().checkedAt);
            for(FontsourceClient.Transport broken:new FontsourceClient.Transport[]{
                    (u,t,l)->{throw new IOException("offline");},
                    (u,t,l)->new FontsourceClient.Response(200,"\"invalid\"",utf8("[]"))}){
                try{cache.refresh(broken,true,later+1000);fail();}
                catch(Exception expected){}
                assertEquals("\"v1\"",cache.load().etag);
                assertEquals(later,cache.load().checkedAt);
            }
        }finally{clean(dir);}
    }

    private static final String DETAIL="{\"id\":\"abel\",\"family\":\"Abel\",\"type\":\"google\","
            +"\"unicodeRange\":{\"latin\":\"U+0000-00FF\"},"
            +"\"variants\":{\"400\":{\"normal\":{\"latin\":{\"url\":{"
            +"\"woff2\":\"https://cdn.jsdelivr.net/fontsource/fonts/abel@5.0.0/latin-400-normal.woff2\","
            +"\"woff\":\"https://cdn.jsdelivr.net/fontsource/fonts/abel@5.0.0/latin-400-normal.woff\"}}}}}}}";
    private static byte[] sample(String kind){
        byte[] b=new byte[48];b[0]='w';b[1]='O';b[2]='F';b[3]=(byte)(kind.equals("woff2")?'2':'F');b[11]=48;return b;
    }

    @Test public void installsOnlyCompleteFontAndRemovesItOffline() throws Exception {
        File dir=directory();
        try{
            DownloadedFontStore store=new DownloadedFontStore(dir);
            FontsourceClient.Transport provider=(url,etag,limit)->{
                byte[] body;
                if(url.endsWith("/abel"))body=utf8(DETAIL);
                else if(url.endsWith(".woff2"))body=sample("woff2");
                else if(url.endsWith(".woff"))body=sample("woff");
                else if(url.endsWith("/LICENSE"))body=utf8("Fixture license text. "+new String(new char[150]).replace('\0','x'));
                else throw new IOException("Unexpected URL");
                return new FontsourceClient.Response(200,null,body);
            };
            try{
                store.install("abel",(u,e,l)->{
                    if(u.endsWith(".woff"))throw new IOException("interrupted");
                    return provider.get(u,e,l);
                });fail();
            }catch(IOException expected){}
            assertTrue(store.installed().isEmpty());
            DownloadedFontStore.Plan plan=DownloadedFontStore.prepare("abel",provider);
            assertEquals("online:abel",store.install(plan,"sans-serif",provider,(completed,total)->{}).key());
            DownloadedFontStore reopened=new DownloadedFontStore(dir);
            assertEquals("sans-serif",reopened.selected("online:abel").category);
            String css=reopened.css("online:abel");
            assertTrue(css.contains("#np-track-info{font-family:LyrionOnline-abel"));
            assertTrue(css.contains("unicode-range:U+0000-00FF"));
            assertFalse(css.contains("https:"));
            try(java.io.InputStream data=reopened.open(DownloadedFontStore.URL_PREFIX+"abel/0.woff")){
                assertNotNull(data);assertEquals('w',data.read());
            }
            assertNull(reopened.open(DownloadedFontStore.URL_PREFIX+"abel/LICENSE"));
            assertNull(reopened.open(DownloadedFontStore.URL_PREFIX+"../abel/0.woff"));
            assertTrue(reopened.remove("abel"));
            assertEquals("",reopened.css("online:abel"));
            assertTrue(reopened.installed().isEmpty());
        }finally{clean(dir);}
    }

    @Test public void previewUsesOnePinnedTtfAndReusesLocalCache() throws Exception {
        File dir=directory();
        try{
            byte[] ttf;
            try(java.io.InputStream input=ApplicationProvider.getApplicationContext().getAssets()
                    .open("fonts/arya/regular.ttf")){
                ttf=FontsourceClient.read(input,FontPreviewCache.MAX_PREVIEW_BYTES);
            }
            String url="https://cdn.jsdelivr.net/fontsource/fonts/arya@5.0.0/latin-400-normal.ttf";
            DownloadedFontStore.Face face=new DownloadedFontStore.Face(400,"latin","U+0000-00FF","","",url);
            DownloadedFontStore.Plan plan=new DownloadedFontStore.Plan("arya","Arya","5.0.0",
                    java.util.Collections.singletonList(face));
            AtomicInteger requests=new AtomicInteger();
            FontPreviewCache cache=new FontPreviewCache(dir);
            assertNotNull(cache.get(plan,(u,e,l)->{
                assertEquals(url,u);assertEquals(FontPreviewCache.MAX_PREVIEW_BYTES,l);
                requests.incrementAndGet();
                return new FontsourceClient.Response(200,null,ttf);
            }));
            assertNotNull(new FontPreviewCache(dir).get(plan,(u,e,l)->{
                throw new IOException("Cached preview must not download again");
            }));
            assertEquals(1,requests.get());
            assertNotNull(new FontPreviewCache(dir).getFresh("arya",System.currentTimeMillis()));
            assertNull(cache.getFresh("ary",System.currentTimeMillis()));
            assertNull(cache.getFresh("../arya",System.currentTimeMillis()));
            assertNull(cache.getFresh("arya",System.currentTimeMillis()+FontPreviewCache.FRESH_MS+1000));
            assertNotNull(cache.getCached("arya",System.currentTimeMillis()+FontPreviewCache.FRESH_MS+1000,false));
            assertTrue(new DownloadedFontStore(dir).installed().isEmpty());
        }finally{clean(dir);}
    }

    @Test public void slowPreviewDownloadDoesNotBlockCachedPreview() throws Exception {
        File dir=directory();
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
        try{
            byte[] ttf;
            try(java.io.InputStream input=ApplicationProvider.getApplicationContext().getAssets()
                    .open("fonts/arya/regular.ttf")){
                ttf=FontsourceClient.read(input,FontPreviewCache.MAX_PREVIEW_BYTES);
            }
            String url="https://cdn.jsdelivr.net/fontsource/fonts/arya@5.0.0/latin-400-normal.ttf";
            DownloadedFontStore.Face face=new DownloadedFontStore.Face(400,"latin","U+0000-00FF","","",url);
            DownloadedFontStore.Plan cached=new DownloadedFontStore.Plan("arya","Arya","5.0.0",
                    java.util.Collections.singletonList(face));
            DownloadedFontStore.Plan slow=new DownloadedFontStore.Plan("slow","Slow","5.0.0",
                    java.util.Collections.singletonList(face));
            FontPreviewCache cache=new FontPreviewCache(dir);
            assertNotNull(cache.get(cached,(u,e,l)->new FontsourceClient.Response(200,null,ttf)));
            java.util.concurrent.Future<?> pending=pool.submit(()->{
                try {cache.get(slow,(u,e,l)->{
                    started.countDown();
                    try {if(!release.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new IOException("timeout");}
                    catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException(ex);}
                    return new FontsourceClient.Response(200,null,ttf);
                });}catch(Exception e){throw new RuntimeException(e);}
            });
            assertTrue(started.await(5,java.util.concurrent.TimeUnit.SECONDS));
            java.util.concurrent.Future<android.graphics.Typeface> fresh=pool.submit(()->cache.getFresh("arya",System.currentTimeMillis()));
            assertNotNull(fresh.get(2,java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();pending.get(5,java.util.concurrent.TimeUnit.SECONDS);
        }finally{release.countDown();pool.shutdownNow();clean(dir);}
    }

    @Test public void consentDefaultsOffPersistsAndInvalidatesPreviousSessions() throws Exception {
        android.content.Context context=ApplicationProvider.getApplicationContext();
        android.content.SharedPreferences prefs=context.getSharedPreferences("online_font_privacy",0);
        prefs.edit().clear().commit();
        try{
            FontsourceConsent consent=new FontsourceConsent(context);
            assertFalse(consent.enabled());assertTrue(consent.needsNotice());
            FontsourceClient.Session denied=consent.session();
            assertPermissionDenied(denied);
            consent.markSeen();
            assertFalse(new FontsourceConsent(context).needsNotice());
            assertFalse(new FontsourceConsent(context).enabled());
            consent.setEnabled(true);
            assertTrue(new FontsourceConsent(context).enabled());
            FontsourceClient.Session first=consent.session();
            try{first.get("http://invalid.test/",null,1024);fail();}
            catch(IOException expected){assertEquals("Unexpected font provider URL",expected.getMessage());}
            assertPermissionDenied(denied);
            consent.setEnabled(false);
            assertFalse(new FontsourceConsent(context).enabled());
            assertPermissionDenied(first);
            consent.setEnabled(true);
            assertPermissionDenied(first);
        }finally{prefs.edit().clear().commit();}
    }

    private static void assertPermissionDenied(FontsourceClient.Session session) throws Exception {
        try{session.get("http://invalid.test/",null,1024);fail();}
        catch(IOException expected){assertEquals("Online font access is disabled",expected.getMessage());}
    }

    @Test public void legacyUiPreferencesAreRemovedWithoutChangingConsent() throws Exception {
        android.content.Context context=ApplicationProvider.getApplicationContext();
        android.content.SharedPreferences prefs=context.getSharedPreferences("online_font_privacy",0);
        prefs.edit().clear().commit();
        try{
            FontsourceConsent consent=new FontsourceConsent(context);
            consent.setEnabled(true);
            FontsourceClient.Session session=consent.session();
            prefs.edit().putBoolean("show_previews",true).putString("font_category","handwriting").commit();
            FontsourceConsent reopened=new FontsourceConsent(context);
            assertTrue(reopened.enabled());
            assertFalse(prefs.contains("show_previews"));
            assertFalse(prefs.contains("font_category"));
            try{session.get("http://invalid.test/",null,1024);fail();}
            catch(IOException expected){assertEquals("Unexpected font provider URL",expected.getMessage());}

            OnlineFontBrowser.SessionOptions options=new OnlineFontBrowser.SessionOptions();
            assertFalse(options.showPreviews);
            assertEquals("all",options.category);
            options.showPreviews=true;
            options.setCategory("handwriting");
            reopened.setEnabled(false);
            assertTrue(options.showPreviews);
            assertEquals("handwriting",options.category);
            assertPermissionDenied(session);
            OnlineFontBrowser.SessionOptions fresh=new OnlineFontBrowser.SessionOptions();
            assertFalse(fresh.showPreviews);
            assertEquals("all",fresh.category);
            options.setCategory("unknown");
            assertEquals("all",options.category);
            assertFalse(prefs.contains("show_previews"));
            assertFalse(prefs.contains("font_category"));
        }finally{prefs.edit().clear().commit();}
    }
}
