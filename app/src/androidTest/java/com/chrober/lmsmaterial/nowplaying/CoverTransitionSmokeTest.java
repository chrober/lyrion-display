package com.chrober.lmsmaterial.nowplaying;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.Base64;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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
        final byte[] nextImage = png(Color.BLUE);

        Fixture(String revision, boolean compatibleDom) throws Exception {
            scenario = ActivityScenario.launch(MainActivity.class);
            try {
                String initial = Base64.encodeToString(png(Color.RED), Base64.NO_WRAP);
                String html = "<!doctype html><html><head><meta name='viewport' "
                        + "content='width=device-width, initial-scale=1'>"
                        + "<script>const LMS_MATERIAL_REVISION='" + revision + "';</script>"
                        + "<style>.np-image-landscape{position:relative;width:120px;height:120px}"
                        + ".np-cover{width:120px;height:120px;object-fit:contain;opacity:1}"
                        + ".np-bgnd,.np-bgnd>div{position:fixed;top:0;left:0;width:180px;height:180px}"
                        + ".np-bgnd-cover{background-size:cover;background-position:center top;background-color:#222;filter:blur(4px)}"
                        + ".np-landscape-track-info{display:flex;width:180px;height:120px}"
                        + ".np-landscape-track-info div{margin:auto;width:100%;max-height:100%;overflow:auto}"
                        + ".np-landscape-track-info p{margin:8px 4px!important;line-height:20px}"
                        + ".np-landscape-track-info .np-title{font-size:18px;letter-spacing:1px}</style>"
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
                        + "<div><p class='np-pos'>3:42</p><div id='pos-slider'>progress</div>"
                        + "<p class='np-duration'>4:12</p></div></div></div></div></body></html>";
                scenario.onActivity(activity -> {
                    WebView view = new WebView(activity);
                    web.set(view);
                    view.getSettings().setJavaScriptEnabled(true);
                    FrameLayout root = activity.findViewById(android.R.id.content);
                    root.addView(view, new FrameLayout.LayoutParams(200, 200));
                    view.setWebViewClient(new WebViewClient() {
                        @Override public void onPageFinished(WebView view, String url) {
                            page.countDown();
                        }
                        private WebResourceResponse intercept(String url) {
                            if (!url.equals("https://example.invalid/slow.png")) return null;
                            requested.countDown();
                            try {
                                if (!release.await(10, TimeUnit.SECONDS))
                                    return new WebResourceResponse("image/png", null,
                                            new ByteArrayInputStream(new byte[0]));
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                            return new WebResourceResponse("image/png", null,
                                    new ByteArrayInputStream(nextImage));
                        }
                        @Override public WebResourceResponse shouldInterceptRequest(
                                WebView view, WebResourceRequest request) {
                            return intercept(request.getUrl().toString());
                        }
                        @SuppressWarnings("deprecation")
                        @Override public WebResourceResponse shouldInterceptRequest(
                                WebView view, String url) {
                            return intercept(url);
                        }
                    });
                    view.loadDataWithBaseURL(
                            "https://example.invalid/material/?css=msk--np-only&js=msk--np-only",
                            html, "text/html", "UTF-8", null);
                });
                assertTrue("Fixture page load", page.await(10, TimeUnit.SECONDS));
                await("document.querySelector('img.np-cover').complete && "
                        + "document.querySelector('img.np-cover').naturalWidth>0", "true");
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
            long deadline = SystemClock.elapsedRealtime() + 4500;
            String value;
            do {
                value = eval(script);
                if (expected.equals(value)) return;
                SystemClock.sleep(40);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertEquals(script, expected, value);
        }

        void install() throws Exception {
            eval(CoverTransition.javascript(ApplicationProvider.getApplicationContext()));
        }

        void replaceCover() throws Exception {
            eval("(function(){var old=document.querySelector('img.np-cover');"
                    + "var next=old.cloneNode(false);"
                    + "next.src='https://example.invalid/slow.png';"
                    + "old.parentNode.replaceChild(next,old);"
                    + "document.querySelector('#np-track-info .np-title').textContent='New track';"
                    + "document.querySelector('.np-tech').textContent='MP3 2 / 8';"
                    + "document.querySelector('.np-pos').textContent='0:01';"
                    + "document.querySelector('.np-duration').textContent='5:00';"
                    + "document.querySelector('.np-bgnd>div').style.backgroundImage='url(https://example.invalid/slow.png)';"
                    + "return true;})()");
            assertTrue("Replacement cover requested", requested.await(4, TimeUnit.SECONDS));
        }

        @Override public void close() {
            release.countDown();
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
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay]:not([data-lyrion-visual-overlay=background-current]),[data-lyrion-visual-wait]')"));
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

    @Test public void backgroundDoesNotSwitchRenderingAtTransitionBoundaries() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY,"true");
            assertEquals("true",f.eval("(function(){window.oldBg=document.querySelector('[data-lyrion-visual-overlay=background-current]');"
                    + "return !!window.oldBg&&getComputedStyle(window.oldBg).filter==='none';})()"));
            f.replaceCover();
            f.await(MASKED,"true");
            assertEquals("true",f.eval("window.oldBg===document.querySelector('[data-lyrion-visual-overlay=background]')"));
            f.release.countDown();
            f.await(MASKED,"false");
            assertEquals("true",f.eval("(function(){window.newBg=document.querySelector('[data-lyrion-visual-overlay=background-incoming]');return !!window.newBg;})()"));
            f.await(OVERLAY,"false");
            assertEquals("true",f.eval("window.newBg===document.querySelector('[data-lyrion-visual-overlay=background-current]')"));
            assertEquals("false",f.eval("document.documentElement.contains(window.oldBg)"));
            assertEquals("\"hidden\"",f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).visibility"));
            f.eval("document.querySelector('.np-bgnd>div').className='np-bgnd-cover-none'");
            f.await("!!document.querySelector('[data-lyrion-visual-overlay=background-current]')","false");
            assertEquals("false",f.eval("!!document.querySelector('[data-lyrion-background-held]')"));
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
            assertEquals("true", f.eval("document.querySelector('.np-bgnd>div').hasAttribute('data-lyrion-background-held')"));
            assertEquals("\"none\"", f.eval("getComputedStyle(document.querySelector('[data-lyrion-visual-overlay=background]')).filter"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).visibility"));
            assertEquals("\"3:42\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-pos').textContent"));
            assertEquals("\"4:12\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-duration').textContent"));
            assertEquals("\"FLAC 44.1 kHz 1 / 8\"", f.eval("document.querySelector('[data-lyrion-visual-overlay=extra-text].np-tech').textContent"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.querySelector('.np-pos:not([data-lyrion-visual-overlay])')).visibility"));
            f.release.countDown();
            f.await(MASKED, "false");
            assertEquals("true", f.eval("(function(){var old=document.querySelector('[data-lyrion-visual-overlay=background]'),"
                    + "next=document.querySelector('[data-lyrion-visual-overlay=background-incoming]');"
                    + "return !!old&&!!next&&getComputedStyle(old).filter==='none'&&getComputedStyle(next).filter==='none';})()"));
            assertEquals("\"visible\"", f.eval("getComputedStyle(document.getElementById('np-track-info')).visibility"));
            assertEquals("\"New track\"", f.eval("document.querySelector('#np-track-info .np-title').textContent"));
            // The outgoing text and the live incoming text animate together.
            assertEquals("true", f.eval("!!document.querySelector('[data-lyrion-visual-overlay=text]')"
                    + " && document.getElementById('np-track-info').hasAttribute('data-lyrion-text-fade')"
                    + " && document.querySelectorAll('[data-lyrion-visual-overlay=extra-text]').length===3"
                    + " && document.querySelectorAll('[data-lyrion-text-fade]').length===4"));
            f.eval("document.querySelector('.np-pos:not([data-lyrion-visual-overlay])').textContent='0:02'");
            assertEquals("\"0:02\"", f.eval("document.querySelector('.np-pos:not([data-lyrion-visual-overlay])').textContent"));
            assertEquals("false", f.eval("document.getElementById('pos-slider').hasAttribute('data-lyrion-text-fade')"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-text-fade]')"));
            assertEquals("1", f.eval("document.querySelectorAll('[data-lyrion-visual-overlay=background-current]').length"));
            assertEquals("\"hidden\"", f.eval("getComputedStyle(document.querySelector('.np-bgnd>div')).visibility"));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay]:not([data-lyrion-visual-overlay=background-current]),[data-lyrion-visual-wait]')"));
            f.await(READY, "true");
            assertEquals("\"active\"", f.eval(STATUS));
            assertEquals("\"visible\"", f.eval(
                    "getComputedStyle(document.querySelector('img.np-cover')).visibility"));
        }
    }

    @Test public void hiddenTechnicalInfoAndTimesStayHiddenDuringFade() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.eval("(function(){var s=document.createElement('style');"
                    + "s.textContent='.np-tech,.np-pos,.np-duration{display:none!important}';"
                    + "document.head.appendChild(s);return true;})()");
            f.install();
            f.await(READY, "true");
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("0", f.eval("document.querySelectorAll('[data-lyrion-visual-overlay=extra-text]').length"));
            f.release.countDown();
            f.await(MASKED, "false");
            assertEquals("true", f.eval("['.np-tech','.np-pos','.np-duration'].every(function(s){"
                    + "return getComputedStyle(document.querySelector(s)).display==='none';})"));
            f.await(OVERLAY, "false");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-text-fade],[data-lyrion-visual-wait]')"));
        }
    }

    @Test public void sameAlbumTextRemainsImmediateAndUpdatesHeldSnapshot() throws Exception {
        try (Fixture f = new Fixture("6.5.0", true)) {
            f.install();
            f.await(READY, "true");
            f.eval("document.querySelector('#np-track-info .np-title').textContent='Same album'");
            f.await("document.querySelector('#np-track-info .np-title').textContent", "\"Same album\"");
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay]:not([data-lyrion-visual-overlay=background-current]),[data-lyrion-visual-wait]')"));
            f.replaceCover();
            f.await(MASKED, "true");
            assertEquals("\"Same album\"", f.eval(
                    "document.querySelector('[data-lyrion-visual-overlay=text] .np-title').textContent"));
            f.release.countDown();
            f.await(OVERLAY, "false");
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
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-background-held],[data-lyrion-visual-overlay=background-current]')"));
            assertEquals("false", f.eval(MASKED));
            assertEquals("false", f.eval(OVERLAY));
            assertEquals("false", f.eval("!!document.querySelector('[data-lyrion-visual-overlay]:not([data-lyrion-visual-overlay=background-current]),[data-lyrion-visual-wait]')"));
            assertEquals("\"visible\"", f.eval(
                    "getComputedStyle(document.querySelector('img.future-cover')).visibility"));
            f.release.countDown();
        }
    }

    @Test public void unknownVersionAndUnknownInitialDomNeverInstallOverlay() throws Exception {
        try (Fixture f = new Fixture("6.6.0", true)) {
            f.install();
            assertEquals("\"unsupported-version\"", f.eval(STATUS));
            assertEquals("false", f.eval(OVERLAY));
            assertEquals("false", f.eval(MASKED));
        }
        try (Fixture f = new Fixture("6.5.0", false)) {
            f.install();
            assertEquals("\"unsupported-dom\"", f.eval(STATUS));
            assertEquals("false", f.eval(OVERLAY));
            assertEquals("false", f.eval(MASKED));
        }
    }
}
