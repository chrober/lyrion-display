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

    @Test public void disabledAndCancelledSessionsNeverOpenAConnection() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean permitted=new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicInteger opened=new java.util.concurrent.atomic.AtomicInteger();
        FontsourceClient.Session session=new FontsourceClient.Session(permitted::get,url->{
            opened.incrementAndGet();throw new java.io.IOException("Test connection");
        });
        expectDisabled(session);
        assertEquals(0,opened.get());
        permitted.set(true);
        try{session.get(FontsourceClient.CATALOGUE,null,1024);fail();}
        catch(java.io.IOException expected){assertEquals("Test connection",expected.getMessage());}
        assertEquals(1,opened.get());
        session.cancel();
        expectDisabled(session);
        permitted.set(false);permitted.set(true);
        expectDisabled(session);
        assertEquals(1,opened.get());
    }

    private static void expectDisabled(FontsourceClient.Session session) throws Exception {
        try{session.get(FontsourceClient.CATALOGUE,null,1024);fail("Access should be disabled");}
        catch(java.io.IOException expected){assertEquals("Online font access is disabled",expected.getMessage());}
    }

    @Test public void revocationDisconnectsAnInFlightConnection() throws Exception {
        java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch disconnected=new java.util.concurrent.CountDownLatch(1);
        javax.net.ssl.HttpsURLConnection connection=new javax.net.ssl.HttpsURLConnection(
                new java.net.URL(FontsourceClient.CATALOGUE)){
            @Override public void connect(){}
            @Override public void disconnect(){disconnected.countDown();}
            @Override public boolean usingProxy(){return false;}
            @Override public String getCipherSuite(){return "test";}
            @Override public java.security.cert.Certificate[] getLocalCertificates(){return null;}
            @Override public java.security.cert.Certificate[] getServerCertificates(){return null;}
            @Override public int getResponseCode() throws java.io.IOException {
                started.countDown();
                try{if(!disconnected.await(5,java.util.concurrent.TimeUnit.SECONDS))
                    throw new java.io.IOException("Cancellation timed out");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.IOException(e);}
                return 200;
            }
        };
        FontsourceClient.Session session=new FontsourceClient.Session(()->true,url->connection);
        java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            java.util.concurrent.Future<?> request=worker.submit(()->{try{expectDisabled(session);}
                catch(Exception e){throw new AssertionError(e);}});
            assertTrue(started.await(5,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("Lyrion Display",connection.getRequestProperty("User-Agent"));
            assertEquals("",connection.getRequestProperty("Cookie"));
            assertFalse(connection.getInstanceFollowRedirects());
            session.cancel();
            assertTrue(disconnected.await(5,java.util.concurrent.TimeUnit.SECONDS));
            request.get(5,java.util.concurrent.TimeUnit.SECONDS);
        }finally{session.cancel();worker.shutdownNow();}
    }

    @Test public void refusesProcessWideCookieHandlersBeforeOpeningProviderConnection() throws Exception {
        java.net.CookieHandler previous=java.net.CookieHandler.getDefault();
        try{
            java.net.CookieHandler.setDefault(new java.net.CookieManager());
            FontsourceClient.Session session=new FontsourceClient.Session(()->true,url->{
                throw new AssertionError("Provider connection must not be opened");
            });
            try{session.get(FontsourceClient.CATALOGUE,null,1024);fail();}
            catch(java.io.IOException expected){assertEquals("Cannot guarantee cookie-free font access",expected.getMessage());}
        }finally{java.net.CookieHandler.setDefault(previous);}
    }
}
