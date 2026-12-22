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


with sync_playwright() as playwright:
    browser = playwright.chromium.launch(args=["--no-sandbox"])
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
