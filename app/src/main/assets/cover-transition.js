/* Optional, fail-closed Material Skin /np-only cover transition.
 * No Vue hooks, server preference changes or persistent client preferences.
 * Keep a detached snapshot of the last fully loaded foreground cover and its
 * matching track text/background. On the same Vue DOM update, hold the old
 * visual state until both required artwork resources are ready; synchronize the independently
 * chosen artwork and Track Text effects with the progress crossfade.
 * Native rendering is unchanged between transitions. ES5-compatible.
 */
(function () {
    'use strict';
    var animate=/*__ANIMATE_TRACK_CHANGES__*/true;
    var mode=/*__BACKGROUND_MODE__*/'sync';
    var textMode=/*__TRACK_TEXT_MODE__*/'crossfade';
    var coverMode=/*__COVER_MODE__*/'crossfade';
    var duration=/*__TRANSITION_DURATION__*/1500;
    // Chromium 39 has no inset() clip-path. Keep the requested preference
    // but fall back to a safe opacity-only effect on unsupported engines.
    function supportedEffect(effect) {
        if(effect==='wipe' && !(window.CSS && CSS.supports &&
            (CSS.supports('clip-path','inset(0 0 0 0)') ||
             CSS.supports('-webkit-clip-path','inset(0 0 0 0)'))))return 'sequential';
        return effect;
    }
    var backgroundEffect=supportedEffect(mode), textEffect=supportedEffect(textMode),
        coverEffect=supportedEffect(coverMode);
    function pairedBackground() {
        return animate && (backgroundEffect==='crossfade'||backgroundEffect==='soft'||
            backgroundEffect==='blur-crossfade'||backgroundEffect==='wipe');
    }
    var existing=window.__lyrionCoverTransition;
    if(existing) {
        if(existing.backgroundMode===mode && existing.trackTextMode===textMode &&
            existing.coverMode===coverMode && existing.duration===duration && existing.animate===animate)return existing.status;
        // A reused document receives new preferences atomically. Remove all
        // old timers, masks and styles before installing the new timeline.
        if(typeof existing.stop!=='function')return existing.status;
        existing.stop();
    }
    var state = window.__lyrionCoverTransition = {status:'checking',ready:false,
        backgroundMode:mode,trackTextMode:textMode,coverMode:coverMode,duration:duration,animate:animate,
        effectiveBackgroundMode:backgroundEffect,effectiveTrackTextMode:textEffect,effectiveCoverMode:coverEffect};
    // Explicit teardown restores native rendering, including a reused
    // document. Changed settings create a fresh validated adapter.
    state.stop=function(){
        disable('disabled');
        if(window.__lyrionCoverTransition===state)delete window.__lyrionCoverTransition;
    };
    var observer, retryTimer, loadTimer, fadeTimer, frame, style, waitingImage;
    var pending=null, readinessCleanups=[], backgroundProbe=null;
    var app, parent, image, source, sourceBackground, previous, overlay, visualOverlay, stillCover;
    var statusBus, reportedArtwork, sourceAlbum;
    var serial = 0, stopped = false;
    var WAIT = 'data-lyrion-cover-wait', OVERLAY = 'data-lyrion-cover-overlay';
    var VISUAL_WAIT = 'data-lyrion-visual-wait', VISUAL_OVERLAY = 'data-lyrion-visual-overlay';
    var TEXT_FADE = 'data-lyrion-text-fade', EFFECT='data-lyrion-effect';
    var loadLimit = 8000;
    var BG_HOLD='data-lyrion-bg-hold', bgRule, bgTimer, bgHold=null;
    var BG_STILL='data-lyrion-bg-still', stillBgRule, stillBackground;

    function report(status) {
        state.status = status;
        if (window.console && console.info) console.info('LyrionCoverTransition: ' + status);
    }
    function npOnly() {
        return /(?:^|[?&])css=msk--np-only(?:&|$)/.test(location.search) &&
            /(?:^|[?&])js=msk--np-only(?:&|$)/.test(location.search);
    }
    function cancelPending() {
        ++serial;
        clearTimeout(loadTimer);
        pending=null;
        for(var i=0;i<readinessCleanups.length;i++)readinessCleanups[i]();
        readinessCleanups=[];
    }
    function removeOverlay() {
        // Keep the decoded probe alive only through the held/transition
        // phase, including Standard's midpoint CSS URL release.
        backgroundProbe=null;
        clearTimeout(fadeTimer);
        if (frame !== undefined) cancelAnimationFrame(frame);
        frame = undefined;
        if (waitingImage) waitingImage.removeAttribute(WAIT);
        waitingImage = null;
        if (overlay && overlay.parentNode) overlay.parentNode.removeChild(overlay);
        overlay = null;
        clearBackgroundHold();
        clearVisualOverlay();
    }
    function releaseStillArtwork() {
        if(stillCover){
            stillCover.image.removeAttribute(WAIT);
            if(stillCover.canvas.parentNode)stillCover.canvas.parentNode.removeChild(stillCover.canvas);
            stillCover=null;
        }
        if(stillBackground){
            stillBackground.removeAttribute(BG_STILL);
            stillBgRule.removeProperty('background-image');
            stillBackground=null;
        }
    }
    function disable(reason) {
        if (stopped) return;
        stopped = true;
        clearTimeout(retryTimer);
        if (observer) observer.disconnect();
        if (statusBus) statusBus.$off('playerStatus', onPlayerStatus);
        window.removeEventListener('resize', onResize);
        window.removeEventListener('pagehide', onPageHide);
        cancelPending();
        releaseStillArtwork();
        removeOverlay();
        if (style && style.parentNode) style.parentNode.removeChild(style);
        previous = null;
        state.ready = false;
        report(reason);
    }
    function onPageHide() { disable('page-hidden'); }
    function getImage() {
        if (!npOnly() || !app || !document.documentElement.contains(app)) return null;
        var pages = app.querySelectorAll('#np-page');
        if (pages.length !== 1) return null;
        var covers = pages[0].querySelectorAll('.np-cover');
        if (covers.length !== 1) return null;
        var img = covers[0], p = img.parentNode;
        if (img.tagName !== 'IMG' || !p || img.hasAttribute('srcset') || !img.getAttribute('src')) return null;
        if (!(p.classList.contains('np-image') || p.classList.contains('np-image-landscape'))) return null;
        if (p.querySelectorAll('img.np-cover').length !== 1 ||
            getComputedStyle(p).position !== 'relative' ||
            getComputedStyle(img).objectFit !== 'contain') return null;
        if (!visualParts()) return null;
        return img;
    }

    // Validate the expanded-page DOM contract, not the release number. No Vue state
    // or native text/URLs are rewritten, and a background-off element remains
    // a valid part of the contract.
    function visualParts() {
        var page=app.querySelector('#np-page');
        if (!page) return null;
        var tracks=page.querySelectorAll('#np-track-info');
        var backgrounds=app.querySelectorAll('.np-bgnd');
        if (tracks.length!==1 || backgrounds.length!==1) return null;
        var track=tracks[0], wrapper=track.parentNode, bgParent=backgrounds[0];
        if (!wrapper || !(wrapper.classList.contains('np-landscape-track-info') ||
            wrapper.classList.contains('np-portrait-track-info'))) return null;
        if (track.tagName!=='DIV' || track.querySelector('img,video,canvas,iframe,object')) return null;
        var nativeBg=bgParent.firstElementChild;
        if (!nativeBg || nativeBg.tagName!=='DIV' ||
            !(nativeBg.classList.contains('np-bgnd-cover') ||
              nativeBg.classList.contains('np-bgnd-cover-none'))) return null;
        // The real background is the first child; our temporary layer is
        // explicitly marked and never considered part of the native contract.
        for (var n=nativeBg.nextElementSibling;n;n=n.nextElementSibling)
            if (!n.hasAttribute(VISUAL_OVERLAY)) return null;
        var controls=page.querySelectorAll('.np-controls,.np-controls-wide');
        if(controls.length!==1)return null;
        var extra=[];
        var selectors=['.np-tech','.np-pos','.np-duration'];
        for(var i=0;i<selectors.length;i++){
            var nodes=controls[0].querySelectorAll(selectors[i]), nativeNodes=[];
            for(var j=0;j<nodes.length;j++)
                if(!nodes[j].hasAttribute(VISUAL_OVERLAY))nativeNodes.push(nodes[j]);
            if(nativeNodes.length>1)return null;
            if(nativeNodes.length) {
                var node=nativeNodes[0];
                if(node.tagName!==(i===0?'DIV':'P') ||
                    node.querySelector('img,video,canvas,iframe,button,input'))return null;
                extra.push(node);
            }
        }
        // Optional Material 6.5.0 progress component: a native DIV with
        // exactly two native fill elements (value and buffer).
        var bars=controls[0].querySelectorAll('#pos-slider');
        if(bars.length>1)return null;
        var progress=bars.length?bars[0]:null;
        if(progress && (progress.tagName!=='DIV' ||
            !progress.classList.contains('pbar') || !progress.classList.contains('np-slider') ||
            progress.children.length!==2 ||
            progress.children[0].tagName!=='DIV' || !progress.children[0].classList.contains('value') ||
            progress.children[1].tagName!=='DIV' || !progress.children[1].classList.contains('buffer') ||
            progress.children[0].children.length || progress.children[1].children.length))return null;
        return {track:track, wrapper:wrapper, bg:nativeBg, bgParent:bgParent,
            controls:controls[0],extra:extra,progress:progress};
    }
    function stripIds(node) {
        node.removeAttribute('id');
        var ids=node.querySelectorAll('[id]');
        for (var i=0;i<ids.length;i++) ids[i].removeAttribute('id');
    }
    function markClone(node,kind) {
        node.removeAttribute(VISUAL_WAIT);
        node.removeAttribute(TEXT_FADE);
        node.removeAttribute(EFFECT);
        node.setAttribute(VISUAL_OVERLAY,kind);
        node.setAttribute('aria-hidden','true');
        node.style.pointerEvents='none';
        node.style.transition='none';
        node.style.opacity='1';
        return node;
    }
    function copyComputed(node,css,properties) {
        for(var i=0;i<properties.length;i++){
            var k=properties[i], v=css.getPropertyValue(k);
            if(v)node.style.setProperty(k,v,'important');
        }
    }
    // Computed line-height is an absolute length in Chromium even if the
    // original inherited value was a unitless multiplier. Freezing only the
    // paragraph would change inheritance for nested, differently sized text
    // (Material's <obj class="ext-details"> and <obj class="link-item">).
    // Freeze the complete inline typography before moving the clone.
    var textMetrics=['font-family','font-size','font-weight','font-style',
        'font-stretch','font-variant','font-kerning','font-feature-settings',
        'font-variant-ligatures','font-variant-numeric','line-height',
        'letter-spacing','word-spacing','text-align','text-indent',
        'text-transform','white-space','overflow-wrap','word-wrap','word-break',
        'direction','unicode-bidi','vertical-align','tab-size',
        '-webkit-text-size-adjust','text-size-adjust'];
    function freezeInlineTypography(original,clone) {
        var originals=original.querySelectorAll('*'), copies=clone.querySelectorAll('*');
        for(var i=0;i<originals.length;i++){
            var css=getComputedStyle(originals[i]);
            copyComputed(copies[i],css,textMetrics);
            copyComputed(copies[i],css,['display','color','opacity',
                'text-decoration-line','text-decoration-style','text-decoration-color']);
        }
    }
    function freezeTextLayout(original, clone, bounds) {
        // A fixed-position clone is no longer the native flex item. Its
        // paragraph margins can collapse/reflow differently. Capture the
        // actual rendered boxes, including gaps and wrapping widths, instead
        // of attempting to recreate Material's responsive spacing rules.
        freezeInlineTypography(original,clone);
        for (var i=0;i<original.children.length;i++) {
            var child=original.children[i], copy=clone.children[i];
            var r=child.getBoundingClientRect(), css=getComputedStyle(child);
            if(css.display==='none') {
                copy.style.setProperty('display','none','important');
                continue;
            }
            copyComputed(copy,css,['display','font-family','font-size','font-weight',
                'font-style','line-height','letter-spacing','word-spacing','text-align',
                'white-space','word-wrap','word-break','color','padding-top','padding-right',
                'padding-bottom','padding-left']);
            copy.style.setProperty('position','absolute','important');
            copy.style.setProperty('box-sizing','border-box','important');
            copy.style.setProperty('left',(r.left-bounds.left-original.clientLeft+original.scrollLeft)+'px','important');
            copy.style.setProperty('top',(r.top-bounds.top-original.clientTop+original.scrollTop)+'px','important');
            copy.style.setProperty('right','auto','important');
            copy.style.setProperty('bottom','auto','important');
            copy.style.setProperty('width',(r.width||r.right-r.left)+'px','important');
            copy.style.setProperty('height',(r.height||r.bottom-r.top)+'px','important');
            copy.style.setProperty('min-width','0','important');
            copy.style.setProperty('min-height','0','important');
            copy.style.setProperty('max-width','none','important');
            copy.style.setProperty('max-height','none','important');
            copy.style.setProperty('margin','0','important');
        }
    }
    function captureExtra(node) {
        var css=getComputedStyle(node), r=node.getBoundingClientRect();
        if(css.display==='none'||css.visibility==='collapse'||
            (css.visibility==='hidden'&&!node.hasAttribute(VISUAL_WAIT))||
            r.width<=0||r.height<=0)return null;
        // A hidden ancestor (e.g. Show playback progress off) produces
        // a zero rectangle. Never resurrect disabled display options.
        var clone=markClone(node.cloneNode(true),'extra-text');
        stripIds(clone);
        freezeInlineTypography(node,clone);
        copyComputed(clone,css,textMetrics);
        copyComputed(clone,css,['display','font-family','font-size','font-weight','font-style',
            'line-height','letter-spacing','word-spacing','text-align','white-space','word-wrap',
            'word-break','color','padding-top','padding-right','padding-bottom','padding-left',
            'overflow-x','overflow-y','text-overflow','direction']);
        clone.style.setProperty('position','fixed','important');
        clone.style.setProperty('box-sizing','border-box','important');
        clone.style.setProperty('left',r.left+'px','important');
        clone.style.setProperty('top',r.top+'px','important');
        clone.style.setProperty('width',r.width+'px','important');
        clone.style.setProperty('height',r.height+'px','important');
        clone.style.setProperty('right','auto','important');
        clone.style.setProperty('bottom','auto','important');
        clone.style.setProperty('margin','0','important');
        clone.style.setProperty('min-width','0','important');
        clone.style.setProperty('min-height','0','important');
        clone.style.setProperty('max-width','none','important');
        clone.style.setProperty('max-height','none','important');
        return {node:node,clone:clone,parent:node.parentNode};
    }
    function captureProgress(node) {
        if(!node)return null;
        var snapshot=captureExtra(node);
        if(!snapshot)return null;
        var clone=snapshot.clone, r=node.getBoundingClientRect();
        clone.setAttribute(VISUAL_OVERLAY,'progress');
        // Keep the actual resolved colors, not the changing CSS variables.
        // Freeze both fill rectangles, including the translucent buffer.
        var paint=['background-color','border-radius','box-shadow','overflow'];
        copyComputed(clone,getComputedStyle(node),paint);
        clone.style.setProperty('padding','0','important');
        clone.style.setProperty('flex','none','important');
        for(var i=0;i<node.children.length;i++){
            var native=node.children[i], copy=clone.children[i];
            var cr=native.getBoundingClientRect();
            copyComputed(copy,getComputedStyle(native),paint.concat(['opacity','display']));
            copy.style.setProperty('position','absolute','important');
            copy.style.setProperty('box-sizing','border-box','important');
            copy.style.setProperty('left',(cr.left-r.left)+'px','important');
            copy.style.setProperty('top',(cr.top-r.top)+'px','important');
            copy.style.setProperty('width',cr.width+'px','important');
            copy.style.setProperty('height',cr.height+'px','important');
            copy.style.setProperty('margin','0','important');
            copy.style.setProperty('transition','none','important');
        }
        return snapshot;
    }
    // Track Text: title (including track number), artist, album, technical
    // information, playlist position, elapsed and total/remaining time.
    // Excludes progress bar/fill/buffer, both artworks, clock and player name.
    // The verified native track-info container may include its inline rating.
    function getTrackTextNodes(parts) {
        return [parts.track].concat(parts.extra);
    }
    function visualNodes(parts) {
        var nodes=getTrackTextNodes(parts);
        if(parts.progress)nodes.push(parts.progress);
        return nodes;
    }
    function trackIdentity(parts) {
        // Only stable track metadata participates in the identity. Neither
        // elapsed time, buffer/fill widths, rating nor technical-format
        // updates should restart the animation.
        var metadata=[];
        for(var i=0;i<parts.track.children.length;i++){
            var child=parts.track.children[i];
            if(child.tagName==='P' && (child.classList.contains('np-title') ||
                child.classList.contains('np-text') || child.classList.contains('np-text-landscape')))
                metadata.push(child.textContent.replace(/\s+/g,' ').trim());
        }
        var position=null;
        for(var j=0;j<parts.extra.length;j++){
            var node=parts.extra[j];
            if(!node.classList.contains('np-tech'))continue;
            // Material renders the queue counter after the technical <obj>.
            // Ignore the queue length; adding tracks must not start a fade.
            var direct='';
            for(var k=0;k<node.childNodes.length;k++)
                if(node.childNodes[k].nodeType===3)direct+=node.childNodes[k].nodeValue;
            var match=/(\d+)\s*\/\s*\d+\s*$/.exec(direct);
            if(match)position=match[1];
        }
        return {metadata:JSON.stringify(metadata),position:position};
    }
    function changedTrack(a,b) {
        return a.metadata!==b.metadata ||
            (a.position!==null && b.position!==null && a.position!==b.position);
    }
    function coverId(url) {
        var cover=/^\/music\/([\da-f]+)\/cover_\d+x\d+_f$/i.exec(url);
        return cover ? cover[1] : null;
    }
    function coverAlbum(url) {
        return reportedArtwork && coverId(url)===reportedArtwork.cover ? reportedArtwork.album : null;
    }
    function onPlayerStatus(status) {
        var current=status && status.current;
        reportedArtwork=null;
        if(!current)return;
        var cover=String(current.coverid), album=String(current.album_id);
        if(!current.artwork_url && /^[\da-f]+$/i.test(cover) && /^[1-9]\d*$/.test(album))
            reportedArtwork={cover:cover,album:album};
        if(coverId(source)===cover)sourceAlbum=coverAlbum(source);
    }
    function captureBackground(parts) {
        var bg=null, bcss=getComputedStyle(parts.bg);
        if (pairedBackground() && parts.bg.classList.contains('np-bgnd-cover') &&
            bcss.backgroundImage!=='none' && getComputedStyle(parts.bgParent).display!=='none') {
            bg=markClone(parts.bg.cloneNode(false),'background');
            stripIds(bg);
            // Copy the already-used CSS URL and actual computed layout/filter
            // because Material's geometry rules target only its first child.
            // No explicit preload request; browser cache policy still applies.
            copyComputed(bg,bcss,['position','top','left','right','bottom','width','height',
                'box-sizing','margin-top','margin-left','margin-right','margin-bottom',
                'background-image','background-color','background-size','background-repeat',
                'background-position','filter','-webkit-filter','transform','transform-origin',
                'box-shadow','overflow','backdrop-filter','-webkit-backdrop-filter']);
        }
        return bg;
    }
    function captureVisual() {
        var parts=visualParts();
        if (!parts) return null;
        var t=parts.track, r=t.getBoundingClientRect(), css=getComputedStyle(t);
        var text=markClone(t.cloneNode(true),'text');
        stripIds(text);
        // Keep the original text's exact rectangle and styling while Vue
        // freely updates the real element beneath it.
        copyComputed(text,css,textMetrics);
        copyComputed(text,css,['box-sizing','text-align','font-family','font-size',
            'font-weight','line-height','color','overflow-x','overflow-y']);
        text.style.setProperty('position','fixed','important');
        text.style.setProperty('left',r.left+'px','important');
        text.style.setProperty('top',r.top+'px','important');
        text.style.setProperty('width',(r.width||r.right-r.left)+'px','important');
        text.style.setProperty('height',(r.height||r.bottom-r.top)+'px','important');
        text.style.setProperty('max-height','none','important');
        text.style.setProperty('margin','0','important');
        text.style.setProperty('box-sizing','border-box','important');
        freezeTextLayout(t,text,r);
        var rows=[];
        for(var row=0;row<t.children.length;row++){
            var child=t.children[row], rect=child.getBoundingClientRect();
            rows.push({tag:child.tagName,classes:child.className,
                text:child.textContent, left:rect.left,top:rect.top});
        }
        var extras=[];
        for(var i=0;i<parts.extra.length;i++){
            var extra=captureExtra(parts.extra[i]);
            if(extra)extras.push(extra);
        }
        var progress=captureProgress(parts.progress);
        if(progress)extras.push(progress);
        return {parts:parts,text:text,bg:captureBackground(parts),bgImage:parts.bg.style.backgroundImage,bgUrl:requiredBackground(parts),extras:extras,masked:[],fading:[],
            identity:trackIdentity(parts),rows:rows,artworkHeld:false,effects:[],effectCss:'',effectStyle:null,
            scrollTop:t.scrollTop,scrollLeft:t.scrollLeft};
    }
    function absoluteUrl(url) {
        var a=document.createElement('a');a.href=url;return a.href;
    }
    function backgroundUrl(cssImage) {
        if(!cssImage)return null;
        var match=/^url\((?:"([^"]*)"|'([^']*)'|([^)]*))\)$/.exec(cssImage);
        var url=match && (match[1]||match[2]||match[3]);
        return url?absoluteUrl(url):null;
    }
    function requiredBackground(parts) {
        // Material 6.5.0 sets currentBgndUrl in the same currentCover
        // handler as coverUrl. Vue binds it to this native inline style.
        // Never read the computed URL: our temporary hold overrides it.
        if(!parts.bg.classList.contains('np-bgnd-cover') ||
            getComputedStyle(parts.bgParent).display==='none')return null;
        return backgroundUrl(parts.bg.style.backgroundImage);
    }
    function releaseBackgroundUrl() {
        if(bgHold)bgHold.node.removeAttribute(BG_HOLD);
        if(bgRule)bgRule.removeProperty('background-image');
        bgHold=null;
    }
    function clearBackgroundHold() {
        clearTimeout(bgTimer);
        releaseBackgroundUrl();
    }
    function holdBackgroundUrl(v,parts,rule,marker) {
        // Hold the actual previous CSS resource, including a distinct
        // backdrop URL. Never modify Vue's own style or native filters.
        var node=parts.bg, css=getComputedStyle(node);
        if(!rule || !node.classList.contains('np-bgnd-cover') ||
            getComputedStyle(parts.bgParent).display==='none' ||
            css.visibility!=='visible' || css.opacity!=='1' ||
            !v.bgUrl || !requiredBackground(parts) ||
            v.bgUrl===requiredBackground(parts))return;
        rule.setProperty('background-image',v.bgImage,'important');
        if(!rule.getPropertyValue('background-image'))return;
        node.setAttribute(marker,'');
        return node;
    }
    function holdBackground(v,parts) {
        var node=holdBackgroundUrl(v,parts,bgRule,BG_HOLD);
        if(node)bgHold={node:node,target:node.style.backgroundImage};
    }
    function beginBackgroundSwitch(parts) {
        if(!bgHold)return;
        if(bgHold.node!==parts.bg || !parts.bg.classList.contains('np-bgnd-cover') ||
            parts.bg.style.backgroundImage!==bgHold.target){
            clearBackgroundHold();return;
        }
        bgTimer=setTimeout(releaseBackgroundUrl,duration/2);
    }
    function maskText(v,parts) {
        var nodes=visualNodes(parts);
        for(var i=0;i<nodes.length;i++){
            var node=nodes[i];
            if(v.masked.indexOf(node)<0)v.masked.push(node);
            node.setAttribute(VISUAL_WAIT,'');
        }
    }
    // Advanced effects use temporary, scoped CSS keyframes. Native inline
    // styles and Vue state are never modified. Preserve any pre-existing
    // transform/filter when adding movement or blur to a background.
    function effectFrames(effect,role,baseTransform,baseFilter) {
        var incoming=role==='incoming', outgoing=role==='outgoing';
        var normal='opacity:1;', hidden='opacity:0;';
        function transform(value) {
            var t=(baseTransform==='none'?'':baseTransform+' ')+value;
            return '-webkit-transform:'+t+';transform:'+t+';';
        }
        function filter(value) {
            var f=(baseFilter==='none'?'':baseFilter+' ')+value;
            return '-webkit-filter:'+f+';filter:'+f+';';
        }
        function clip(value) {
            return '-webkit-clip-path:inset('+value+');clip-path:inset('+value+');';
        }
        if(effect==='sync')return incoming?
            '0%,49.999%{opacity:0;}50%,100%{opacity:1;}':
            '0%,49.999%{opacity:1;}50%,100%{opacity:0;}';
        if(effect==='soft')return incoming?
            '0%,35%{opacity:0;}100%{opacity:1;}':
            '0%{opacity:1;}65%,100%{opacity:0;}';
        if(effect==='wipe')return incoming?
            '0%{'+clip('0 100% 0 0')+'}100%{'+clip('0 0 0 0')+'}':
            '0%{'+clip('0 0 0 0')+'}100%{'+clip('0 0 0 100%')+'}';
        var base='',out='',next='';
        if(effect==='slide') {
            base=transform('translateY(0px)');
            out=transform('translateY(-12px)');
            next=transform('translateY(12px)');
        } else if(effect==='scale') {
            base=transform('scale(1)');
            // Shrink the old content and grow the new content from the
            // same smaller size; never zoom in from an enlarged image.
            out=next=transform('scale(0.955)');
        } else if(effect==='blur'||effect==='blur-crossfade') {
            base=filter('blur(0px)');
            out=next=filter('blur(5px)');
        }
        // Both filtered layers animate for the entire timeline, unlike
        // sequential Blur & fade. Keep their existing filter chain.
        if(effect==='blur-crossfade')return incoming?
            '0%{'+hidden+next+'}100%{'+normal+base+'}':
            '0%{'+normal+base+'}100%{'+hidden+out+'}';
        if(!incoming&&!outgoing) {
            // Single native background: fade out, switch URL at midpoint,
            // then fade in. No additional filtered background layer.
            return '0%{'+normal+base+'}49.999%{'+hidden+out+'}50%{'+hidden+next+'}100%{'+normal+base+'}';
        }
        return incoming?'0%,50%{'+hidden+next+'}100%{'+normal+base+'}':
            '0%{'+normal+base+'}50%,100%{'+hidden+out+'}';
    }
    function queueEffect(v,node,effect,role) {
        var css=getComputedStyle(node);
        var transform=css.transform, filter=css.filter;
        if(!transform||transform==='none')transform=css.webkitTransform||'none';
        if(!filter||filter==='none')filter=css.webkitFilter||'none';
        // Frozen clones have important transform/filter declarations.
        // Only disposable clones may be edited; leave native styles intact.
        if(node.hasAttribute(VISUAL_OVERLAY)) {
            if(effect==='slide'||effect==='scale'){
                node.style.removeProperty('transform');
                node.style.removeProperty('-webkit-transform');
            }
            if(effect==='blur'||effect==='blur-crossfade'){
                node.style.removeProperty('filter');
                node.style.removeProperty('-webkit-filter');
            }
        }
        var id='lyrionEffect'+serial+'_'+v.effects.length;
        var frames=effectFrames(effect,role,transform,filter);
        var timing=effect==='sync'?'steps(1,end)':'ease-in-out';
        var animation=id+' '+duration+'ms '+timing+' both!important;';
        v.effects.push(node);
        v.effectCss+='@-webkit-keyframes '+id+'{'+frames+'}@keyframes '+id+'{'+frames+'}'+
            '['+EFFECT+'="'+id+'"]{-webkit-animation:'+animation+'animation:'+animation+'}';
        node.setAttribute(EFFECT,id);
    }
    function startEffects(v) {
        if(!v.effectCss)return;
        v.effectStyle=document.createElement('style');
        v.effectStyle.textContent=v.effectCss;
        document.head.appendChild(v.effectStyle);
    }
    function advancedText() { return textEffect!=='crossfade'&&textEffect!=='sequential'; }
    function queueMovement(v,node,dx,dy) {
        if(Math.abs(dx)<0.5 && Math.abs(dy)<0.5)return;
        var css=getComputedStyle(node),base=css.transform;
        if(!base||base==='none')base=css.webkitTransform||'none';
        if(base==='none')base='';
        var id='lyrionMove'+serial+'_'+v.effects.length;
        var from='translate('+dx+'px,'+dy+'px) '+base;
        var to='translate(0px,0px) '+base;
        var frames='from{-webkit-transform:'+from+';transform:'+from+';}'+
            'to{-webkit-transform:'+to+';transform:'+to+';}';
        var animation=id+' '+duration+'ms ease-in-out both!important;';
        v.effectCss+='@-webkit-keyframes '+id+'{'+frames+'}@keyframes '+id+'{'+frames+'}'+
            '['+EFFECT+'="'+id+'"]{-webkit-animation:'+animation+'animation:'+animation+'}';
        v.effects.push(node);node.setAttribute(EFFECT,id);v.moving=true;
    }
    function startTextFade(v,parts) {
        var children=parts.track.children, copies=v.text.children;
        // If Material changes its structure, retain the established safe
        // whole-container transition instead of guessing at row identities.
        var selective=children.length===v.rows.length && copies.length===v.rows.length;
        for(var i=0;selective && i<children.length;i++)
            if(children[i].tagName!==v.rows[i].tag || children[i].className!==v.rows[i].classes)
                selective=false;
        v.liveNodes=visualNodes(parts);
        var transition=advancedText()?'none':textEffect==='sequential'
            ?'opacity '+(duration/2)+'ms ease-in-out':'opacity '+duration+'ms ease-in-out';
        if(!selective) {
            v.fading.push(parts.track);parts.track.setAttribute(TEXT_FADE,textEffect);
            if(advancedText()){
                queueEffect(v,parts.track,textEffect,'incoming');
                queueEffect(v,v.text,textEffect,'outgoing');
            }else v.text.style.opacity='0';
        }else {
            // Marker only: the parent itself must never fade.
            v.fading.push(parts.track);parts.track.setAttribute(TEXT_FADE,'selective');
            for(var j=0;j<children.length;j++){
                var node=children[j],old=copies[j],before=v.rows[j];
                if(node.textContent!==before.text){
                    // Typography snapshots freeze opacity with !important.
                    // An important inline declaration defeats both CSS
                    // transitions and keyframe animation on this clone.
                    // Leave the native element and nested typography intact.
                    old.style.removeProperty('opacity');
                    old.style.transition=transition;
                    if(advancedText()){
                        queueEffect(v,old,textEffect,'outgoing');
                        queueEffect(v,node,textEffect,'incoming');
                    }else old.style.opacity='0';
                    v.fading.push(node);node.setAttribute(TEXT_FADE,textEffect);
                }else {
                    var now=node.getBoundingClientRect();
                    old.style.visibility='hidden';
                    if(textEffect!=='sync')queueMovement(v,node,before.left-now.left,before.top-now.top);
                }
            }
        }
        for(var k=0;k<v.extras.length;k++){
            var extra=v.extras[k],clone=extra.clone;
            var progress=clone.getAttribute(VISUAL_OVERLAY)==='progress';
            var live=progress?parts.progress:null;
            if(!progress)for(var x=0;x<parts.extra.length;x++)
                if(parts.extra[x].className===extra.node.className){live=parts.extra[x];break;}
            if(!live){clone.style.visibility='hidden';continue;}
            var time=live.classList.contains('np-pos')||live.classList.contains('np-duration');
            if(!progress && !time && live.textContent===clone.textContent){
                clone.style.visibility='hidden';continue;
            }
            var effect=progress?'crossfade':textEffect;
            v.fading.push(live);live.setAttribute(TEXT_FADE,effect);
            if(!progress && advancedText()){
                queueEffect(v,live,effect,'incoming');queueEffect(v,clone,effect,'outgoing');
            }else clone.style.opacity='0';
        }
        for(var m=0;m<v.masked.length;m++)v.masked[m].removeAttribute(VISUAL_WAIT);
        v.masked=[];
        if(v.artworkHeld)v.parts.bg.removeAttribute(VISUAL_WAIT);
    }
    function clearVisualOverlay() {
        if (!visualOverlay) return;
        var v=visualOverlay;
        for(var i=0;i<v.masked.length;i++)v.masked[i].removeAttribute(VISUAL_WAIT);
        for(var j=0;j<v.fading.length;j++)v.fading[j].removeAttribute(TEXT_FADE);
        if(v.artworkHeld)v.parts.bg.removeAttribute(VISUAL_WAIT);
        for(var e=0;e<v.effects.length;e++)v.effects[e].removeAttribute(EFFECT);
        if(v.effectStyle&&v.effectStyle.parentNode)v.effectStyle.parentNode.removeChild(v.effectStyle);
        if(v.text.parentNode)v.text.parentNode.removeChild(v.text);
        for(var k=0;k<v.extras.length;k++){
            var clone=v.extras[k].clone;
            if(clone.parentNode)clone.parentNode.removeChild(clone);
        }
        if(v.bg && v.bg.parentNode)v.bg.parentNode.removeChild(v.bg);
        visualOverlay=null;
    }
    function holdVisual(img,includeArtwork) {
        var v=previous.visual, parts=visualParts();
        if (!v || !parts || v.parts.track!==parts.track || v.parts.wrapper!==parts.wrapper ||
            v.parts.bg!==parts.bg || v.parts.bgParent!==parts.bgParent ||
            v.parts.controls!==parts.controls) return false;
        visualOverlay=v;
        parts.wrapper.appendChild(v.text);
        v.text.scrollTop=v.scrollTop;
        v.text.scrollLeft=v.scrollLeft;
        for(var i=0;i<v.extras.length;i++){
            var extra=v.extras[i];
            if(!parts.controls.contains(extra.parent)) {
                if(extra.clone.getAttribute(VISUAL_OVERLAY)!=='progress')return false;
                parts.controls.appendChild(extra.clone);
            } else extra.parent.appendChild(extra.clone);
        }
        maskText(v,parts);
        v.artworkHeld=false;
        if(!includeArtwork || v.bgUrl===requiredBackground(parts) || !requiredBackground(parts))return true;
        v.artworkHeld=true;
        if (v.bg) {
            v.bg.style.transition='none';
            v.bg.style.opacity='1';
            parts.bgParent.appendChild(v.bg);
        }
        if(pairedBackground()){
            if(v.bg)parts.bg.setAttribute(VISUAL_WAIT,'');
        } else holdBackground(v,parts);
        return true;
    }
    function geometry(img) {
        var r = img.getBoundingClientRect(), p = img.parentNode.getBoundingClientRect();
        return {left:r.left-p.left-img.parentNode.clientLeft,
                top:r.top-p.top-img.parentNode.clientTop,
                width:r.width || r.right-r.left, height:r.height || r.bottom-r.top};
    }
    function sameGeometry(a,b) {
        return a && b && Math.abs(a.left-b.left)<1 && Math.abs(a.top-b.top)<1 &&
            Math.abs(a.width-b.width)<1 && Math.abs(a.height-b.height)<1;
    }
    function normal(img) {
        var g = geometry(img);
        // Material's intentionally dimmed placeholders/overlays keep their
        // native behavior; also decline unusual/invisible layouts.
        return g.width>0 && g.height>0 && !img.classList.contains('np-trans') &&
            !img.classList.contains('np-cover-dim') &&
            (getComputedStyle(img).opacity === '1' || (visualOverlay &&
                visualOverlay.effects.indexOf(img)>=0 && img.hasAttribute(EFFECT))) &&
            !img.parentNode.querySelector('.np-emblem, .np-skip');
    }
    function snapshot(img, url, visual) {
        var g = geometry(img), css = getComputedStyle(img), c = document.createElement('canvas');
        if (!img.complete || !img.naturalWidth || !img.naturalHeight || !g.width || !g.height) return null;
        // Bound memory to two ~4 MiB RGBA surfaces even on a 4K display.
        var scale = Math.min(window.devicePixelRatio || 1, 1024/Math.max(g.width,g.height));
        c.width = Math.max(1, Math.round(g.width*scale));
        c.height = Math.max(1, Math.round(g.height*scale));
        state.snapshotWidth=c.width;
        state.snapshotHeight=c.height;
        var ctx = c.getContext('2d');
        if (!ctx) return null;
        var fit = Math.min(c.width/img.naturalWidth,c.height/img.naturalHeight);
        var w = img.naturalWidth*fit,h = img.naturalHeight*fit;
        // No readback (works for cross-origin covers too). No second image request.
        ctx.drawImage(img,(c.width-w)/2,(c.height-h)/2,w,h);
        c.setAttribute(OVERLAY,'');
        c.setAttribute('aria-hidden','true');
        c.style.cssText = 'position:absolute;pointer-events:none;z-index:1;margin:0;padding:0;border:0;opacity:1;';
        c.style.left=g.left+'px'; c.style.top=g.top+'px';
        c.style.width=g.width+'px'; c.style.height=g.height+'px';
        c.style.borderRadius=css.borderRadius; c.style.boxShadow=css.boxShadow;
        c.style.backgroundColor=css.backgroundColor;
        if(visual) {
            visual.bg=captureBackground(visual.parts);
            visual.bgImage=visual.parts.bg.style.backgroundImage;
            visual.bgUrl=requiredBackground(visual.parts);
        }else visual=captureVisual();
        if (!visual) return null;
        return {canvas:c,url:url,geometry:g,parent:img.parentNode,visual:visual,
            bgUrl:visual.bgUrl,bgImage:visual.bgImage};
    }
    function attachPreviousCover(img,kind) {
        var canvas=previous.canvas;
        canvas.setAttribute(OVERLAY,kind);
        canvas.style.transition='none'; canvas.style.opacity='1';
        img.parentNode.appendChild(canvas);
        img.setAttribute(WAIT,'');
        return canvas;
    }
    function showPrevious(img) {
        if (!previous || previous.parent !== img.parentNode ||
            !sameGeometry(previous.geometry,geometry(img))) return;
        if (!holdVisual(img,true)) { disable('changed-layout'); return; }
        overlay=attachPreviousCover(img,'');
        waitingImage=img;
    }
    function finish(img,url,token) {
        if (stopped || token!==serial) return;
        try {
            var bgUrl=requiredBackground(visualParts());
            if (getImage()!==img || img.getAttribute('src')!==url ||
                bgUrl!==sourceBackground) { sync(); return; }
            if (!normal(img)) { sync(); return; }
            sourceBackground=bgUrl;
            releaseStillArtwork();
            var next = snapshot(img,url,!overlay && visualOverlay ? previous.visual : null);
            if (!next) { disable('snapshot-unavailable'); return; }
            cancelPending();
            previous=next;
            state.ready=true;
            if (!overlay) {backgroundProbe=null;return;}
            if(!animate){removeOverlay();return;}
            beginVisualFade(visualOverlay,overlay);
        } catch(e) { disable('render-fallback'); }
    }
    function beginVisualFade(v,old) {
        // Shared timeline for full artwork transitions and metadata-only
        // transitions. Stationary artwork holds are independent of this timeline.
        var bg=v.artworkHeld?v.bg:null;
        var transition='opacity '+duration+'ms ease-in-out';
        if(old)old.style.transition=coverEffect==='crossfade'?transition:'none';
        if(bg && backgroundEffect==='crossfade')bg.style.transition=transition;
        // Sequential Track Text uses the first half for its outgoing fade.
        // Progress always uses the full duration, independent of all effects.
        var textTransition=advancedText()?'none':textEffect==='sequential'?'opacity '+(duration/2)+'ms ease-in-out':transition;
        v.text.style.transition=textTransition;
        for(var i=0;i<v.extras.length;i++){
            var clone=v.extras[i].clone;
            clone.style.transition=clone.getAttribute(VISUAL_OVERLAY)==='progress'?transition:textTransition;
        }
        frame=requestAnimationFrame(function(){
            frame=undefined;
            if(visualOverlay!==v || stopped)return;
            try {
                var incomingCover=waitingImage;
                if(incomingCover)incomingCover.removeAttribute(WAIT);
                waitingImage=null;
                var parts=visualParts();
                if(!parts){disable('unsupported-dom');return;}
                startTextFade(v,parts);
                if(v.artworkHeld){
                    if(bg && backgroundEffect==='crossfade')bg.style.opacity='0';
                    else if(bg){
                        queueEffect(v,bg,backgroundEffect,'outgoing');
                        queueEffect(v,parts.bg,backgroundEffect,'incoming');
                    } else if(bgHold){
                        if(backgroundEffect!=='sync')
                            queueEffect(v,parts.bg,backgroundEffect,'single');
                        beginBackgroundSwitch(parts);
                    }
                }
                if(old && coverEffect!=='crossfade'){
                    if(!incomingCover || incomingCover!==getImage()){
                        disable('changed-layout');return;
                    }
                    // Use the existing bounded outgoing snapshot and live
                    // incoming image. Shared CSS keyframes, no extra canvas.
                    queueEffect(v,old,coverEffect,'outgoing');
                    queueEffect(v,incomingCover,coverEffect,'incoming');
                }
                startEffects(v);
                if(old && coverEffect==='crossfade')old.style.opacity='0';
                clearTimeout(fadeTimer);
                fadeTimer=setTimeout(function(){if(visualOverlay===v)removeOverlay();},duration+100);
            } catch(e) { disable('render-fallback'); }
        });
        // Safety bound for a hidden/stalled document whose frame never runs.
        fadeTimer=setTimeout(function(){if(visualOverlay===v)removeOverlay();},duration+2000);
    }
    function fadeSameArtwork(img,visual) {
        // Capture the incoming state before masking it, and cancel any
        // in-progress transition before installing the previous text.
        removeOverlay();
        if(!holdVisual(img,false)){disable('changed-layout');return;}
        previous.visual=visual;
        beginVisualFade(visualOverlay,null);
    }
    function syncTrackText(img) {
        if(visualOverlay) {
            var parts=visualParts();
            if(!parts){disable('unsupported-dom');return;}
            if(!changedTrack(previous.visual.identity,trackIdentity(parts)))return;
            removeOverlay();
        }
        var visual=captureVisual();
        if(!visual){disable('unsupported-dom');return;}
        if(animate && changedTrack(previous.visual.identity,visual.identity))fadeSameArtwork(img,visual);
        else previous.visual=visual;
    }
    // A single load/decode contract for the live foreground and any
    // CSS background resource. A detached Image has no DOM/GPU layer.
    // Even when the URL equals the cover, explicitly decode the CSS
    // resource; the browser can coalesce/cache identical network requests.
    function awaitImage(img, url, token, ready) {
        var decoding=false, done=false;
        function current(){return !stopped && token===serial && !done;}
        function cleanup(){
            if(done)return;
            done=true;
            img.removeEventListener('load',loaded);
            img.removeEventListener('error',failed);
            img=null;
            ready=null;
        }
        function failed(){
            if(!current())return;
            // Material may replace a failed native cover with DEFAULT_COVER.
            // Let sync observe that replacement before failing closed.
            try{
                if(getImage()!==image || image.getAttribute('src')!==source ||
                    requiredBackground(visualParts())!==sourceBackground){
                    sync();return;
                }
                disable('decode-fallback');
            }catch(e){disable('render-fallback');}
        }
        function complete(){
            if(!current())return;
            var callback=ready;
            cleanup();
            callback();
        }
        function loaded(){
            if(!current() || decoding || !img.complete)return;
            if(!img.naturalWidth || !img.naturalHeight){failed();return;}
            decoding=true;
            img.removeEventListener('load',loaded);
            if(typeof img.decode==='function'){
                try{img.decode().then(complete,failed);}
                catch(e){failed();}
            }else complete();
        }
        readinessCleanups.push(cleanup);
        img.addEventListener('load',loaded);
        img.addEventListener('error',failed);
        if(url)img.src=url;
        loaded();
    }
    function awaitArtwork(img,url,bgUrl,metadataOnly){
        var token=serial;
        var needsBackground=bgUrl && (!previous || previous.bgUrl!==bgUrl);
        var remaining=needsBackground?2:1;
        pending={token:token,metadataOnly:metadataOnly};
        function ready(){
            if(stopped || token!==serial)return;
            if(--remaining===0)finish(img,url,token);
        }
        loadTimer=setTimeout(function(){
            if(token===serial && !stopped)disable('load-timeout');
        },loadLimit);
        awaitImage(img,null,token,ready);
        if(needsBackground && token===serial && !stopped){
            backgroundProbe=new Image();
            awaitImage(backgroundProbe,bgUrl,token,ready);
        }
    }
    function sync(force) {
        if (stopped) return;
        try {
            var next=getImage();
            if (!next) { disable('unsupported-dom'); return; }
            var url=next.getAttribute('src'), p=next.parentNode;
            var parts=visualParts(), bgUrl=requiredBackground(parts);
            if (parent && p!==parent && !force) { disable('changed-layout'); return; }
            if (!normal(next)) {
                cancelPending(); releaseStillArtwork(); removeOverlay(); previous=null;
                image=null; parent=p; source=null; sourceBackground=null; sourceAlbum=null; state.ready=false;
                return;
            }
            if(visualOverlay) {
                var held=visualOverlay.parts;
                if(!parts || parts.track!==held.track || parts.wrapper!==held.wrapper ||
                    parts.bg!==held.bg || parts.bgParent!==held.bgParent ||
                    parts.controls!==held.controls) {
                    disable('changed-layout');return;
                }
                if(bgHold && (bgHold.node!==parts.bg ||
                    parts.bg.style.backgroundImage!==bgHold.target ||
                    !parts.bg.classList.contains('np-bgnd-cover')))
                    clearBackgroundHold();
                if(waitingImage || (frame!==undefined && !visualOverlay.fading.length))maskText(visualOverlay,parts);
                else if(visualOverlay.fading.length) {
                    // Unexpected replacement of a live incoming element
                    // during the fade: clean up rather than leave stale text.
                    var current=visualNodes(parts);
                    if(!visualOverlay.liveNodes || current.length!==visualOverlay.liveNodes.length ||
                        current.some(function(n){return visualOverlay.liveNodes.indexOf(n)<0;})) {
                        removeOverlay();
                    }
                }
            }
            if (!force && next===image && url===source && bgUrl===sourceBackground) {
                if(previous && !waitingImage && (previous.url===url || (pending && pending.metadataOnly)))
                    syncTrackText(next);
                return;
            }
            var incomingAlbum=coverAlbum(url);
            var metadataOnly=!force && !!previous && (previous.url===url ||
                (!!incomingAlbum && incomingAlbum===sourceAlbum));
            cancelPending();
            releaseStillArtwork();
            if(!metadataOnly || overlay)removeOverlay();
            // The live cover may have been scaled/faded by our own effect;
            // validate its native geometry and opacity only after cleanup.
            if(!normal(next)){
                previous=null;image=null;parent=p;source=null;sourceBackground=null;sourceAlbum=null;state.ready=false;
                return;
            }
            if (force || (previous && !sameGeometry(previous.geometry,geometry(next)))) {
                removeOverlay();
                previous=null;
                metadataOnly=false;
            }
            state.ready=false;
            sourceAlbum=incomingAlbum || (url===source ? sourceAlbum : null);
            image=next; parent=p; source=url; sourceBackground=bgUrl;
            if(previous && metadataOnly){
                syncTrackText(next);
                if(!stopped){
                    if(previous.url!==url && previous.parent===p)
                        stillCover={image:next,canvas:attachPreviousCover(next,'hold')};
                    stillBackground=holdBackgroundUrl(previous,parts,stillBgRule,BG_STILL);
                }
            }
            else if(previous && previous.url!==url)showPrevious(next);
            if(stopped)return;
            awaitArtwork(next,url,bgUrl,metadataOnly);
        } catch(e) { disable('render-fallback'); }
    }
    function onResize() { sync(true); }
    function relevant(records) {
        var parts=previous && previous.visual ? previous.visual.parts : (image && visualParts());
        for (var i=0;i<records.length;i++) {
            var r=records[i], t=r.target, e=t.nodeType===1?t:t.parentElement;
            if(!e)continue;
            if(e.closest && e.closest('['+OVERLAY+'],['+VISUAL_OVERLAY+']'))continue;
            if(r.type==='childList') {
                var nodes=Array.prototype.slice.call(r.addedNodes).concat(Array.prototype.slice.call(r.removedNodes));
                if(nodes.length && nodes.every(function(n){return n.nodeType===1 &&
                    (n.hasAttribute(OVERLAY)||n.hasAttribute(VISUAL_OVERLAY));}))continue;
            }
            if (r.type==='attributes') {
                if (t===image || t===parent || (parent && t.parentNode===parent && t.tagName==='IMG') ||
                    (r.attributeName==='id' && parent && t.contains(parent))) return true;
                if(parts && (e===parts.bg || e===parts.bgParent || e===parts.track ||
                    e===parts.wrapper || parts.track.contains(e)))return true;
                if(parts && parts.controls.contains(e) &&
                    (e.classList.contains('np-tech')||e.classList.contains('np-pos')||
                     e.classList.contains('np-duration')||e===parts.controls ||
                     (parts.progress && (e===parts.progress || parts.progress.contains(e)))))return true;
            } else {
                if (parent && (e===parent || parent.contains(e) || e.contains(parent))) return true;
                if(parts && (parts.wrapper.contains(e)||parts.bgParent.contains(e)||
                    e.contains(parts.wrapper)||e.contains(parts.bgParent)))return true;
                if(parts && (e.contains(parts.controls)||parts.controls.contains(e))) {
                    return true;
                }
            }
        }
        return !!parent && !app.contains(parent);
    }
    function start(remaining) {
        if (stopped) return;
        try {
            app=document.getElementById('app');
            if (!app || !app.querySelector('#np-page .np-cover')) {
                if (remaining>0) { retryTimer=setTimeout(function(){start(remaining-1);},250); return; }
                disable('unsupported-dom'); return;
            }
            var first=getImage();
            if (!first) { disable('unsupported-dom'); return; }
            parent=first.parentNode;
            style=document.createElement('style');
            style.textContent='.np-bgnd .np-bgnd-cover['+BG_HOLD+']{}'+
                '.np-bgnd .np-bgnd-cover['+BG_STILL+']{}'+
                'img['+WAIT+'],['+VISUAL_WAIT+']{visibility:hidden!important;}'+
                // Chromium 39 (Android 5.1 WebView) requires prefixed keyframes
                // and animation; keep the standard form for newer engines.
                '@-webkit-keyframes lyrionIncomingText{from{opacity:0;}to{opacity:1;}}'+
                '@keyframes lyrionIncomingText{from{opacity:0;}to{opacity:1;}}'+
                '@-webkit-keyframes lyrionIncomingSequentialText{0%,50%{opacity:0;}100%{opacity:1;}}'+
                '@keyframes lyrionIncomingSequentialText{0%,50%{opacity:0;}100%{opacity:1;}}'+
                '['+TEXT_FADE+'="crossfade"]{-webkit-animation:lyrionIncomingText '+duration+'ms ease-in-out both!important;'+
                'animation:lyrionIncomingText '+duration+'ms ease-in-out both!important;}'+
                '['+TEXT_FADE+'="sequential"]{-webkit-animation:lyrionIncomingSequentialText '+duration+'ms ease-in-out both!important;'+
                'animation:lyrionIncomingSequentialText '+duration+'ms ease-in-out both!important;}';
            document.head.appendChild(style);
            try{bgRule=style.sheet.cssRules[0].style;stillBgRule=style.sheet.cssRules[1].style;}catch(e){bgRule=null;stillBgRule=null;}
            observer=new MutationObserver(function(records){if(relevant(records))sync(false);});
            observer.observe(app,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['src','class','id','srcset','style']});
            if(typeof bus==='object' && bus && typeof bus.$on==='function' && typeof bus.$off==='function') {
                statusBus=bus;
                statusBus.$on('playerStatus',onPlayerStatus);
            }
            window.addEventListener('resize',onResize);
            window.addEventListener('pagehide',onPageHide);
            report('active');
            sync(false);
            if(!stopped && animate && !sourceAlbum && coverId(source) &&
                statusBus && typeof statusBus.$emit==='function') {
                try { statusBus.$emit('refreshStatus'); } catch(e) {}
            }
        } catch(e) { disable('unsupported-dom'); }
    }
    if (!npOnly()) { report('unsupported-mode'); return state.status; }
    if (!window.MutationObserver || !window.requestAnimationFrame || !window.cancelAnimationFrame) {
        report('unsupported-webview'); return state.status;
    }
    start(20);
    return state.status;
})()
