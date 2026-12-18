#!/usr/bin/env python3
"""Browser geometry regressions against pinned Material Skin releases.

Uses upstream CSS, Vue/Vuetify, progress component, template fragments and
checkLandscape method. Only the server-provided player state and unrelated
controls are stubbed; the production Java-generated options script is applied
without duplicating its CSS. This is a component test, not a live LMS test.
"""
import argparse
import functools
import itertools
import json
import re
import subprocess
import tempfile
import threading
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
VIEWPORTS = [
    (895, 518), (1392, 928), (1920, 1080), (3840, 2160),
    (2560, 1080), (1024, 768), (1000, 1000), (768, 1024),
    (1080, 1920), (640, 480),
]
OPTIONS = list(itertools.product((True, False), (False, True), (False, True)))
SHORT = ["A song", "An artist", "An album"]
LONG = [
    "The Long and Winding Road (Alternate Studio Version)",
    "Carlos Santana & Mahavishnu John McLaughlin",
    "Love Devotion Surrender – Expanded Anniversary Edition",
]
FIXTURE_HTML = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="/font/font.css">
<link rel="stylesheet" href="/lib/vuetify.min.css">
<link rel="stylesheet" href="/css/themes/dark.css">
<link rel="stylesheet" href="/css/colors/blue.css">
<link rel="stylesheet" href="/css/style.css">
<link rel="stylesheet" href="/css/desktop.css">
<link rel="stylesheet" href="/css/covers/round.css">
<link rel="stylesheet" href="/css/variant/standard.css">
<link rel="stylesheet" href="/css/other/np-only.css">
</head><body class="IS_NOT_ANDROID"><div id="app"></div>
<script src="/lib/vue.min.js"></script>
<script src="/lib/vuetify.min.js"></script>
<script src="/js/progressbar.js"></script>
</body></html>"""


def fragment(source, marker):
    matches = [line for line in source.splitlines() if marker in line]
    if len(matches) != 1:
        raise AssertionError(f"Expected exactly one upstream template line: {marker}")
    return matches[0].strip()


def build_template(source):
    def cover(kind):
        opening = fragment(source, f'v-if="!info.show" class="{kind}"')
        start = source.index(opening) + len(opening)
        image = source[start:].strip().splitlines()[0]
        if '<img ' not in image or 'class="np-cover"' not in image:
            raise AssertionError(f"Upstream {kind} cover contract changed")
        return opening + image + "</div>"

    def info(kind):
        match = re.search(
            rf'(<div class="np-{kind}-track-info[^"]*"[^>]*>[\s\S]+?</div>\s*</div>)',
            source,
        )
        if not match or 'id="np-track-info"' not in match.group(1):
            raise AssertionError(f"Upstream {kind} info contract changed")
        return match.group(1)

    def controls(kind):
        opening = fragment(source, f'class="{kind}"')
        start = source.index(opening)
        rest = source[start:]
        # Keep the actual time/metadata/placeholder/spacer template. The
        # transport-button contents are irrelevant: np-only hides them.
        end = re.search(r'<v-flex xs12>\s*<v-layout text-xs-center class="np-playback">', rest)
        if not end:
            raise AssertionError(f"Upstream {kind} playback contract changed")
        return (rest[:end.start()]
                + '<v-flex xs12><v-layout text-xs-center class="np-playback">'
                + '</v-layout></v-flex></v-layout>')

    details = fragment(source, 'class="np-details-landscape"')
    return (
        '<div id="app"><v-app dark class="lms-app np-full">'
        '<div id="main-toolbar" class="lms-toolbar"><div class="v-toolbar__content">'
        '<div class="layout"><div class="v-toolbar__title">Test player</div></div></div></div>'
        '<div id="np-page" class="np-page"><div>'
        '<div v-if="landscape">' + cover("np-image-landscape") + details
        + info("landscape") + '<div v-if="wide>1">' + controls("np-controls-wide")
        + '</div></div></div><div v-else>' + cover("np-image") + info("portrait")
        + '</div>' + controls("np-controls")
        + '</div></div></v-app></div>'
    )


MOUNT = r"""({template, method, ratio, revision}) => {
    window.LMS_MATERIAL_REVISION = revision;
    window.queryParams = {npRatio: ratio};
    window.bus = {$emit() {}};
    Vue.config.productionTip = false;
    Vue.config.devtools = false;
    Vue.use(Vuetify);
    Vue.directive('touch', {});
    Vue.filter('displayTime', t => Math.floor(t/60)+':'+String(t%60).padStart(2,'0'));
    Vue.filter('trackCount', (i, n, sep) => n>1 ? (sep||'')+(i+1)+' / '+n : '');
    const noop = () => {};
    const methods = Object.assign(new Function('return ({'+method+'})')(), {
        showMenu:noop, clickImage:noop, touchStart:noop, touchEnd:noop, touchMoving:noop,
        showTranscode:noop, sliderChanged:noop, showTimeTooltip:noop,
        hideTimeTooltip:noop, moveTimeTooltip:noop, touchSliderStart:noop,
        touchSliderEnd:noop, moveTimeTooltipTouch:noop, toggleTime:noop, setRating:noop
    });
    const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="600" height="600">'
        + '<rect width="600" height="600" fill="#435b78"/><circle cx="300" cy="300" r="220" fill="#d0b775"/>'
        + '<circle cx="300" cy="300" r="65" fill="#435b78"/></svg>';
    window.layoutVm = new Vue({
        el:'#app', template, methods,
        beforeCreate() {this.$store = {state:{desktopLayout:true}};},
        created() {this.checkLandscape();},
        data() {return {
            landscape:false, wide:0, navPad:0, windowWidth:0,
            info:{show:false}, showOverlay:false, transCvr:false, showRatings:false,
            coverUrl:'data:image/svg+xml;charset=utf-8,'+encodeURIComponent(svg),
            title:'A song', artistAndComposerLine:'An artist', albumLine:'An album',
            playerStatus:{current:{title:'A song', time:222, duration:252, pospc:80},
                playlist:{current:0,count:8}},
            techInfo:true, technicalInfo:'FLAC 44.1 kHz / 16 bit',
            SEPARATOR:' · ', progressBuffer:90, showTotal:true
        };}
    });
    return Vue.nextTick();
}"""


APPLY = r"""async ({script, tech, texts, queueCount, hasTime, revision, toolbar}) => {
    const vm = window.layoutVm;
    vm.techInfo = tech;
    vm.title = texts[0];
    vm.playerStatus.current.title = texts[0];
    vm.artistAndComposerLine = texts[1];
    vm.albumLine = texts[2];
    vm.playerStatus.playlist.count = queueCount;
    vm.playerStatus.current.time = hasTime ? 222 : undefined;
    if (revision === null) delete window.LMS_MATERIAL_REVISION;
    else window.LMS_MATERIAL_REVISION = revision;
    await Vue.nextTick();
    // Seed native per-origin settings so the real script does not reload this
    // isolated component. Reload behavior has separate Java regression tests.
    const values = {colorUsage:'0',techInfo:String(tech),nowPlayingClock:'false',
        nowPlayingTrackNum:'false',nowPlayingBackdrop:'true',nowPlayingContext:'true'};
    Object.keys(values).forEach(k => localStorage.setItem('lms-material::'+k, values[k]));
    const result = eval(script);
    if (result !== 'ready') throw new Error('Production script returned '+result);
    await document.fonts.ready;
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
}"""


MEASURE = r"""() => {
    const el = s => document.querySelector(s);
    const rect = e => {
        if (!e) return null;
        const r = e.getBoundingClientRect();
        return {x:r.x,y:r.y,w:r.width,h:r.height,right:r.right,bottom:r.bottom};
    };
    const visible = e => {
        const r = rect(e);
        return !!r && r.w > .5 && r.h > .5 && getComputedStyle(e).visibility !== 'hidden';
    };
    const tech = el('.np-tech');
    let queue = false;
    if (tech) for (const n of tech.childNodes) {
        if (n.nodeType === Node.TEXT_NODE && n.textContent.trim()) {
            const range = document.createRange();
            range.selectNode(n);
            const r = range.getBoundingClientRect();
            queue = queue || (r.width > .5 && r.height > .5 && visible(tech));
        }
    }
    const info = el('#np-track-info');
    const container = el('.np-image-landscape,.np-image');
    const controls = el('.np-controls,.np-controls-wide');
    return {
        layout:container.className, cover:rect(el('.np-cover')), container:rect(container),
        info:rect(info), controls:rect(controls), tech:visible(tech && tech.querySelector('obj')),
        queue, progress:visible(el('#pos-slider')), elapsed:visible(el('.np-pos')),
        duration:visible(el('.np-duration')),
        scrollY:Math.max(0,info.scrollHeight-info.clientHeight),
        scrollX:Math.max(0,info.scrollWidth-info.clientWidth),
        toolbar:parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--main-toolbar-height')),
        reserve:getComputedStyle(el('#np-page')).getPropertyValue('--lyrion-controls-reserve').trim()
    };
}"""


class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *_):
        pass


def production_scripts(directory):
    java = ROOT / "app/src/main/java/com/chrober/lmsmaterial/nowplaying/NowPlayingDisplayOptions.java"
    harness = ROOT / "tools/tests/PrintNowPlayingOptions.java"
    subprocess.run(["javac", "-d", str(directory), str(java),
                    str(java.with_name("DisplayFonts.java")), str(harness)], check=True)
    return {
        flags: subprocess.check_output(
            ["java", "-cp", str(directory),
             "com.chrober.lmsmaterial.nowplaying.PrintNowPlayingOptions",
             *[str(v).lower() for v in flags]], text=True)
        for flags in itertools.product((False, True), repeat=4)
    }


def font_scripts(directory):
    fonts = ROOT / "app/src/main/assets/fonts"
    return {
        family.name: subprocess.check_output(
            ["java", "-cp", str(directory),
             "com.chrober.lmsmaterial.nowplaying.PrintNowPlayingOptions",
             "true", "true", "true", "false", family.name], text=True)
        for family in sorted(fonts.iterdir()) if family.is_dir()
    }


FONT_MEASURE = r"""async (key) => {
    const info = document.querySelector('#np-track-info');
    const parts = [...info.querySelectorAll('p')];
    const metrics = el => {
        const c = getComputedStyle(el);
        return {family:c.fontFamily, size:c.fontSize, weight:c.fontWeight,
            lineHeight:c.lineHeight, letterSpacing:c.letterSpacing};
    };
    const faces = key ? await document.fonts.load('400 24px LyrionDisplay-'+key) : [];
    return {parts:parts.map(metrics), tech:metrics(document.querySelector('.np-tech')),
        time:metrics(document.querySelector('.np-pos')), loaded:faces.length>0&&faces.every(f=>f.status==='loaded'),
        layout:document.querySelector('.np-cover').getBoundingClientRect().toJSON()};
}"""


def check_fonts(page, font_scripts_by_key, scripts, output, revision, size):
    flags = (True, True, True, False)
    payload = dict(script=scripts[flags], tech=True, texts=LONG, queueCount=8,
                   hasTime=True, revision=revision, toolbar=False)
    page.evaluate(APPLY, payload)
    baseline = page.evaluate(FONT_MEASURE, None)
    for key, script in font_scripts_by_key.items():
        page.evaluate(APPLY, dict(payload, script=script))
        current = page.evaluate(FONT_MEASURE, key)
        assert current["loaded"], f"{key}: packaged font did not load"
        assert len(current["parts"]) >= 3, "missing native track information"
        for a, b in zip(current["parts"], baseline["parts"]):
            assert f"LyrionDisplay-{key}" in a["family"], f"{key}: track font not applied"
            assert {k:v for k,v in a.items() if k != "family"} == {
                k:v for k,v in b.items() if k != "family"}, f"{key}: native text metrics changed"
        for element in ("tech", "time", "layout"):
            assert current[element] == baseline[element], f"{key}: unrelated {element} changed"
        page.screenshot(path=str(output / f"font-{size[0]}x{size[1]}-{key}.png"))
    page.evaluate(APPLY, payload)
    assert page.evaluate(FONT_MEASURE, None) == baseline, "default font did not restore native typography"


def close(a, b, tol=1.1):
    return abs(a - b) <= tol


def check(metrics, baseline, flags, size, texts, queue_count=8, has_time=True):
    progress, tech, queue, toolbar = flags
    m = metrics
    c, info, controls = m["cover"], m["info"], m["controls"]
    w, h = size
    assert m["progress"] == (progress and has_time), "progress visibility"
    assert m["elapsed"] == (progress and has_time), "elapsed visibility"
    assert m["duration"] == (progress and has_time), "duration visibility"
    assert m["tech"] == tech, "technical metadata visibility"
    assert m["queue"] == (queue and queue_count > 1), "playlist position visibility"
    assert close(m["toolbar"], 48 if toolbar else 0), "toolbar reservation"
    assert close(c["w"], c["h"]), "cover is not square"
    assert c["w"] > 0 and info["w"] > 0 and info["h"] > 0, "missing or empty layout"
    if progress:
        assert not m["reserve"], "visible progress must keep native sizing"
        return
    assert m["reserve"] == ("40px" if tech or queue else "0px")
    assert c["x"] >= -1 and c["right"] <= w + 1 and c["bottom"] <= h + 1
    assert c["y"] >= m["toolbar"] - 1, "cover overlaps toolbar"
    assert info["x"] >= -1 and info["right"] <= w + 1 and info["bottom"] <= h + 1
    assert info["y"] >= m["toolbar"] - 1, "text overlaps toolbar"
    if "landscape" in m["layout"]:
        assert c["right"] <= info["x"] + 1, "cover overlaps track text"
    else:
        assert c["bottom"] <= info["y"] + 1, "portrait cover overlaps track text"
    if tech or queue:
        assert controls["h"] <= 41, "empty progress wrapper still reserves height"
        assert info["bottom"] <= controls["y"] + 1, "metadata overlaps track text"
        if "wide" not in m["layout"]:
            assert c["bottom"] <= controls["y"] + 1, "metadata overlaps cover"
    else:
        assert controls["h"] == 0 and controls["w"] == 0, "empty controls still visible"
    assert m["scrollX"] <= 1, "horizontal text clipping"
    if baseline:
        assert c["w"] >= baseline["cover"]["w"] - 1.1, "cover became smaller"
        if m["layout"] != "np-image-landscape":
            for element in ("cover", "container", "info"):
                for dimension in ("x", "y", "w", "h"):
                    assert close(m[element][dimension], baseline[element][dimension]), (
                        f"native wide/portrait {element} {dimension} changed")
        if baseline["scrollY"] <= 1:
            assert m["scrollY"] <= 1, "new vertical text clipping"
    if size in [(895, 518), (1392, 928)] and not (tech or queue or toolbar):
        assert m["layout"] == "np-image-landscape"
        assert close(c["w"], h - 32) and close(c["y"], 16)
        assert close(h - c["bottom"], 16), "accepted layout geometry changed"


def run(args):
    asset_root = args.material / "MaterialSkin/HTML/material/html"
    source = (asset_root / "js/nowplaying-page.js").read_text(encoding="utf-8")
    utils = (asset_root / "js/utils.js").read_text(encoding="utf-8")
    ratio = float(re.search(r"npRatio:\s*([0-9.]+)", utils).group(1))
    start = source.index("        checkLandscape() {")
    end = source.index("        itemClicked(", start)
    method = source[start:end].strip().rstrip(",")
    template = build_template(source)
    args.output.mkdir(parents=True, exist_ok=True)
    handler = functools.partial(QuietHandler, directory=str(asset_root))
    server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    results = []
    failures = []
    try:
        with tempfile.TemporaryDirectory() as classes, sync_playwright() as pw:
            scripts = production_scripts(Path(classes))
            font_options = font_scripts(Path(classes))
            launch = {"headless": True}
            if args.chromium:
                launch["executable_path"] = args.chromium
            browser = pw.chromium.launch(**launch)
            for size in VIEWPORTS:
                width, height = size
                page = browser.new_page(viewport={"width": width, "height": height})
                errors = []
                page.on("pageerror", lambda error: errors.append(str(error)))
                page.route("**/fixture.html", lambda route: route.fulfill(
                    status=200, content_type="text/html; charset=utf-8", body=FIXTURE_HTML))
                def serve_font(route):
                    suffix = route.request.url.split("/material/lyrion-display-fonts/", 1)[1]
                    path = ROOT / "app/src/main/assets/fonts" / suffix
                    if path.is_file() and path.suffix == ".ttf":
                        route.fulfill(path=str(path), content_type="font/ttf")
                    else:
                        route.abort()
                page.route("**/material/lyrion-display-fonts/**", serve_font)
                page.goto(f"http://127.0.0.1:{server.server_port}/fixture.html")
                page.evaluate(MOUNT, {"template": template, "method": method, "ratio": ratio, "revision": args.revision})
                page.locator(".np-cover").wait_for(state="visible")
                for toolbar, text_name in itertools.product((False, True), ("short", "long")):
                    texts = SHORT if text_name == "short" else LONG
                    baselines = {}
                    for progress, tech, queue in OPTIONS:
                        flags = (progress, tech, queue, toolbar)
                        name = f"{width}x{height}-{text_name}-toolbar{int(toolbar)}-p{int(progress)}t{int(tech)}q{int(queue)}"
                        payload = dict(script=scripts[flags], tech=tech, texts=texts, queueCount=8,
                                       hasTime=True, revision=args.revision, toolbar=toolbar)
                        try:
                            page.evaluate(APPLY, payload)
                            m = page.evaluate(MEASURE)
                            if progress:
                                baselines[(tech, queue)] = m
                            check(m, baselines.get((tech, queue)), flags, size, texts)
                            results.append(dict(case=name, **m))
                            if not toolbar and ((progress and tech and queue) or not (progress or tech or queue)):
                                page.screenshot(path=str(args.output / (name + ".png")))
                        except Exception as exc:
                            failures.append({"case": name, "error": str(exc)})
                            results.append({"case": name, "error": str(exc),
                                            "metrics": page.evaluate(MEASURE)})
                            if len(failures) <= 12:
                                page.screenshot(path=str(args.output / (name + "-FAIL.png")))
                    # Native radio/no-time placeholder: progress must stay hidden
                    # without leaving a 31px row behind, even with metadata on.
                    flags = (False, True, True, toolbar)
                    payload = dict(script=scripts[flags], tech=True, texts=texts, queueCount=8,
                                   hasTime=False, revision=args.revision, toolbar=toolbar)
                    name = f"{width}x{height}-{text_name}-toolbar{int(toolbar)}-no-time"
                    try:
                        page.evaluate(APPLY, payload)
                        m = page.evaluate(MEASURE)
                        check(m, None, flags, size, texts, has_time=False)
                        results.append(dict(case=name, **m))
                    except Exception as exc:
                        failures.append({"case": name, "error": str(exc)})
                # The same DOM/CSS must retain its layout regardless of the
                # reported revision, including DEV/GIT or no revision global.
                flags = (False, False, False, False)
                payload = dict(script=scripts[flags], tech=False, texts=SHORT,
                               queueCount=8, hasTime=True, revision=args.revision, toolbar=False)
                page.evaluate(APPLY, payload)
                expected = page.evaluate(MEASURE)
                for revision in ("future", "DEV", None):
                    page.evaluate(APPLY, dict(payload, revision=revision))
                    actual = page.evaluate(MEASURE)
                    if actual != expected:
                        failures.append({"case": f"{width}x{height}-revision-{revision}",
                                         "error": "layout depends on reported revision",
                                         "expected": expected, "actual": actual})
                if size in [(895, 518), (1920, 1080), (768, 1024)]:
                    try:
                        check_fonts(page, font_options, scripts, args.output, args.revision, size)
                    except Exception as exc:
                        failures.append({"case": f"{width}x{height}-fonts", "error": str(exc)})
                if errors:
                    failures.append({"case": f"{width}x{height}-page-errors", "error": errors})
                page.close()
            browser.close()
    finally:
        server.shutdown()
        server.server_close()
        report = {"revision": args.revision, "measurements": results, "failures": failures}
        (args.output / "layout-results.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(f"Material {args.revision}: {len(results)} measured cases, {len(failures)} failures")
    for failure in failures:
        print(failure)
    if failures:
        raise SystemExit(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--material", type=Path, required=True, help="Checkout of the selected Material Skin release")
    parser.add_argument("--revision", choices=("6.5.0", "6.5.1"), default="6.5.0")
    parser.add_argument("--output", type=Path, default=ROOT / "layout-results")
    parser.add_argument("--chromium", help="Optional installed Chromium executable")
    run(parser.parse_args())
