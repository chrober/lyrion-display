import base64
import re

from playwright.sync_api import sync_playwright
from pathlib import Path
html='''<html><head><style>.np-image-landscape{position:relative;width:120px;height:120px}.np-cover{width:120px;height:120px;object-fit:contain;opacity:1}.np-bgnd,.np-bgnd>div{position:fixed;top:0;left:300px;width:180px;height:180px}.np-bgnd-cover{background-size:cover}.np-landscape-track-info{display:flex;width:180px;height:220px}.np-landscape-track-info div{margin:auto;width:100%;max-height:100%;overflow:auto}.np-landscape-track-info p{margin:8px 4px;line-height:20px}.pbar{width:120px;height:5px}.pbar>div{height:5px}</style></head><body><div id="app"><div class="np-bgnd"><div class="np-bgnd-cover"></div></div><div id="np-page"><div class="np-image-landscape"><img class="np-cover" src="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAF0lEQVR4nGO8w0AaYCJR/aiGUQ1DSAMA1RIA/DQleeMAAAAASUVORK5CYII="></div><div class="np-landscape-track-info"><div id="np-track-info"><p class="np-title">Old track</p><p class="np-text-landscape">Old artist</p><p class="np-text-landscape">Old album</p></div></div><div class="np-controls"><div class="np-tech"><obj>FLAC</obj> 1 / 8</div><div><p class="np-pos">3:42</p><div id="pos-slider" class="pbar np-slider"><div class="value"></div><div class="buffer"></div></div><p class="np-duration">4:12</p></div></div></div></div></body></html>'''
MODES = ("sync", "sequential", "crossfade", "soft", "slide", "scale", "blur", "blur-crossfade", "wipe")
SCRIPT = Path("app/src/main/assets/cover-transition.js").read_text()
MARKERS = "[data-lyrion-effect],[data-lyrion-text-fade],[data-lyrion-visual-overlay]"


def rows(page):
    return page.evaluate("""() => [...document.querySelector('#np-track-info').children].map(n => ({
        text:n.textContent, fade:n.getAttribute('data-lyrion-text-fade'),
        effect:n.getAttribute('data-lyrion-effect'), transform:getComputedStyle(n).transform
    }))""")


def check_artwork_identity(browser, delivery):
    png = base64.b64decode(re.search(r'data:image/png;base64,([^"]+)', html)[1])
    page = browser.new_page()
    page.route("**/music/**", lambda route: route.fulfill(content_type="image/png", body=png))
    page.route("**/?css=*", lambda route: route.fulfill(content_type="text/html", body=html))
    page.goto("http://test.local/?css=msk--np-only&js=msk--np-only")
    page.evaluate("""() => {
        const listeners = new Set();
        window.bus = {
            $on(event, callback) { if (event === 'playerStatus') listeners.add(callback); },
            $off(event, callback) { listeners.delete(callback); }
        };
        window.publishStatus = (coverid, album_id) => {
            for (const listener of listeners) listener({current: {coverid, album_id}});
        };
        window.art = coverid => {
            const old = document.querySelector('.np-cover'), next = old.cloneNode(false);
            next.src = '/music/' + coverid + '/cover_1024x1024_f';
            old.replaceWith(next);
            document.querySelector('.np-bgnd-cover').style.backgroundImage = 'url(' + next.getAttribute('src') + ')';
        };
        window.track = title => { document.querySelector('.np-title').textContent = title; };
        window.art('00be435b');
        const cover = '[data-lyrion-cover-overlay]:not([data-lyrion-cover-overlay=hold])';
        const background = '[data-lyrion-visual-overlay=background],[data-lyrion-bg-hold]';
        window.artworkTouched = {cover: false, background: false};
        new MutationObserver(() => {
            if (document.querySelector(cover)) window.artworkTouched.cover = true;
            if (document.querySelector(background)) window.artworkTouched.background = true;
        }).observe(document.getElementById('app'), {subtree: true, childList: true, attributes: true});
        window.listenerCount = () => listeners.size;
    }""")
    startup_cover = {
        "same album, late subscription": "00be435b",
        "new album, startup status for another cover": "ae88bcdc",
    }.get(delivery)
    if startup_cover:
        page.evaluate("""coverid => {
            window.bus.$emit = event => {
                if (event === 'refreshStatus') Promise.resolve().then(() => window.publishStatus(coverid, 209785));
            };
        }""", startup_cover)
    script = SCRIPT.replace("/*__BACKGROUND_MODE__*/'sync'", "'crossfade'")
    page.add_script_tag(content=script.replace("/*__TRACK_TEXT_MODE__*/'crossfade'", "'sequential'"))
    page.wait_for_function("window.__lyrionCoverTransition.ready")
    if not startup_cover:
        page.evaluate("window.publishStatus('00be435b', 209785)")
    progress = "#pos-slider[data-lyrion-text-fade=crossfade]"
    if startup_cover:
        page.evaluate("window.publishStatus('98de6215', 209785); window.art('98de6215'); window.track('Fire')")
    elif delivery == "same album, artwork first":
        page.evaluate("window.publishStatus('98de6215', 209785); window.art('98de6215')")
        page.wait_for_function("window.__lyrionCoverTransition.ready")
        page.evaluate("window.track('Fire')")
    elif delivery == "same album, slow cover load":
        delayed = []
        page.route("**/music/98de6215/**", lambda route: delayed.append(route))
        page.evaluate("window.publishStatus('98de6215', 209785); window.art('98de6215'); window.track('Fire')")
        page.wait_for_function("document.querySelector('.np-cover').naturalWidth === 0")
        page.wait_for_selector(progress, state="attached")
        held_cover = page.locator("canvas[data-lyrion-cover-overlay=hold]")
        assert held_cover.count() == 1, "same-album cover must remain visible during load"
        assert held_cover.evaluate("node => getComputedStyle(node).opacity") == "1"
        assert held_cover.evaluate("node => node.getAnimations().length") == 0
        assert delayed, "incoming artwork must still be waiting for its response"
        page.unroute("**/music/98de6215/**")
        for route in delayed:
            route.fulfill(content_type="image/png", body=png)
        page.wait_for_selector("[data-lyrion-cover-overlay=hold],[data-lyrion-cover-wait]", state="detached")
        assert page.locator(".np-cover").evaluate("node => node.complete && node.naturalWidth > 0")
    elif delivery == "same album, slow background load":
        delayed = []
        page.route("**/music/511fa6bf/**", lambda route: delayed.append(route))
        page.evaluate("""() => {
            window.publishStatus('98de6215', 209785); window.art('98de6215'); window.track('Fire');
            document.querySelector('.np-bgnd-cover').style.backgroundImage = 'url(/music/511fa6bf/cover_1024x1024_f)';
        }""")
        page.wait_for_selector(progress, state="attached")
        page.wait_for_function("document.querySelector('.np-cover').naturalWidth > 0")
        backdrop = page.locator(".np-bgnd-cover")
        assert "00be435b" in backdrop.evaluate("node => getComputedStyle(node).backgroundImage")
        assert backdrop.evaluate("node => getComputedStyle(node).opacity === '1' && !node.getAnimations().length")
        assert not page.evaluate("window.__lyrionCoverTransition.ready")
        assert delayed, "incoming backdrop must still be waiting for its response"
        page.unroute("**/music/511fa6bf/**")
        for route in delayed:
            route.fulfill(content_type="image/png", body=png)
        page.wait_for_function("window.__lyrionCoverTransition.ready")
        assert "511fa6bf" in backdrop.evaluate("node => getComputedStyle(node).backgroundImage")
    elif delivery == "same album, metadata first":
        page.evaluate("window.publishStatus('98de6215', 209785); window.track('Fire')")
        page.wait_for_selector(progress, state="attached")
        page.evaluate("window.art('98de6215')")
    elif delivery == "same album, rapid skip":
        page.evaluate("window.publishStatus('98de6215', 209785); window.art('98de6215'); window.track('Fire')")
        page.wait_for_selector(progress, state="attached")
        page.evaluate("window.publishStatus('33dd9bcc', 209785); window.art('33dd9bcc'); window.track('Working Class Hero')")
    elif delivery == "same album, background during decode":
        page.evaluate("""() => {
            const decode = HTMLImageElement.prototype.decode;
            HTMLImageElement.prototype.decode = function() {
                if (!this.classList.contains('np-cover')) return decode.call(this);
                return new Promise(resolve => { window.finishDecode = resolve; });
            };
            window.restoreDecode = () => { HTMLImageElement.prototype.decode = decode; };
            window.publishStatus('98de6215', 209785); window.art('98de6215'); window.track('Fire');
        }""")
        page.wait_for_function("typeof window.finishDecode === 'function'", timeout=4000)
        page.evaluate("""() => {
            window.restoreDecode();
            window.finishDecode();
            document.querySelector('.np-bgnd-cover').style.backgroundImage = 'url(/music/511fa6bf/cover_1024x1024_f)';
        }""")
    elif delivery == "unchanged URL, new album":
        page.evaluate("window.publishStatus('00be435b', 876); window.track('Another track')")
        page.wait_for_selector(progress, state="attached")
    elif delivery == "new album, artwork first":
        page.evaluate("window.publishStatus('98de6215', 876); window.art('98de6215')")
        page.wait_for_selector("[data-lyrion-cover-overlay]", state="attached")
        page.evaluate("window.track('Another track')")
    elif delivery == "new album, unmatched status":
        page.evaluate("window.art('98de6215')")
        page.wait_for_selector("[data-lyrion-cover-overlay]", state="attached")
        page.evaluate("window.publishStatus('98de6215', 876); window.track('Another track')")
    else:
        page.evaluate("window.publishStatus('98de6215', 876); window.track('Another track')")
        page.wait_for_selector(progress, state="attached")
        page.evaluate("window.art('98de6215')")
        page.wait_for_selector("[data-lyrion-cover-overlay]", state="attached")
    expect_artwork = delivery.startswith("new album")
    if not expect_artwork:
        page.wait_for_function("window.__lyrionCoverTransition.ready", timeout=4000)
        page.wait_for_selector(progress, state="attached", timeout=4000)
        assert page.locator(progress).count() == 1, (delivery, "progress fade must not be interrupted")
        assert page.locator("[data-lyrion-visual-overlay=progress]").evaluate(
            "node => getComputedStyle(node).transitionDuration"
        ) == "1.5s"
    page.wait_for_function(f"!document.querySelector('{MARKERS}')")
    assert page.evaluate("window.artworkTouched") == dict(cover=expect_artwork, background=expect_artwork), delivery
    if delivery == "same album, rapid skip":
        assert page.locator("#np-track-info .np-title").text_content() == "Working Class Hero"
    page.evaluate("window.__lyrionCoverTransition.stop()")
    assert page.evaluate("window.listenerCount()") == 0, delivery
    page.close()
    print(delivery, "OK")


with sync_playwright() as playwright:
    browser = playwright.chromium.launch(args=["--no-sandbox"])
    for delivery in ("same album, late subscription", "new album, startup status for another cover",
                     "same album, slow cover load", "same album, slow background load",
                     "same album, artwork first", "same album, metadata first", "same album, rapid skip",
                     "same album, background during decode",
                     "unchanged URL, new album", "new album, artwork first", "new album, metadata first",
                     "new album, unmatched status"):
        check_artwork_identity(browser, delivery)
    for mode in MODES:
        page = browser.new_page()
        page.route("**/*", lambda route: route.fulfill(status=200, content_type="text/html", body=html))
        page.goto("http://test.local/?css=msk--np-only&js=msk--np-only")
        script = SCRIPT.replace("/*__TRACK_TEXT_MODE__*/'crossfade'", "'" + mode + "'")
        script = script.replace("/*__TRANSITION_DURATION__*/1500", "500")
        page.add_script_tag(content=script)
        page.wait_for_function("window.__lyrionCoverTransition && window.__lyrionCoverTransition.ready")
        page.evaluate("document.querySelector('.np-title').textContent='A much longer title which wraps over multiple lines to move other labels'")
        page.wait_for_timeout(80)
        state = rows(page)
        assert page.evaluate("window.__lyrionCoverTransition.status") == "active", mode
        assert state[0]["fade"] == mode, (mode, state)
        assert state[1]["fade"] is None and state[2]["fade"] is None, (mode, state)
        if mode == "sync":
            assert state[1]["effect"] is None and state[2]["effect"] is None, (mode, state)
            assert state[1]["transform"] == "none", (mode, state)
        else:
            assert state[1]["effect"] and state[2]["effect"], (mode, state)
            assert state[1]["transform"] != "none", (mode, state)
        assert page.evaluate("!document.querySelector('[data-lyrion-cover-overlay],[data-lyrion-cover-wait]')"), mode
        # Check rendered opacity, not merely the presence of animation markers.
        # The frozen clone previously had inline opacity !important, which
        # overrode both transitions and keyframes while markers still passed.
        old = page.locator('[data-lyrion-visual-overlay=text] .np-title')
        assert old.evaluate("e => e.style.getPropertyPriority('opacity')") == "", mode
        if mode not in ("sync", "wipe"):
            first = float(old.evaluate("e => getComputedStyle(e).opacity"))
            page.wait_for_timeout(120)
            second = float(old.evaluate("e => getComputedStyle(e).opacity"))
            assert second < first - 0.02, (mode, first, second)
        # Interrupt an active movement with a second track and album update.
        page.evaluate("""() => {
            let p=document.querySelector('#np-track-info').children;
            p[0].textContent='Second title';p[2].textContent='Another album';
        }""")
        page.wait_for_timeout(80)
        state = rows(page)
        assert state[0]["fade"] == mode and state[2]["fade"] == mode, (mode, state)
        assert state[1]["fade"] is None, (mode, state)
        page.wait_for_timeout(800)
        assert page.locator(MARKERS).count() == 0, mode
        assert page.evaluate("window.__lyrionCoverTransition.status") == "active", mode
        assert rows(page)[0]["text"] == "Second title", mode
        page.close()
        print(mode, "OK")
    browser.close()
