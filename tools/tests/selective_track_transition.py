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


def check_same_album_new_artwork(browser, links):
    png = base64.b64decode(re.search(r'data:image/png;base64,([^"]+)', html)[1])
    page = browser.new_page()
    page.route("**/*.png", lambda route: route.fulfill(content_type="image/png", body=png))
    page.route("**/?css=*", lambda route: route.fulfill(content_type="text/html", body=html))
    page.goto("http://test.local/?css=msk--np-only&js=msk--np-only")
    page.evaluate("""links => {
        const info=document.querySelector('#np-track-info');
        const page=document.getElementById('np-page');
        if (links) info.children[2].innerHTML='<obj class="link-item">Old album</obj>';
        else page.__vue__={$el:page,$options:{name:'lms-now-playing'},playerStatus:{current:{}}};
        window.albumTrack=(albumId, title, art) => {
            info.children[0].textContent=title;
            if (links) info.children[2].firstChild.setAttribute('onclick', `showAlbum(event, ${albumId},22,'album','now-playing','artist')`);
            else page.__vue__.playerStatus.current.album_id=albumId;
            if (!art) return;
            const old=document.querySelector('.np-cover'), next=old.cloneNode(false);
            next.src='/cover-'+art+'.png'; old.replaceWith(next);
            document.querySelector('.np-bgnd-cover').style.backgroundImage='url(/background-'+art+'.png)';
        };
        window.albumTrack(101,'Old track');
        document.querySelector('.np-bgnd-cover').style.backgroundImage='url(/background-old.png)';
        window.artworkTouched=false;
        const artwork='[data-lyrion-cover-wait],[data-lyrion-cover-overlay],'
            +'[data-lyrion-bg-hold],[data-lyrion-visual-overlay=background],'
            +'.np-cover[data-lyrion-effect],.np-bgnd-cover[data-lyrion-effect]';
        new MutationObserver(records=>{
            if(document.querySelector(artwork)||records.some(record=>
                [...record.addedNodes].some(node=>node.nodeType===1&&node.matches(artwork))))
                window.artworkTouched=true;
        }).observe(document.getElementById('app'),{subtree:true,attributes:true,childList:true});
    }""", links)
    script = SCRIPT.replace("/*__BACKGROUND_MODE__*/'sync'", "'crossfade'")
    page.add_script_tag(content=script.replace("/*__TRACK_TEXT_MODE__*/'crossfade'", "'sequential'"))
    page.wait_for_function("window.__lyrionCoverTransition.ready")
    page.evaluate("window.albumTrack(101,'Next track','next')")
    page.wait_for_function("!!document.querySelector('#np-track-info .np-title[data-lyrion-text-fade]')")
    assert not page.evaluate("window.artworkTouched"), (links, "same album must leave both artworks native")
    assert page.locator("#pos-slider").get_attribute("data-lyrion-text-fade") == "crossfade"
    assert page.locator("[data-lyrion-visual-overlay=progress]").evaluate(
        "node => getComputedStyle(node).transitionDuration"
    ) == "1.5s"
    page.wait_for_function(f"!document.querySelector('{MARKERS}')")
    assert not page.evaluate("window.artworkTouched"), "same album must never start an artwork effect"
    page.evaluate("window.albumTrack(202,'Different album track')")
    page.wait_for_function("!!document.querySelector('#np-track-info .np-title[data-lyrion-text-fade]')")
    page.evaluate("window.albumTrack(202,'Different album track','different')")
    page.wait_for_function("""document.querySelector('[data-lyrion-cover-overlay]') &&
        document.querySelector('[data-lyrion-visual-overlay=background]')""")
    page.wait_for_function(f"!document.querySelector('{MARKERS}')")
    page.close()
    print(f"same-album artwork identity OK (album links: {links})")


with sync_playwright() as playwright:
    browser = playwright.chromium.launch(args=["--no-sandbox"])
    check_same_album_new_artwork(browser, links=True)
    check_same_album_new_artwork(browser, links=False)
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
