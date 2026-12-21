package com.chrober.lmsmaterial.nowplaying;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.Base64;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Exercises actual WebView image loading, DOM mutation and fallback on API 22+. */
@RunWith(AndroidJUnit4.class)
public final class CoverTransitionSmokeTest {
    @Before public void clearConfiguration() {
        ApplicationProvider.getApplicationContext()
                .getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private static byte[] png(int color) {
        Bitmap image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        image.eraseColor(color);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        image.recycle();
        return bytes.toByteArray();
    }

    private static final String MASKED =
            "!!document.querySelector('img[data-lyrion-cover-wait]')";
    private static final String OVERLAY =
            "!!document.querySelector('canvas[data-lyrion-cover-overlay]')";
    private static final String READY =
            "window.__lyrionCoverTransition && window.__lyrionCoverTransition.ready";
    private static final String STATUS = "window.__lyrionCoverTransition.status";

    private static final class Fixture implements AutoCloseable {
        final ActivityScenario<MainActivity> scenario;
        final AtomicReference<WebView> web = new AtomicReference<>();
        final CountDownLatch page = new CountDownLatch(1);
        final CountDownLatch requested = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch backgroundRequested = new CountDownLatch(1);
        final CountDownLatch releaseBackground = new CountDownLatch(1);
        final byte[] nextImage = png(Color.BLUE);
        final ServerSocket server;
        final ExecutorService requests = Executors.newCachedThreadPool();
        final String origin;

        // Gate a real loopback response on a separate socket worker. On old
        // WebViews, blocking shouldInterceptRequest can also block JS callbacks.
        private void serve(Socket socket) {
            try (Socket client = socket) {
                client.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                        client.getInputStream(), StandardCharsets.US_ASCII));
                String request = input.readLine();
                if (request == null) return;
                String line;
                while ((line = input.readLine()) != null && !line.isEmpty()) { }
                boolean cover = request.startsWith("GET /slow.png ");
                if (cover) requested.countDown();
                boolean background = request.startsWith("GET /background.png ");
                boolean fast = request.startsWith("GET /fast.png ");
                if (background) backgroundRequested.countDown();
                boolean ready = fast || (cover && release.await(12, TimeUnit.SECONDS))
                        || (background && releaseBackground.await(12, TimeUnit.SECONDS));
                byte[] body = ready ? nextImage : new byte[0];
                String status = ready ? "200 OK" : (cover || background) ? "504 Gateway Timeout" : "404 Not Found";
                OutputStream output = client.getOutputStream();
                output.write(("HTTP/1.1 " + status + "\r\nContent-Type: image/png\r\n"
                        + "Cache-Control: max-age=3600\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                output.write(body);
                output.flush();
            } catch (IOException ignored) {
                // A canceled image request or fixture shutdown may close the socket.
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        Fixture(String revision, boolean compatibleDom) throws Exception {
            scenario = ActivityScenario.launch(MainActivity.class);
            try {
                server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            } catch (IOException failure) {
                requests.shutdownNow();
                scenario.close();
                throw failure;
            }
            origin = "http://127.0.0.1:" + server.getLocalPort();
            requests.execute(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket client = server.accept();
                        try {
                            requests.execute(() -> serve(client));
                        } catch (RejectedExecutionException closing) {
                            client.close();
                        }
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
            try {
                String initial = Base64.encodeToString(png(Color.RED), Base64.NO_WRAP);
                String html = "<!doctype html><html><head><meta name='viewport' "
                        + "content='width=device-width, initial-scale=1'>"
                        + (revision == null ? "" : "<script>const LMS_MATERIAL_REVISION='" + revision + "';</script>")
                        + "<style>.np-image-landscape{position:relative;width:120px;height:120px}"
                        + ".np-cover{width:120px;height:120px;object-fit:contain;opacity:1}"
                        + ".np-bgnd,.np-bgnd>div{position:fixed;top:0;left:0;width:180px;height:180px}"
                        + ".np-bgnd-cover{background-size:cover;background-color:#222}"
                        + ".np-landscape-track-info{display:flex;width:180px;height:120px}"
                        + ".np-landscape-track-info div{margin:auto;width:100%;max-height:100%;overflow:auto}"
                        + ".np-landscape-track-info p{margin:8px 4px!important;line-height:20px}"
                        + ".np-landscape-track-info .np-title{font-size:18px;letter-spacing:1px}"
                        + ":root{--primary-color:rgb(200,40,20);--highlight-rgb:200,40,20}"
                        + ".pbar{width:120px;position:relative;overflow:hidden;height:5px;border-radius:4px}"
                        + ".pbar .value,.pbar .buffer{position:absolute;top:0;left:0;height:5px;"
                        + "border-radius:4px;background-color:rgb(200,40,20);background-color:var(--primary-color)}"
                        + ".pbar .buffer{opacity:.2}.np-slider{background-color:rgba(200,40,20,.25)!important;background-color:rgba(var(--highlight-rgb),.25)!important}</style>"
                        + "</head><body><div id='app'><div class='np-bgnd'>"
                        + "<div class='np-bgnd-cover' style='background-image:url(data:image/png;base64,"
                        + initial + ")'></div></div><div id='np-page'><div class='"
                        + (compatibleDom ? "np-image-landscape" : "future-layout")
                        + "'><img class='np-cover' src='data:image/png;base64," + initial
                        + "'></div><div class='np-landscape-track-info'>"
                        + "<div id='np-track-info'><p class='np-title'>Old track</p>"
                        + "<p class='np-text-landscape'>Old artist</p>"
                        + "<p class='np-text-landscape'>Old album</p></div></div>"
                        + "<div class='np-controls'><div class='np-tech'><obj>FLAC 44.1 kHz</obj> 1 / 8</div>"
                        + "<div><p class='np-pos'>3:42</p><div id='pos-slider' class='pbar np-slider'>"
                        + "<div class='value' style='width:80%'></div><div class='buffer' style='width:90%'></div></div>"
                        + "<p class='np-duration'>4:12</p></div></div></div></div></body></html>";
                scenario.onActivity(activity -> {
                    WebView view = new WebView(activity);
                    web.set(view);
                    view.getSettings().setJavaScriptEnabled(true);
                    view.getSettings().setDomStorageEnabled(true);
                    // Keep the real WebView hardware-accelerated, but do not
                    // render it over the Settings inputs or their pending IME
                    // and focus/layout work. This is a dedicated test surface.
                    FrameLayout root = activity.findViewById(android.R.id.content);
                    activity.getWindow().setSoftInputMode(
                            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
                    InputMethodManager ime = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (ime != null) ime.hideSoftInputFromWindow(root.getWindowToken(), 0);
                    root.removeAllViews();
                    root.setFocusableInTouchMode(true);
                    root.addView(view, new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                    root.requestFocus();
                    view.setWebViewClient(new WebViewClient() {
                        @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                                WebView view, android.webkit.WebResourceRequest request) {
                            if (request.isForMainFrame()) return null;
                            return activity.bundledFontResponse(origin, request.getUrl().toString());
                        }
                        @SuppressWarnings("deprecation")
                        @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                                WebView view, String url) {
                            return activity.bundledFontResponse(origin, url);
                        }
                        @Override public void onPageFinished(WebView view, String url) {
                            page.countDown();
                        }
                    });
                    view.loadDataWithBaseURL(
                            origin + "/material/?css=msk--np-only&js=msk--np-only",
                            html, "text/html", "UTF-8", null);
                });
                assertTrue("Fixture page load", page.await(10, TimeUnit.SECONDS));
                await("document.querySelector('img.np-cover').complete && "
                        + "document.querySelector('img.np-cover').naturalWidth>0", "true");
                // Page-finished/image-complete can precede the first real
                // frame and viewport settling on old emulator WebViews.
                // Require visible, unchanged geometry across multiple frames.
                eval("(function(){window.fixtureFrames={ready:false,resize:0,count:0};"
                        + "var t=window.fixtureFrames,last='',since=0;"
                        + "window.addEventListener('resize',function(){t.resize++;});"
                        + "function tick(){var key=innerWidth+'x'+innerHeight+'@'+devicePixelRatio;"
                        + "if(key!==last){last=key;since=Date.now();t.count=0;}"
                        + "t.count++;if(innerWidth>0&&innerHeight>0&&!document.hidden&&"
                        + "t.count>=3&&Date.now()-since>=250){t.ready=true;return;}"
                        + "requestAnimationFrame(tick);}requestAnimationFrame(tick);return true;})()");
                await("window.fixtureFrames.ready", "true");
            } catch (Exception | AssertionError failure) {
                close();
                throw failure;
            }
        }

        String eval(String script) throws Exception {
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<String> result = new AtomicReference<>();
            scenario.onActivity(activity -> web.get().evaluateJavascript(script, raw -> {
                result.set(raw);
                done.countDown();
            }));
            assertTrue("JavaScript callback", done.await(5, TimeUnit.SECONDS));
            return result.get();
        }

        void await(String script, String expected) throws Exception {
            await(script, expected, 8000);
        }

        void await(String script, String expected, long timeoutMs) throws Exception {
            long deadline = SystemClock.elapsedRealtime() + timeoutMs;
            String value;
            do {
                value = eval(script);
                if (expected.equals(value)) return;
                SystemClock.sleep(40);
            } while (SystemClock.elapsedRealtime() < deadline);
            // Keep the original assertion, but include durable browser
            // state in reports so a timeout identifies the missing phase.
            String diagnostic = eval("(function(){var s=window.__lyrionCoverTransition;"
                    + "return JSON.stringify({status:s&&s.status,ready:s&&s.ready,"
                    + "viewport:[innerWidth,innerHeight],hidden:document.hidden,"
                    + "frames:window.fixtureFrames,"
                    + "coverWait:!!document.querySelector('[data-lyrion-cover-wait]'),"
                    + "coverOverlay:!!document.querySelector('[data-lyrion-cover-overlay]'),"
                    + "textMarkers:document.querySelectorAll('[data-lyrion-text-fade]').length,"
                    + "effects:document.querySelectorAll('[data-lyrion-effect]').length,"
                    + "fade:window.fadeTrace,cover:window.coverTrace,blur:window.blurTrace,"
                    + "sameCover:window.sameCoverTrace,album:window.albumTrace});})()");
            assertEquals(script + " | WebView trace: " + diagnostic, expected, value);
        }

        // Record the transient same-cover fade in the browser, even if a slow
        // emulator does not service an instrumentation polling call until it ends.
        void assertSameCoverFade(String marker, String title) throws Exception {
            eval("(function(){window.sameCoverTrace=null;var observer=new MutationObserver(function(){"
                    + "var t=document.querySelector('#np-track-info .np-title');"
                    + "if(!t.hasAttribute('" + marker + "'))return;"
                    + "window.sameCoverTrace={artwork:!!document.querySelector("
                    + "'img.np-cover[data-lyrion-effect],img[data-lyrion-cover-wait],"
                    + ".np-bgnd>div[data-lyrion-effect],[data-lyrion-cover-overlay],"
                    + "[data-lyrion-visual-overlay=background],[data-lyrion-bg-hold]')};"
                    + "observer.disconnect();});observer.observe(document.getElementById('app'),"
                    + "{subtree:true,attributes:true,attributeFilter:['" + marker + "']});"
                    + "document.querySelector('#np-track-info .np-title').textContent='" + title + "';return true;})()");
            await("!!window.sameCoverTrace", "true");
            assertEquals("false", eval("window.sameCoverTrace.artwork"));
        }

        void install() throws Exception {
            install("crossfade");
        }

        void install(String mode) throws Exception {
            eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(), mode));
        }

        void replaceCover() throws Exception {
            eval("(function(){var old=document.querySelector('img.np-cover');"
                    + "var next=old.cloneNode(false);"
                    + "next.src='/slow.png';"
                    + "old.parentNode.replaceChild(next,old);"
                    + "document.querySelector('#np-track-info .np-title').textContent='New track';"
                    + "document.querySelector('.np-tech').textContent='MP3 2 / 8';"
                    + "document.querySelector('.np-pos').textContent='0:01';"
                    + "document.querySelector('.np-duration').textContent='5:00';"
                    + "document.querySelector('#pos-slider .value').style.width='0%';"
                    + "document.querySelector('#pos-slider .buffer').style.width='20%';"
                    + "document.documentElement.style.setProperty('--primary-color','rgb(20,80,200)');"
                    + "document.documentElement.style.setProperty('--highlight-rgb','20,80,200');"
                    // The oldest WebView has no CSS custom properties. Keep
                    // the fixture's palette change real on that engine too.
                    + "var bar=document.getElementById('pos-slider');"
                    + "if(!window.CSS||!CSS.supports||!CSS.supports('color','var(--primary-color)')){"
                    + "bar.style.setProperty('background-color','rgba(20,80,200,.25)','important');"
                    + "bar.children[0].style.backgroundColor='rgb(20,80,200)';"
                    + "bar.children[1].style.backgroundColor='rgb(20,80,200)';}"
                    + "document.querySelector('.np-bgnd>div').style.backgroundImage='url(/slow.png)';"
                    + "return true;})()");
            assertTrue("Replacement cover requested", requested.await(4, TimeUnit.SECONDS));
        }

        void changeArtwork(String cover, String background, String title) throws Exception {
            eval("(function(){var old=document.querySelector('img.np-cover');"
                    + "var next=old.cloneNode(false);next.src='" + cover + "';"
                    + "old.parentNode.replaceChild(next,old);"
                    + "document.querySelector('#np-track-info .np-title').textContent='" + title + "';"
                    + "document.querySelector('.np-bgnd>div').style.backgroundImage='url(" + background + ")';"
                    + "return true;})()");
        }

        void assertHeld() throws Exception {
            await(MASKED, "true");
            assertEquals("false", eval(READY));
            assertEquals("true", eval(OVERLAY));
            assertEquals("\"Old track\"", eval(
                    "document.querySelector('[data-lyrion-visual-overlay=text] .np-title').textContent"));
            assertEquals("false", eval("!!document.querySelector('[data-lyrion-text-fade],[data-lyrion-effect]')"));
        }

        void assertClean() throws Exception {
            await(OVERLAY, "false");
            assertEquals("false", eval("!!document.querySelector('[data-lyrion-visual-overlay],"
                    + "[data-lyrion-visual-wait],[data-lyrion-bg-hold],[data-lyrion-text-fade],"
                    + "[data-lyrion-cover-wait],[data-lyrion-effect]')"));
        }

        // Observe transient markers in the browser rather than racing the
        // 1.5-second animation with several instrumentation round trips.
        // Update real native playback fields at fade start; a second observer
        // delivery verifies that these updates did not cancel the animation.
        void observeFade() throws Exception {
            eval("(function(){var t=window.fadeTrace={started:false,finished:false,afterUpdate:false};"
                    + "var marker='data-lyrion-text-fade',bar=document.getElementById('pos-slider');"
                    + "var pos=document.querySelector('.np-pos:not([data-lyrion-visual-overlay])');"
                    + "var observer,timer;function record(){"
                    + "var count=document.querySelectorAll('['+marker+']').length;"
                    + "if(!t.started&&count){t.started=true;t.startedAt=Date.now();"
                    + "t.count=count;t.bar=bar.hasAttribute(marker);"
                    + "t.text=document.getElementById('np-track-info').hasAttribute(marker);"
                    + "t.outgoing=!!document.querySelector('[data-lyrion-visual-overlay=text]');"
                    + "t.extra=document.querySelectorAll('[data-lyrion-visual-overlay=extra-text]').length;"
                    + "t.progress=!!document.querySelector('[data-lyrion-visual-overlay=progress]');"
                    + "t.unmasked=!document.querySelector('img[data-lyrion-cover-wait]');"
                    + "t.color=getComputedStyle(bar.children[0]).backgroundColor;"
                    + "var css=getComputedStyle(bar);t.animation=css.animationName||css.webkitAnimationName;"
                    + "t.duration=parseFloat(css.animationDuration||css.webkitAnimationDuration)*1000;"
                    + "t.previousTime=pos.textContent;"
                    + "pos.textContent='0:02';bar.children[0].style.width='10%';return;}"
                    + "if(t.started&&!t.afterUpdate){t.afterUpdate=true;"
                    + "t.live=pos.textContent==='0:02'&&bar.children[0].style.width==='10%';"
                    + "t.stillFading=bar.hasAttribute(marker)&&count===6;}"
                    + "if(t.started&&!count){t.finished=true;t.elapsed=Date.now()-t.startedAt;"
                    + "observer.disconnect();clearInterval(timer);}"
                    + "}observer=new MutationObserver(record);observer.observe(document.getElementById('app'),{subtree:true,"
                    + "attributes:true,attributeFilter:[marker,'style'],childList:true,characterData:true});"
                    + "timer=setInterval(record,40);return true;})()");
        }

        void assertRecordedFade() throws Exception {
            await("window.fadeTrace.finished", "true");
            assertEquals("Track marker, title, extras and progress start together", "6", eval("window.fadeTrace.count"));
            assertEquals("Progress animates", "true", eval("window.fadeTrace.bar"));
            assertEquals("Track text animates", "true", eval("window.fadeTrace.text"));
            assertEquals("Outgoing text retained", "true", eval("window.fadeTrace.outgoing"));
            assertEquals("Three outgoing extra fields", "3", eval("window.fadeTrace.extra"));
            assertEquals("Outgoing progress retained", "true", eval("window.fadeTrace.progress"));
            assertEquals("Artwork unmasked at fade start", "true", eval("window.fadeTrace.unmasked"));
            assertEquals("Native animation name", "\"lyrionIncomingText\"", eval("window.fadeTrace.animation"));
            assertEquals("Native animation duration", "1500", eval("window.fadeTrace.duration"));
            assertEquals("Initial live playback time", "\"0:01\"", eval("window.fadeTrace.previousTime"));
            assertEquals("Playback remains live", "true", eval("window.fadeTrace.live"));
            assertEquals("Playback update does not cancel fade", "true", eval("window.fadeTrace.stillFading"));
            assertTrue("Fade was removed prematurely: " + eval("window.fadeTrace.elapsed"),
                    Double.parseDouble(eval("window.fadeTrace.elapsed")) >= 1400);
        }

        @Override public void close() {
            release.countDown();
            releaseBackground.countDown();
            try { server.close(); } catch (IOException ignored) { }
            requests.shutdownNow();
            scenario.onActivity(activity -> {
                WebView view = web.get();
                if (view != null) {
                    if (view.getParent() instanceof FrameLayout)
                        ((FrameLayout) view.getParent()).removeView(view);
                    view.stopLoading();
                    view.destroy();
                }
            });
            scenario.close();
        }
    }

    @Test public void parallelArtworkReadinessHoldsBothOrders() throws Exception {
        for (boolean coverFirst : new boolean[]{true, false}) {
            try (Fixture f = new Fixture("6.5.0", true)) {
                f.install(coverFirst ? "sync" : "crossfade");
                f.await(READY, "true");
                f.eval("window.oldBackground=getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage");
                f.changeArtwork("/slow.png", "/background.png", "New track");
                assertTrue("Cover request must start independently", f.requested.await(4, TimeUnit.SECONDS));
                assertTrue("Background request must start independently", f.backgroundRequested.await(4, TimeUnit.SECONDS));
                f.assertHeld();
                if (coverFirst) {
                    f.release.countDown();
                    f.await("document.querySelector('img.np-cover').complete", "true");
                    assertEquals("true", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage===window.oldBackground"));
                } else {
                    f.releaseBackground.countDown();
                    SystemClock.sleep(300);
                    assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=background]')"));
                }
                f.assertHeld();
                f.release.countDown();
                f.releaseBackground.countDown();
                f.await(READY, "true");
                f.assertClean();
                assertEquals("\"New track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
            }
        }
    }

    @Test public void backgroundDecodeIsRequiredEvenForSharedUrl() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install("blur-crossfade");
            f.await(READY, "true");
            // Gate only the detached background probe, including on legacy
            // WebViews where the native image uses the load-event fallback.
            f.eval("(function(){var NativeImage=window.Image;window.Image=function(){"
                    + "var img=new NativeImage();img.decode=function(){return {then:function(ok){"
                    + "window.finishBackgroundDecode=ok;}};};return img;};return true;})()");
            f.replaceCover();
            f.release.countDown();
            f.await("typeof window.finishBackgroundDecode==='function'", "true");
            f.await("document.querySelector('img.np-cover').complete", "true");
            f.assertHeld();
            f.eval("window.finishBackgroundDecode()");
            f.await(READY, "true");
            f.assertClean();
        }
    }

    @Test public void cachedArtworkAndLegacyLoadFallback() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval("(function(){HTMLImageElement.prototype.decode=undefined;"
                    + "var img=new Image();img.onload=function(){window.cached=true;};"
                    + "img.src='/fast.png';return true;})()");
            f.await("window.cached===true", "true");
            f.install("sync");
            f.await(READY, "true");
            f.changeArtwork("/fast.png", "/fast.png", "Cached track");
            f.await(READY, "true");
            f.assertClean();
            assertEquals("\"Cached track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
        }
    }

    @Test public void animationsOffStillWaitsForBackgroundWithoutFade() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(),
                    "crossfade", "crossfade", "crossfade", 1500, false));
            f.await(READY, "true");
            f.eval("(function(){window.fadeSeen=false;new MutationObserver(function(){"
                    + "if(document.querySelector('[data-lyrion-text-fade],[data-lyrion-effect]'))window.fadeSeen=true;"
                    + "}).observe(document.getElementById('app'),{subtree:true,attributes:true});return true;})()");
            f.changeArtwork("/slow.png", "/background.png", "New track");
            assertTrue(f.backgroundRequested.await(4, TimeUnit.SECONDS));
            f.release.countDown();
            f.await("document.querySelector('img.np-cover').complete", "true");
            f.assertHeld();
            assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-bg-hold]')"));
            f.releaseBackground.countDown();
            f.await(READY, "true");
            f.assertClean();
            assertEquals("false", f.eval("window.fadeSeen"));
        }
    }

    @Test public void disabledBackgroundAndSameArtworkDoNotCreateProbes() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval("document.querySelector('.np-bgnd>div').className='np-bgnd-cover-none'");
            f.install("sync");
            f.await(READY, "true");
            f.eval("(function(){window.probes=0;var NativeImage=window.Image;window.Image=function(){"
                    + "window.probes++;return new NativeImage();};return true;})()");
            f.changeArtwork("/slow.png", "/background.png", "New track");
            f.await(MASKED, "true");
            f.release.countDown();
            f.await(READY, "true");
            f.assertClean();
            f.assertSameCoverFade("data-lyrion-text-fade", "Same album");
            assertEquals("0", f.eval("window.probes"));
        }
    }

    @Test public void staleBackgroundDecodeCannotFinishNewerTrack() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install("sync");
            f.await(READY, "true");
            f.eval("(function(){var NativeImage=window.Image;window.Image=function(){"
                    + "var img=new NativeImage();if(!window.firstProbe){window.firstProbe=true;"
                    + "img.decode=function(){return {then:function(ok){window.staleDecode=ok;}};};}"
                    + "return img;};return true;})()");
            f.changeArtwork("/slow.png", "/background.png", "Stale track");
            f.release.countDown();
            f.releaseBackground.countDown();
            f.await("typeof window.staleDecode==='function'", "true");
            f.assertHeld();
            f.changeArtwork("/fast.png", "/fast.png", "Latest track");
            f.await(READY, "true");
            f.assertClean();
            f.eval("window.staleDecode()");
            assertEquals("true", f.eval(READY));
            assertEquals("\"Latest track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
            f.assertClean();
        }
    }

    @Test public void imageAndDecodeFailuresAndTimeoutRestoreNativeRendering() throws Exception {
        for (String failure : new String[]{"cover", "background", "decode", "timeout"}) {
            try (Fixture f = new Fixture("6.5.0", true)) {
                f.install("sync");
                f.await(READY, "true");
                if (failure.equals("decode")) {
                    f.eval("(function(){var NativeImage=window.Image;window.Image=function(){"
                            + "var img=new NativeImage();img.decode=function(){return {then:function(ok,fail){fail();}};};"
                            + "return img;};return true;})()");
                }
                f.changeArtwork(failure.equals("cover") ? "/missing.png" : "/fast.png",
                        failure.equals("background") ? "/missing.png" :
                                failure.equals("timeout") ? "/background.png" : "/fast.png", "Failed track");
                if (failure.equals("timeout")) f.await(MASKED, "true");
                // Allow the production eight-second timeout plus emulator scheduling margin.
                f.await(STATUS, failure.equals("timeout") ? "\"load-timeout\"" : "\"decode-fallback\"",
                        failure.equals("timeout") ? 15000 : 8000);
                f.assertClean();
                assertEquals("\"visible\"", f.eval("getComputedStyle(document.getElementById('np-track-info')).visibility"));
                assertEquals("\"Failed track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
            }
        }
    }

    @Test public void heldTrackTextPreservesNativeRowGeometryAndSpacing() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            String measure = "(function(selector){var rows=document.querySelector(selector).children;"
                    + "var result=[];for(var i=0;i<rows.length;i++){var r=rows[i].getBoundingClientRect();"
                    + "result.push([r.left,r.top,r.width,r.height].map(Math.round));}"
                    + "return JSON.stringify(result);})";
            String before=f.eval(measure+"('#np-track-info')");
            assertEquals("3", f.eval("document.querySelector('#np-track-info').children.length"));
            assertEquals("true", f.eval("(function(){var p=document.querySelector('#np-track-info').children;"
                    + "return p[1].getBoundingClientRect().top-p[0].getBoundingClientRect().bottom>=7"
                    + "&&p[2].getBoundingClientRect().top-p[1].getBoundingClientRect().bottom>=7;})()"));
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("The temporary text must preserve every native row's bounds",
                    before, f.eval(measure+"('[data-lyrion-visual-overlay=text]')"));
            assertEquals("\"Old album\"", f.eval(
                    "document.querySelector('[data-lyrion-visual-overlay=text]').children[2].textContent"));
            f.release.countDown();
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-visual-wait]')"));
            assertEquals("\"static\"", f.eval(
                    "getComputedStyle(document.querySelector('#np-track-info .np-title')).position"));
        }
    }

    @Test public void wrappedArtistRetainsInlineTypographyAndLineSpacing() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            // Model the Material 6.5.0 artist HTML: smaller context prefix,
            // followed by a long linked artist rendered on several lines.
            // Unitless line-height reproduces inheritance of different sizes.
            f.eval("(function(){var s=document.createElement('style');"
                    + "s.textContent='#np-track-info .np-text-landscape{font:18px/1.5 sans-serif!important}"
                    + "#np-track-info .ext-details{font-size:75%;opacity:.6}"
                    + "#np-track-info .link-item{font-size:100%;line-height:1.5}';"
                    + "document.head.appendChild(s);"
                    + "document.querySelector('#np-track-info .np-text-landscape').innerHTML="
                    + "'<obj class=ext-details>von</obj> <obj class=link-item>Carlos Santana &amp; Mahavishnu John McLaughlin</obj>';"
                    + "return true;})()");
            f.install();
            f.await(READY, "true");
            String measure="(function(selector){var e=document.querySelector(selector);"
                    + "var p=e.getBoundingClientRect(),r=document.createRange(),rows=[];"
                    + "r.selectNodeContents(e);var rs=r.getClientRects();"
                    + "for(var i=0;i<rs.length;i++)rows.push([Math.round(rs[i].left-p.left),"
                    + "Math.round(rs[i].top-p.top),Math.round(rs[i].width),Math.round(rs[i].height)]);"
                    + "return JSON.stringify(rows);})";
            String before=f.eval(measure+"('#np-track-info .link-item')");
            assertEquals("true",f.eval("(function(){var r=document.createRange();"
                    + "r.selectNodeContents(document.querySelector('#np-track-info .link-item'));"
                    + "return r.getClientRects().length>1;})()"));
            String metrics="(function(selector){var e=document.querySelector(selector),s=getComputedStyle(e);"
                    + "return JSON.stringify([s.fontSize,s.lineHeight,s.letterSpacing,s.verticalAlign,s.opacity]);})";
            String prefixBefore=f.eval(metrics+"('#np-track-info .ext-details')");
            String artistBefore=f.eval(metrics+"('#np-track-info .link-item')");
            f.replaceCover();
            f.await(MASKED,"true");
            assertEquals(prefixBefore,f.eval(metrics+"('[data-lyrion-visual-overlay=text] .ext-details')"));
            assertEquals(artistBefore,f.eval(metrics+"('[data-lyrion-visual-overlay=text] .link-item')"));
            assertEquals("The outgoing artist must retain its actual wrapped line boxes",
                    before,f.eval(measure+"('[data-lyrion-visual-overlay=text] .link-item')"));
            f.release.countDown();
            f.await(OVERLAY,"false");
        }
    }

    @Test public void sequentialTrackTextKeepsProgressCrossfadeAndSharedDuration() throws Exception {
        assertEquals("crossfade", CoverTransition.normalizeTextMode(null));
        assertEquals("crossfade", CoverTransition.normalizeTextMode("unknown"));
        assertEquals("sequential", CoverTransition.normalizeTextMode("sequential"));
        for (String mode : CoverTransition.EFFECT_KEYS) {
            assertEquals(mode, CoverTransition.normalizeTextMode(mode));
            assertEquals(mode, CoverTransition.normalizeCoverMode(mode));
            assertEquals(mode, CoverTransition.normalizeMode(mode));
        }
        assertEquals(1500, CoverTransition.normalizeDuration(42));
        for (int ms : CoverTransition.DURATIONS_MS) assertEquals(ms, CoverTransition.normalizeDuration(ms));
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(), "sync", "sequential", 2000));
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.trackTextMode", "\"sequential\"");
            f.await("window.__lyrionCoverTransition.duration", "2000");
            // Install a browser-side observer before the same-cover mutation.
            // Read all markers in the same delivery, not across test RPCs.
            f.eval("(function(){window.textTrace=null;var obs=new MutationObserver(function(){"
                    + "var nodes=document.querySelectorAll('[data-lyrion-text-fade]:not([data-lyrion-text-fade=selective])');"
                    + "if(nodes.length!==4)return;"
                    + "var modes=[],names=[],durations=[];"
                    + "for(var i=0;i<nodes.length;i++){var n=nodes[i],s=getComputedStyle(n);"
                    + "modes.push(n.getAttribute('data-lyrion-text-fade'));"
                    + "names.push(s.animationName||s.webkitAnimationName);"
                    + "durations.push(parseFloat(s.animationDuration||s.webkitAnimationDuration)*1000);}"
                    + "var bar=document.getElementById('pos-slider');"
                    + "var out=document.querySelector('[data-lyrion-visual-overlay=text] .np-title');"
                    + "var oldBar=document.querySelector('[data-lyrion-visual-overlay=progress]');"
                    + "window.textTrace={texts:modes.filter(function(m){return m==='sequential';}).length,"
                    + "textNames:names.filter(function(n){return n==='lyrionIncomingSequentialText';}).length,"
                    + "bar:bar.getAttribute('data-lyrion-text-fade'),"
                    + "barName:getComputedStyle(bar).animationName||getComputedStyle(bar).webkitAnimationName,"
                    + "duration:durations.every(function(d){return d===2000;}),"
                    + "out:parseFloat(getComputedStyle(out).transitionDuration||getComputedStyle(out).webkitTransitionDuration)*1000,"
                    + "oldBar:parseFloat(getComputedStyle(oldBar).transitionDuration||getComputedStyle(oldBar).webkitTransitionDuration)*1000,"
                    + "artwork:!!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-bg-hold],[data-lyrion-visual-overlay=background]')};"
                    + "obs.disconnect();});obs.observe(document.getElementById('app'),{subtree:true,attributes:true,attributeFilter:['data-lyrion-text-fade']});"
                    + "document.querySelector('#np-track-info .np-title').textContent='Same cover next track';return true;})()");
            f.await("!!window.textTrace", "true");
            assertEquals("3", f.eval("window.textTrace.texts"));
            assertEquals("3", f.eval("window.textTrace.textNames"));
            assertEquals("\"crossfade\"", f.eval("window.textTrace.bar"));
            assertEquals("\"lyrionIncomingText\"", f.eval("window.textTrace.barName"));
            assertEquals("true", f.eval("window.textTrace.duration"));
            assertEquals("1000", f.eval("window.textTrace.out"));
            assertEquals("2000", f.eval("window.textTrace.oldBar"));
            assertEquals("false", f.eval("window.textTrace.artwork"));
            f.await("!document.querySelector('[data-lyrion-text-fade],[data-lyrion-visual-overlay]')", "true");
            f.install();
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.trackTextMode", "\"crossfade\"");
            f.await("window.__lyrionCoverTransition.duration", "1500");
        }
    }

    @Test public void scaleAndFadeShrinksThenGrowsWithoutChangingProgress() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(), "scale", "scale", 1000));
            f.await(READY, "true");
            f.eval("(function(){window.scaleTrace=null;var obs=new MutationObserver(function(){"
                    + "var t=document.querySelector('#np-track-info .np-title'),b=document.getElementById('pos-slider');"
                    + "var out=document.querySelector('[data-lyrion-visual-overlay=text] .np-title');"
                    + "if(!out||!t.hasAttribute('data-lyrion-effect')||!b.hasAttribute('data-lyrion-text-fade'))return;"
                    + "var rules='',styles=document.querySelectorAll('style');"
                    + "for(var i=0;i<styles.length;i++)if(styles[i].textContent.indexOf('lyrionEffect')>=0)rules+=styles[i].textContent;"
                    + "window.scaleTrace={old:out.hasAttribute('data-lyrion-effect'),"
                    + "bar:b.getAttribute('data-lyrion-text-fade'),barEffect:b.hasAttribute('data-lyrion-effect'),"
                    + "shrink:rules.indexOf('scale(0.955)')>=0,normal:rules.indexOf('scale(1)')>=0,"
                    + "enlarged:rules.indexOf('scale(1.045)')>=0,"
                    + "artwork:!!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-bg-hold],[data-lyrion-visual-overlay=background]')};"
                    + "obs.disconnect();});obs.observe(document.getElementById('app'),{subtree:true,attributes:true,attributeFilter:['data-lyrion-effect','data-lyrion-text-fade']});"
                    + "document.querySelector('#np-track-info .np-title').textContent='Scale next track';return true;})()");
            f.await("!!window.scaleTrace", "true");
            assertEquals("true", f.eval("window.scaleTrace.old"));
            assertEquals("\"crossfade\"", f.eval("window.scaleTrace.bar"));
            assertEquals("false", f.eval("window.scaleTrace.barEffect"));
            assertEquals("true", f.eval("window.scaleTrace.shrink&&window.scaleTrace.normal"));
            assertEquals("false", f.eval("window.scaleTrace.enlarged||window.scaleTrace.artwork"));
            f.await("!document.querySelector('[data-lyrion-effect],[data-lyrion-text-fade],[data-lyrion-visual-overlay]')", "true");
        }
    }

    @Test public void sequentialBackgroundUsesSingleNativeLayer() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(), "sequential", "sync", 2000));
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-bg-hold]')"));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=background]')"));
            f.eval("(function(){window.bgTrace=null;var obs=new MutationObserver(function(){"
                    + "var b=document.querySelector('.np-bgnd>div'),t=document.querySelector('#np-track-info .np-title');"
                    + "if(!b.hasAttribute('data-lyrion-effect')||!t.hasAttribute('data-lyrion-effect'))return;"
                    + "window.bgTrace={hold:b.hasAttribute('data-lyrion-bg-hold'),"
                    + "text:t.getAttribute('data-lyrion-text-fade'),"
                    + "duration:parseFloat(getComputedStyle(b).animationDuration||getComputedStyle(b).webkitAnimationDuration)*1000};"
                    + "obs.disconnect();});obs.observe(document.getElementById('app'),{subtree:true,attributes:true,attributeFilter:['data-lyrion-effect']});return true;})()");
            f.release.countDown();
            f.await("!!window.bgTrace", "true");
            assertEquals("true", f.eval("window.bgTrace.hold"));
            assertEquals("\"sync\"", f.eval("window.bgTrace.text"));
            assertEquals("2000", f.eval("window.bgTrace.duration"));
            f.await("!document.querySelector('[data-lyrion-bg-hold],[data-lyrion-effect],[data-lyrion-text-fade],[data-lyrion-visual-overlay]')", "true");
        }
    }

    @Test public void blurCrossfadeUsesPairedLayersAndFullDurationForAllThreeGroups() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval("(function(){var b=document.querySelector('.np-bgnd>div');"
                    + "b.style.setProperty('-webkit-filter','brightness(0.8)');"
                    + "b.style.setProperty('filter','brightness(0.8)');return true;})()");
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(),
                    "blur-crossfade", "blur-crossfade", "blur-crossfade", 2000));
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=background]')"));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-bg-hold]')"));
            f.eval("(function(){window.blurTrace=null;var timer,obs;function record(){"
                    + "var marker='data-lyrion-effect',"
                    + "selectors=['img.np-cover','canvas[data-lyrion-cover-overlay]',"
                    + "'.np-bgnd>div:first-child','[data-lyrion-visual-overlay=background]',"
                    + "'#np-track-info .np-title','[data-lyrion-visual-overlay=text] .np-title'];"
                    + "var nodes=selectors.map(function(s){return document.querySelector(s);});"
                    + "if(!nodes.every(function(n){return n&&n.hasAttribute(marker);}))return;"
                    + "var styles=document.querySelectorAll('style'),rules='';"
                    + "for(var i=0;i<styles.length;i++)rules+=styles[i].textContent;"
                    + "var frames=nodes.map(function(n){var id=n.getAttribute(marker),"
                    + "start=rules.indexOf('@-webkit-keyframes '+id+'{'),end=rules.indexOf('@keyframes '+id+'{',start);"
                    + "return start>=0&&end>start?rules.substring(start,end):'';});"
                    + "var bar=document.getElementById('pos-slider');"
                    + "window.blurTrace={full:frames.every(function(f,i){"
                    + "var incoming=i%2===0,first=incoming?'0%{opacity:0;':'0%{opacity:1;',"
                    + "last=incoming?'100%{opacity:1;':'100%{opacity:0;';"
                    + "var split=f.indexOf(last);"
                    + "return f.indexOf(first)>=0&&split>0&&f.indexOf('50%')<0&&"
                    + "f.substring(0,split).indexOf(incoming?'blur(5px)':'blur(0px)')>=0&&"
                    + "f.substring(split).indexOf(incoming?'blur(0px)':'blur(5px)')>=0;}),"
                    + "duration:nodes.every(function(n){var css=getComputedStyle(n);"
                    + "return parseFloat(css.animationDuration)*1000===2000||parseFloat(css.webkitAnimationDuration)*1000===2000;}),"
                    + "nativeFilter:frames.slice(2,4).every(function(f){return f.indexOf('brightness(')>=0;}),"
                    + "bar:bar.getAttribute('data-lyrion-text-fade'),barEffect:bar.hasAttribute(marker),"
                    + "hold:!!document.querySelector('[data-lyrion-bg-hold]')};"
                    + "obs.disconnect();clearInterval(timer);} "
                    + "obs=new MutationObserver(record);obs.observe(document.getElementById('app'),"
                    + "{subtree:true,attributes:true,attributeFilter:['data-lyrion-effect']});"
                    + "timer=setInterval(record,40);return true;})()");
            f.release.countDown();
            f.await("!!window.blurTrace", "true");
            assertEquals("Full-duration blur keyframes", "true", f.eval("window.blurTrace.full"));
            assertEquals("All six animated nodes share duration", "true", f.eval("window.blurTrace.duration"));
            assertEquals("Native background filter preserved in both layers", "true", f.eval("window.blurTrace.nativeFilter"));
            assertEquals("\"crossfade\"", f.eval("window.blurTrace.bar"));
            assertEquals("false", f.eval("window.blurTrace.barEffect||window.blurTrace.hold"));
            f.await("!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-effect],[data-lyrion-visual-overlay],[data-lyrion-text-fade]')", "true");
            assertEquals("true", f.eval("(function(){var css=getComputedStyle(document.querySelector('.np-bgnd>div'));"
                    + "return (css.filter||'').indexOf('brightness(')>=0||(css.webkitFilter||'').indexOf('brightness(')>=0;})()"));
            // A metadata-only track change still leaves both artworks untouched.
            f.assertSameCoverFade("data-lyrion-effect", "Same cover next track");
        }
    }

    @Test public void coverScaleUsesSharedTimelineAndSurvivesPlaybackUpdates() throws Exception {
        assertEquals("crossfade", CoverTransition.normalizeCoverMode(null));
        assertEquals("crossfade", CoverTransition.normalizeCoverMode("unknown"));
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(),
                    "sync", "crossfade", "scale", 2000));
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.coverMode", "\"scale\"");
            f.replaceCover();
            f.await(MASKED, "true");
            f.eval("(function(){window.coverTrace=null;var obs=new MutationObserver(function(){"
                    + "var c=document.querySelector('img.np-cover'),o=document.querySelector('canvas[data-lyrion-cover-overlay]'),"
                    + "b=document.getElementById('pos-slider'),pos=document.querySelector('.np-pos:not([data-lyrion-visual-overlay])');"
                    + "if(window.coverTrace){"
                    + "window.coverTrace.live=!!o&&c.hasAttribute('data-lyrion-effect')&&"
                    + "o.hasAttribute('data-lyrion-effect')&&window.__lyrionCoverTransition.ready&&pos.textContent==='0:05';"
                    + "obs.disconnect();return;}"
                    + "if(!o||!c.hasAttribute('data-lyrion-effect')||!o.hasAttribute('data-lyrion-effect'))return;"
                    + "var css=getComputedStyle(c),rules='',styles=document.querySelectorAll('style');"
                    + "for(var i=0;i<styles.length;i++)if(styles[i].textContent.indexOf('lyrionEffect')>=0)rules+=styles[i].textContent;"
                    + "window.coverTrace={duration:parseFloat(css.animationDuration||css.webkitAnimationDuration)*1000,"
                    + "bar:b.getAttribute('data-lyrion-text-fade'),shrink:rules.indexOf('scale(0.955)')>=0,"
                    + "normal:rules.indexOf('scale(1)')>=0};"
                    + "pos.textContent='0:05';"
                    + "});obs.observe(document.getElementById('app'),"
                    + "{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['data-lyrion-effect']});return true;})()");
            f.release.countDown();
            f.await("!!window.coverTrace&&typeof window.coverTrace.live==='boolean'", "true");
            assertEquals("Native playback mutation must not cancel the cover fade", "true", f.eval("window.coverTrace.live"));
            assertEquals("2000", f.eval("window.coverTrace.duration"));
            assertEquals("\"crossfade\"", f.eval("window.coverTrace.bar"));
            assertEquals("true", f.eval("window.coverTrace.shrink&&window.coverTrace.normal"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-effect],[data-lyrion-cover-wait]')"));
            // Changing the mode on a reused document reinstalls the adapter;
            // metadata-only changes must not install cover effects.
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(),
                    "sync", "crossfade", "sync", 1500));
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.coverMode", "\"sync\"");
            f.assertSameCoverFade("data-lyrion-text-fade", "Same cover next track");
        }
    }

    @Test public void defaultBackgroundModeAndLegacyPreference() throws Exception {
        assertEquals("sync", CoverTransition.normalizeMode(null));
        assertEquals("sync", CoverTransition.normalizeMode("dim"));
        assertEquals("sync", CoverTransition.normalizeMode("sync"));
        assertEquals("sync", CoverTransition.normalizeMode("unknown"));
        assertEquals("crossfade", CoverTransition.normalizeMode("crossfade"));
        assertEquals("sync", CoverTransition.normalizeMode("none"));
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext()));
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.backgroundMode", "\"sync\"");
            f.await("window.__lyrionCoverTransition.coverMode", "\"crossfade\"");
            f.install("crossfade");
            f.await("window.__lyrionCoverTransition.backgroundMode", "\"crossfade\"");
            f.install("dim");
            f.await("window.__lyrionCoverTransition.backgroundMode", "\"sync\"");
        }
    }

    @Test public void standardBackgroundSwitchAndReuse() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            // Reinstall on the same document, as when returning from Settings.
            f.install("sync");
            f.await("window.__lyrionCoverTransition.backgroundMode", "\"sync\"");
            f.await(READY, "true");
            f.eval("window.oldBackground=getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=background]')"));
            assertEquals("false", f.eval("document.querySelector('.np-bgnd>div').hasAttribute('data-lyrion-visual-wait')"));
            assertEquals("true", f.eval(
                    "document.querySelector('.np-bgnd>div').hasAttribute('data-lyrion-bg-hold')"));
            assertEquals("true", f.eval(
                    "getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage===window.oldBackground"));
            f.release.countDown();
            f.await(MASKED, "false");
            f.await("!!document.querySelector('[data-lyrion-bg-hold]')", "false");
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-visual-wait],[data-lyrion-bg-hold]')"));
            assertEquals("true", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage.indexOf('slow.png')>=0"));
        }
    }

    @Test public void disablingAnimationsRestoresNativeUiAndAllowsReenable() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install("sync");
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("\"disabled\"", f.eval(CoverTransition.disableJavascript()));
            assertEquals("true", f.eval("typeof window.__lyrionCoverTransition==='undefined'"));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-cover-overlay],[data-lyrion-visual-wait],[data-lyrion-bg-hold],[data-lyrion-text-fade],[data-lyrion-cover-wait]')"));
            assertEquals("\"visible\"", f.eval("getComputedStyle(document.getElementById('pos-slider')).visibility"));
            assertEquals("true", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).backgroundImage.indexOf('slow.png')>=0"));
            f.release.countDown();
            f.install("sync");
            f.await(READY, "true");
            f.await("window.__lyrionCoverTransition.backgroundMode", "\"sync\"");
        }
    }

    @Test public void progressFillBufferAndPaletteStaySynchronizedWithArtwork() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install("sync");
            f.await(READY, "true");
            f.eval("document.querySelector('#pos-slider .value').style.width='85%'");
            String nativeBar = "document.getElementById('pos-slider')";
            String oldBar = "document.querySelector('[data-lyrion-visual-overlay=progress]')";
            double oldFillWidth = Double.parseDouble(f.eval(nativeBar + ".children[0].getBoundingClientRect().width"));
            double oldBufferWidth = Double.parseDouble(f.eval(nativeBar + ".children[1].getBoundingClientRect().width"));
            String oldBackground = f.eval("getComputedStyle(" + nativeBar + ").backgroundColor");
            String oldFillColor = f.eval("getComputedStyle(" + nativeBar + ".children[0]).backgroundColor");
            String oldBufferOpacity = f.eval("getComputedStyle(" + nativeBar + ".children[1]).opacity");
            assertTrue("Native fill has nonzero width", oldFillWidth > 0);
            assertTrue("Native buffer has nonzero width", oldBufferWidth > 0);
            assertEquals("Initial native fill color", "\"rgb(200, 40, 20)\"", oldFillColor);
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("\"hidden\"", f.eval("getComputedStyle(" + nativeBar + ").visibility"));
            assertEquals("Old fill width", oldFillWidth,
                    Double.parseDouble(f.eval(oldBar + ".children[0].getBoundingClientRect().width")), 1.0);
            assertEquals("Old buffer width", oldBufferWidth,
                    Double.parseDouble(f.eval(oldBar + ".children[1].getBoundingClientRect().width")), 1.0);
            assertEquals("Old bar background color", oldBackground, f.eval("getComputedStyle(" + oldBar + ").backgroundColor"));
            assertEquals("Old fill color", oldFillColor, f.eval("getComputedStyle(" + oldBar + ".children[0]).backgroundColor"));
            assertEquals("Old buffer opacity", oldBufferOpacity, f.eval("getComputedStyle(" + oldBar + ".children[1]).opacity"));
            f.observeFade();
            f.release.countDown();
            f.assertRecordedFade();
            assertEquals("New live fill color", "\"rgb(20, 80, 200)\"", f.eval("window.fadeTrace.color"));
            assertEquals("\"10%\"", f.eval(nativeBar + ".children[0].style.width"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=progress],[data-lyrion-text-fade],[data-lyrion-visual-wait]')"));
            assertEquals("\"visible\"", f.eval("getComputedStyle(document.getElementById('pos-slider')).visibility"));
        }
    }

    @Test public void delayedReplacementKeepsOldArtworkUntilNewImageIsReady() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(STATUS, "\"active\"");
            f.await(READY, "true");
            assertEquals("false", f.eval(OVERLAY));
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("true", f.eval(OVERLAY));
            assertEquals("\"hidden\"", f.eval(
                    "getComputedStyle(document.querySelector('img.np-cover')).visibility"));
            assertEquals("\"Old track\"", f.eval(
                    "document.querySelector('[data-lyrion-visual-overlay=text] .np-title').textContent"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.getElementById('np-track-info')).visibility"));
            assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=background]')"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).visibility"));
            assertEquals("\"3:42\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-pos').textContent"));
            assertEquals("\"4:12\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-duration').textContent"));
            assertEquals("\"FLAC 44.1 kHz 1 / 8\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-tech').textContent"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.querySelector('.np-pos:not([data-lyrion-visual-overlay])')).visibility"));
            f.observeFade();
            f.release.countDown();
            f.assertRecordedFade();
            assertEquals("\"visible\"", f.eval("getComputedStyle(document.getElementById('np-track-info')).visibility"));
            assertEquals("\"New track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
            assertEquals("\"0:02\"", f.eval("document.querySelector('.np-pos:not([data-lyrion-visual-overlay])').textContent"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-text-fade]')"));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-visual-wait]')"));
            f.await(READY, "true");
            assertEquals("\"active\"", f.eval(STATUS));
            assertEquals("\"visible\"", f.eval(
                    "getComputedStyle(document.querySelector('img.np-cover')).visibility"));
        }
    }

    @Test public void hiddenTechnicalInfoAndTimesStayHiddenDuringFade() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval("(function(){var s=document.createElement('style');"
                    + "s.textContent='.np-tech,.np-pos,.np-duration,#pos-slider{display:none!important}';"
                    + "document.head.appendChild(s);return true;})()");
            f.install();
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("0", f.eval("document.querySelectorAll('[data-lyrion-visual-overlay=extra-text],[data-lyrion-visual-overlay=progress]').length"));
            f.release.countDown();
            f.await(MASKED, "false");
            assertEquals("true", f.eval("['.np-tech','.np-pos','.np-duration','#pos-slider'].every(function(s){"
                    + "return getComputedStyle(document.querySelector(s)).display==='none';})"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-text-fade],[data-lyrion-visual-wait]')"));
        }
    }

    @Test public void sameAlbumFadesTrackContentWithoutChangingEitherArtwork() throws Exception {
        for (String mode : new String[]{"sync", "crossfade"}) {
            try (Fixture f = new Fixture("6.5.0", true)) {
                f.install(mode);
                f.await(READY, "true");
                f.eval("window.oldCover=document.querySelector('img.np-cover');"
                        + "window.oldBg=document.querySelector('.np-bgnd>div');"
                        + "window.oldBgImage=window.oldBg.style.backgroundImage");
                f.eval("(function(){window.albumTrace=null;var obs=new MutationObserver(function(){"
                        + "var t=document.getElementById('np-track-info');"
                        + "if(!t.hasAttribute('data-lyrion-text-fade'))return;"
                        + "var oldText=document.querySelector('[data-lyrion-visual-overlay=text] .np-title'),"
                        + "oldTime=document.querySelector('[data-lyrion-visual-overlay=extra-text].np-pos');"
                        + "window.albumTrace={title:oldText&&oldText.textContent,time:oldTime&&oldTime.textContent,"
                        + "progress:!!document.querySelector('[data-lyrion-visual-overlay=progress]')"
                        + "&&document.getElementById('pos-slider').hasAttribute('data-lyrion-text-fade'),"
                        + "artwork:window.oldCover===document.querySelector('img.np-cover')"
                        + "&&window.oldBg===document.querySelector('.np-bgnd>div')"
                        + "&&window.oldBg.style.backgroundImage===window.oldBgImage"
                        + "&&getComputedStyle(window.oldCover).visibility==='visible'"
                        + "&&getComputedStyle(window.oldBg).visibility==='visible'"
                        + "&&!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-cover-wait],"
                        + "[data-lyrion-visual-overlay=background],[data-lyrion-bg-hold]')};"
                        + "document.querySelector('.np-pos:not([data-lyrion-visual-overlay])').textContent='0:02';"
                        + "document.querySelector('#pos-slider .value').style.width='10%';"
                        + "obs.disconnect();});obs.observe(document.getElementById('app'),"
                        + "{subtree:true,attributes:true,attributeFilter:['data-lyrion-text-fade']});"
                        + "document.querySelector('#np-track-info .np-title').textContent='Same album';"
                        + "document.querySelector('.np-tech').textContent='MP3 2 / 8';"
                        + "document.querySelector('.np-pos').textContent='0:01';"
                        + "document.querySelector('.np-duration').textContent='5:00';"
                        + "document.querySelector('#pos-slider .value').style.width='0%';"
                        + "return true;})()");
                f.await("!!window.albumTrace", "true");
                assertEquals("\"Old track\"", f.eval("window.albumTrace.title"));
                assertEquals("\"3:42\"", f.eval("window.albumTrace.time"));
                assertEquals("true", f.eval("window.albumTrace.progress"));
                assertEquals("true", f.eval("window.albumTrace.artwork"));
                f.await("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-text-fade]')", "false");
                // Time, buffer and queue length updates must remain live.
                f.eval("document.querySelector('.np-pos').textContent='0:03';"
                        + "document.querySelector('#pos-slider .buffer').style.width='30%';"
                        + "document.querySelector('.np-tech').textContent='MP3 2 / 9'");
                assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-text-fade]')"));
                // A subsequent different cover still holds the latest track.
                f.replaceCover();
                f.await(MASKED, "true");
                assertEquals("\"Same album\"", f.eval(
                        "document.querySelector('[data-lyrion-visual-overlay=text] .np-title').textContent"));
                f.release.countDown();
                f.await(OVERLAY, "false");
            }
        }
    }

    @Test public void outgoingChangedTitleActuallyFadesInWebView() throws Exception {
        for(String mode:new String[]{"crossfade","sequential","scale","blur-crossfade"}){
            try(Fixture f=new Fixture("6.5.0",true)){
                f.eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext(),"sync",mode,1500));
                f.await(READY,"true");
                f.eval("(function(){window.opacityTrace=null;var obs=new MutationObserver(function(){"
                        + "var old=document.querySelector('[data-lyrion-visual-overlay=text] .np-title');"
                        + "var live=document.querySelector('#np-track-info .np-title');"
                        + "if(!old||!live.hasAttribute('data-lyrion-text-fade'))return;"
                        + "obs.disconnect();var first=parseFloat(getComputedStyle(old).opacity);"
                        + "setTimeout(function(){window.opacityTrace={first:first,second:parseFloat(getComputedStyle(old).opacity),"
                        + "priority:old.style.getPropertyPriority('opacity')};},450);"
                        + "});obs.observe(document.getElementById('app'),{subtree:true,attributes:true,"
                        + "attributeFilter:['data-lyrion-text-fade']});"
                        + "document.querySelector('#np-track-info .np-title').textContent='Changed track';return true;})()");
                f.await("!!window.opacityTrace","true");
                assertEquals("Snapshot opacity must not override animation ("+mode+")","\"\"",f.eval("window.opacityTrace.priority"));
                String trace=f.eval("JSON.stringify(window.opacityTrace)");
                assertEquals("Outgoing text must fade ("+mode+"): "+trace,"true",f.eval("window.opacityTrace.second<window.opacityTrace.first-0.02"));
                f.await("!!document.querySelector('[data-lyrion-effect],[data-lyrion-visual-overlay]')","false");
            }
        }
    }

    @Test public void unchangedMetadataMovesWhenTitleWraps() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            f.eval("(function(){window.rowTrace=null;var obs=new MutationObserver(function(){"
                    + "var rows=document.querySelector('#np-track-info').children;"
                    + "if(!rows[0].hasAttribute('data-lyrion-text-fade'))return;"
                    + "window.rowTrace={title:rows[0].getAttribute('data-lyrion-text-fade'),"
                    + "artistFade:rows[1].hasAttribute('data-lyrion-text-fade'),"
                    + "albumFade:rows[2].hasAttribute('data-lyrion-text-fade'),"
                    + "artistMoves:rows[1].hasAttribute('data-lyrion-effect'),"
                    + "albumMoves:rows[2].hasAttribute('data-lyrion-effect'),"
                    + "artwork:!!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-cover-wait]')};"
                    + "obs.disconnect();});obs.observe(document.getElementById('app'),"
                    + "{subtree:true,attributes:true,attributeFilter:['data-lyrion-text-fade']});"
                    + "document.querySelector('#np-track-info .np-title').textContent="
                    + "'A much longer title which wraps over multiple lines to move other labels';return true;})()");
            f.await("!!window.rowTrace", "true");
            assertEquals("\"crossfade\"", f.eval("window.rowTrace.title"));
            assertEquals("false", f.eval("window.rowTrace.artistFade||window.rowTrace.albumFade||window.rowTrace.artwork"));
            assertEquals("true", f.eval("window.rowTrace.artistMoves&&window.rowTrace.albumMoves"));
            f.await("!!document.querySelector('[data-lyrion-effect],[data-lyrion-visual-overlay]')", "false");
        }
    }

    @Test public void repeatedTitleWithDifferentQueuePositionFadesWithoutArtwork() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install("sync");
            f.await(READY, "true");
            f.eval("(function(){window.queueTrace=null;var obs=new MutationObserver(function(){"
                    + "if(!document.querySelector('#np-track-info[data-lyrion-text-fade]'))return;"
                    + "window.queueTrace={artwork:!!document.querySelector('[data-lyrion-cover-wait],[data-lyrion-cover-overlay],"
                    + "[data-lyrion-visual-overlay=background],[data-lyrion-bg-hold]')};obs.disconnect();"
                    + "});obs.observe(document.getElementById('app'),"
                    + "{subtree:true,attributes:true,attributeFilter:['data-lyrion-text-fade']});"
                    + "document.querySelector('.np-tech').lastChild.nodeValue=' 2 / 8';return true;})()");
            f.await("!!window.queueTrace", "true");
            assertEquals("false", f.eval("window.queueTrace.artwork"));
            f.await("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-text-fade]')", "false");
        }
    }

    @Test public void unexpectedDomWhileLoadingImmediatelyRestoresNativeRendering() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            f.eval("document.querySelector('img.np-cover').className='future-cover'");
            f.await(STATUS, "\"unsupported-dom\"");
            assertEquals("false", f.eval(MASKED));
            assertEquals("false", f.eval(OVERLAY));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay],[data-lyrion-visual-wait]')"));
            assertEquals("\"visible\"", f.eval(
                    "getComputedStyle(document.querySelector('img.future-cover')).visibility"));
            f.release.countDown();
        }
    }

    @Test public void compatibleDomWorksRegardlessOfMaterialRevision() throws Exception {
        for (String revision : new String[]{"6.5.1", "6.6.0", "DEV", null}) {
            try (Fixture f = new Fixture(revision, true)) {
                f.install();
                f.await(STATUS, "\"active\"");
                f.await(READY, "true");
                assertEquals("false", f.eval(OVERLAY));
                assertEquals("false", f.eval(MASKED));
            }
        }
    }

    @Test public void unknownInitialDomNeverInstallsOverlay() throws Exception {
        for (String revision : new String[]{"6.5.0", "6.6.0", null}) {
            try (Fixture f = new Fixture(revision, false)) {
                f.install();
                assertEquals("\"unsupported-dom\"", f.eval(STATUS));
                assertEquals("false", f.eval(OVERLAY));
                assertEquals("false", f.eval(MASKED));
            }
        }
    }
    private static final String TRACK_VISIBILITY =
            "getComputedStyle(document.getElementById('np-track-info')).visibility";
    private static final String CUSTOM_TRACK_FONT =
            "getComputedStyle(document.querySelector('.np-title')).fontFamily.indexOf('LyrionDisplay-arya')!==-1";

    private static void startWithDelayedFont(Fixture fixture) throws Exception {
        String setup = "(function(){var settings={colorUsage:'0',techInfo:'false',nowPlayingClock:'false',"
                + "nowPlayingTrackNum:'false',nowPlayingBackdrop:'true',nowPlayingContext:'true'};"
                + "Object.keys(settings).forEach(function(key){localStorage.setItem('lms-material::'+key,settings[key]);});"
                + "var fonts=document.fonts,load=fonts.load.bind(fonts);"
                + "var gate=new Promise(function(resolve){window.releaseStartupFont=resolve;});"
                + "fonts.load=function(font,text){window.startupFontRequested=true;"
                + "return Promise.all([load(font,text),gate]).then(function(results){"
                + "window.startupFontLoaded=results[0].some(function(face){return face.status==='loaded';});"
                + "return results[0];});};return true;})()";
            assertEquals("Startup fixture must seed Material settings", "true", fixture.eval(setup));
        assertEquals("\"ready\"", fixture.eval(NowPlayingDisplayOptions.script(0, true, false,
                true, false, false, false, true, true, "arya")));
    }

    @Test public void startupTextWaitsForChosenFontWithoutHidingOtherTrackElements() throws Exception {
        try (Fixture fixture = new Fixture("6.5.1", true)) {
            startWithDelayedFont(fixture);
            fixture.await("window.startupFontRequested", "true");
            assertEquals("\"hidden\"", fixture.eval(TRACK_VISIBILITY));
            assertEquals("true", fixture.eval("['.np-cover','#pos-slider'].every(function(selector){"
                    + "return getComputedStyle(document.querySelector(selector)).visibility==='visible';})"));
            fixture.eval("window.releaseStartupFont()");
            fixture.await(TRACK_VISIBILITY, "\"visible\"");
            assertEquals("true", fixture.eval("window.startupFontLoaded && " + CUSTOM_TRACK_FONT));
        }
    }

    @Test public void startupFontTimeoutRevealsTextWithoutDiscardingTheChosenFont() throws Exception {
        try (Fixture fixture = new Fixture("6.5.1", true)) {
            startWithDelayedFont(fixture);
            fixture.await("window.startupFontRequested", "true");
            fixture.await(TRACK_VISIBILITY, "\"visible\"", 5000);
            assertEquals("true", fixture.eval(CUSTOM_TRACK_FONT));
            fixture.eval("window.releaseStartupFont()");
            fixture.await("window.startupFontLoaded", "true");
            assertEquals("true", fixture.eval(CUSTOM_TRACK_FONT));
            assertEquals("\"visible\"", fixture.eval(TRACK_VISIBILITY));
        }
    }

    @Test public void bundledFontsLoadInActualWebViewAndKeepNativeTransitionContract() throws Exception {
        try (Fixture f = new Fixture("6.5.1", true)) {
            for (int i = 1; i < DisplayFonts.KEYS.length; i++) {
                String key = DisplayFonts.KEYS[i];
                StringBuilder css = new StringBuilder();
                DisplayFonts.appendCss(css, key);
                f.eval("(function(){var s=document.getElementById('font-test');"
                        + "if(!s){s=document.createElement('style');s.id='font-test';document.head.appendChild(s);}"
                        + "s.textContent='" + css + "';window.fontTest='pending';"
                        + "if(document.fonts&&document.fonts.load){document.fonts.load('400 24px LyrionDisplay-" + key + "')"
                        + ".then(function(faces){window.fontTest=faces.length&&faces[0].status==='loaded'?'loaded':'missing';},"
                        + "function(){window.fontTest='error';});}else{window.fontTest='unsupported';}return true;})()");
                f.await("window.fontTest", "\"loaded\"");
                assertEquals("true", f.eval("getComputedStyle(document.querySelector('.np-title')).fontFamily.indexOf('LyrionDisplay-" + key + "')!==-1"));
            }
            f.install();
            f.await(READY, "true");
            f.await(STATUS, "\"active\"");
        }
    }
}
