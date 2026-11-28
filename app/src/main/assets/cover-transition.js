/* Experimental, fail-closed Material Skin 6.5.0 /np-only cover transition.
 * No Vue hooks, server preference changes or persistent client preferences.
 * Keep a detached snapshot of the last fully loaded foreground cover and its
 * matching track text/background. On the same Vue DOM update, hold the old
 * visual state until the new cover decodes; fade old text out and live new
 * text in together with both covers. A consistent pre-rasterized background
 * remains visible between transitions. ES5-compatible.
 */
(function () {
    'use strict';
    if (window.__lyrionCoverTransition) return window.__lyrionCoverTransition.status;
    var state = window.__lyrionCoverTransition = {status: 'checking', ready: false, backgroundMode:'native', rasterTransitions:0};
    var observer, retryTimer, loadTimer, fadeTimer, frame, style, waitingImage, listeningImage;
    var app, parent, image, source, previous, overlay, visualOverlay;
    var serial = 0, stopped = false, rasterCache = null, currentBackground = null;
    var WAIT = 'data-lyrion-cover-wait', OVERLAY = 'data-lyrion-cover-overlay';
    var VISUAL_WAIT = 'data-lyrion-visual-wait', VISUAL_OVERLAY = 'data-lyrion-visual-overlay';
    var TEXT_FADE = 'data-lyrion-text-fade', BG_HELD = 'data-lyrion-background-held';
    var duration = 1500, loadLimit = 8000;

    function report(status) {
        state.status = status;
        if (window.console && console.info) console.info('LyrionCoverTransition: ' + status);
    }
    function compatibleVersion() {
        // Exact release allowlist; DEV/GIT builds and future releases are
        // deliberately native-only until their DOM contract is reviewed.
        return typeof LMS_MATERIAL_REVISION !== 'undefined' && LMS_MATERIAL_REVISION === '6.5.0';
    }
    function npOnly() {
        return /(?:^|[?&])css=msk--np-only(?:&|$)/.test(location.search) &&
            /(?:^|[?&])js=msk--np-only(?:&|$)/.test(location.search);
    }
    function cancelPending() {
        ++serial;
        clearTimeout(loadTimer);
        if (listeningImage) listeningImage.removeEventListener('load', onLoad);
        listeningImage = null;
    }
    function removeOverlay() {
        clearTimeout(fadeTimer);
        if (frame !== undefined) cancelAnimationFrame(frame);
        frame = undefined;
        if (waitingImage) waitingImage.removeAttribute(WAIT);
        waitingImage = null;
        if (overlay && overlay.parentNode) overlay.parentNode.removeChild(overlay);
        overlay = null;
        clearVisualOverlay();
    }
    function disable(reason) {
        if (stopped) return;
        stopped = true;
        clearTimeout(retryTimer);
        if (observer) observer.disconnect();
        window.removeEventListener('resize', onResize);
        window.removeEventListener('pagehide', onPageHide);
        cancelPending();
        removeOverlay();
        clearBackground();
        if (style && style.parentNode) style.parentNode.removeChild(style);
        previous = null;
        rasterCache=null;
        state.ready = false;
        report(reason);
    }
    function onPageHide() { disable('page-hidden'); }
    function getImage() {
        if (!compatibleVersion() || !npOnly() || !app || !document.documentElement.contains(app)) return null;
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
        if (!visualParts(img)) return null;
        return img;
    }

    // Only the known 6.5.0 expanded-page contract is supported. No Vue state
    // or native text/URLs are rewritten, and a background-off element remains
    // a valid part of the contract.
    function visualParts(img) {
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
        return {track:track, wrapper:wrapper, bg:nativeBg, bgParent:bgParent,
            controls:controls[0],extra:extra};
    }
    function stripIds(node) {
        node.removeAttribute('id');
        var ids=node.querySelectorAll('[id]');
        for (var i=0;i<ids.length;i++) ids[i].removeAttribute('id');
    }
    function markClone(node,kind) {
        node.removeAttribute(VISUAL_WAIT);
        node.removeAttribute(TEXT_FADE);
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
    // Diagnostic C: use bounded CPU-rasterized, already blurred artwork
    // instead of duplicating Material's GPU-filtered background. No additional
    // server request, no CSS filters on either temporary background layer.
    function absoluteUrl(url) {
        var a=document.createElement('a');a.href=url;return a.href;
    }
    function blurPass(input,output,w,h,r,horizontal) {
        var lines=horizontal?h:w,len=horizontal?w:h;
        for(var y=0;y<lines;y++){
            var sum=[0,0,0,0], windowSize=2*r+1;
            function offset(x){
                x=Math.max(0,Math.min(len-1,x));
                return 4*(horizontal?y*w+x:x*w+y);
            }
            for(var k=-r;k<=r;k++){
                var a=offset(k);
                for(var ch=0;ch<4;ch++)sum[ch]+=input[a+ch];
            }
            for(var x=0;x<len;x++){
                var o=offset(x), first=offset(x-r), last=offset(x+r+1);
                for(var c=0;c<4;c++){
                    output[o+c]=Math.round(sum[c]/windowSize);
                    sum[c]+=input[last+c]-input[first+c];
                }
            }
        }
    }
    function rasterBackground(img,parts) {
        try {
            var b=parts.bg, css=getComputedStyle(b);
            if(!b.classList.contains('np-bgnd-cover') ||
                getComputedStyle(parts.bgParent).display==='none' ||
                !img.complete || !img.naturalWidth || !img.naturalHeight)return null;
            var match=/^url\((?:"([^"]*)"|'([^']*)'|([^)]*))\)$/.exec(css.backgroundImage);
            if(!match || absoluteUrl(match[1]||match[2]||match[3])!==absoluteUrl(img.currentSrc||img.src))return null;
            if(css.backgroundSize!=='cover' || css.backgroundPosition!=='50% 0%')return null;
            var r=b.getBoundingClientRect(), width=r.width||r.right-r.left,height=r.height||r.bottom-r.top;
            if(width<=0||height<=0)return null;
            var filter=css.filter||css.webkitFilter||'none',
                blur=/blur\(([\d.]+)px\)/.exec(filter),
                sat=/saturate\(([\d.]+)\)/.exec(filter);
            if(filter!=='none' && filter.replace(/blur\([\d.]+px\)|saturate\([\d.]+\)/g,'').trim())return null;
            var shadow=/rgba?\([^)]*\)/.exec(css.boxShadow), tint=shadow?shadow[0]:null;
            var key=[img.src,width,height,r.left,r.top,filter,css.boxShadow,css.backgroundColor].join('|');
            if(rasterCache&&rasterCache.key===key)return rasterCache;
            var scale=Math.min(1,192/Math.max(width,height)),w=Math.max(1,Math.round(width*scale)),
                h=Math.max(1,Math.round(height*scale)),c=document.createElement('canvas');
            c.width=w;c.height=h;
            var ctx=c.getContext('2d',{willReadFrequently:true});
            if(!ctx)return null;
            ctx.fillStyle=css.backgroundColor;ctx.fillRect(0,0,w,h);
            var fit=Math.max(w/img.naturalWidth,h/img.naturalHeight),iw=img.naturalWidth*fit,ih=img.naturalHeight*fit;
            ctx.drawImage(img,(w-iw)/2,0,iw,ih);
            // Material applies the inset shadow before its saturation/blur.
            if(tint){ctx.fillStyle=tint;ctx.fillRect(0,0,w,h);}
            var pixels=ctx.getImageData(0,0,w,h), d=pixels.data, saturation=sat?Number(sat[1]):1;
            if(saturation!==1)for(var i=0;i<d.length;i+=4){
                var lum=.213*d[i]+.715*d[i+1]+.072*d[i+2];
                for(var ch=0;ch<3;ch++)d[i+ch]=lum+(d[i+ch]-lum)*saturation;
            }
            var radius=blur?Math.max(1,Math.min(16,Math.round(Number(blur[1])*scale*width/b.offsetWidth))):0;
            if(radius){
                var temp=new Uint8ClampedArray(d.length);
                for(var pass=0;pass<3;pass++){blurPass(d,temp,w,h,radius,true);blurPass(temp,d,w,h,radius,false);}
            }
            ctx.putImageData(pixels,0,0);
            var data=c.toDataURL('image/png');c.width=0;c.height=0;
            rasterCache={key:key,data:data,left:r.left,top:r.top,width:width,height:height};
            return rasterCache;
        }catch(e){return null;} // CORS, old WebView or unexpected CSS: native background.
    }
    function rasterLayer(raster,kind) {
        if(!raster)return null;
        var layer=markClone(document.createElement('div'),kind);
        layer.style.cssText='position:fixed;pointer-events:none;opacity:1;transition:none;'+
            'margin:0;padding:0;border:0;filter:none;-webkit-filter:none;'+
            'backdrop-filter:none;-webkit-backdrop-filter:none;box-shadow:none;'+
            'background-size:100% 100%;background-repeat:no-repeat;';
        layer.style.left=raster.left+'px';layer.style.top=raster.top+'px';
        layer.style.width=raster.width+'px';layer.style.height=raster.height+'px';
        layer.style.backgroundImage='url("'+raster.data+'")';
        return layer;
    }
    // Keep exactly the same raster visible before, during and after a fade.
    // Do not switch back to Material's differently filtered image at cleanup.
    function clearBackground() {
        if(currentBackground){
            var old=currentBackground;
            old.parts.bg.removeAttribute(BG_HELD);
            if(old.layer.parentNode)old.layer.parentNode.removeChild(old.layer);
            currentBackground=null;
        }
        state.backgroundMode='native';
    }
    function setBackground(parts,raster,layer) {
        if(!raster){clearBackground();return;}
        if(!layer && currentBackground && currentBackground.parts.bg===parts.bg &&
            currentBackground.raster.key===raster.key)return;
        if(!layer)layer=rasterLayer(raster,'background-current');
        var old=currentBackground;
        if(!layer.parentNode)parts.bgParent.appendChild(layer);
        layer.setAttribute(VISUAL_OVERLAY,'background-current');
        layer.style.transition='none';
        layer.style.opacity='1';
        parts.bg.setAttribute(BG_HELD,'');
        currentBackground={parts:parts,raster:raster,layer:layer};
        if(old && old.layer!==layer){
            if(old.parts.bg!==parts.bg)old.parts.bg.removeAttribute(BG_HELD);
            if(old.layer.parentNode)old.layer.parentNode.removeChild(old.layer);
        }
        state.backgroundMode='raster';
    }
    function captureVisual(img) {
        var parts=visualParts(img);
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
        var raster=rasterBackground(img,parts);
        var bg=null;
        var extras=[];
        for(var i=0;i<parts.extra.length;i++){
            var extra=captureExtra(parts.extra[i]);
            if(extra)extras.push(extra);
        }
        return {parts:parts,text:text,bg:bg,raster:raster,incomingBg:null,extras:extras,masked:[],fading:[],
            scrollTop:t.scrollTop,scrollLeft:t.scrollLeft};
    }
    function maskText(v,parts) {
        var nodes=[parts.track].concat(parts.extra);
        for(var i=0;i<nodes.length;i++){
            var node=nodes[i];
            if(v.masked.indexOf(node)<0)v.masked.push(node);
            node.setAttribute(VISUAL_WAIT,'');
        }
    }
    function startTextFade(v,parts) {
        // Fade the live native incoming text rather than a second frozen
        // clone: elapsed/remaining time must continue updating during fade.
        // Opacity alone does not affect Material's flex layout.
        var nodes=[parts.track].concat(parts.extra);
        for(var i=0;i<nodes.length;i++){
            var node=nodes[i];
            v.fading.push(node);
            node.setAttribute(TEXT_FADE,'');
        }
        for(var j=0;j<v.masked.length;j++)v.masked[j].removeAttribute(VISUAL_WAIT);
        v.masked=[];
        v.text.style.opacity='0';
        for(var k=0;k<v.extras.length;k++)v.extras[k].clone.style.opacity='0';
    }
    function clearVisualOverlay() {
        if (!visualOverlay) return;
        var v=visualOverlay;
        for(var i=0;i<v.masked.length;i++)v.masked[i].removeAttribute(VISUAL_WAIT);
        for(var j=0;j<v.fading.length;j++)v.fading[j].removeAttribute(TEXT_FADE);
        // Promote the exact incoming layer, without replacing its image.
        if(v.incomingBg && v.incomingRaster)
            setBackground(v.parts,v.incomingRaster,v.incomingBg);
        else if(v.bg && currentBackground && v.bg===currentBackground.layer) {
            v.bg.style.transition='none';
            v.bg.style.opacity='1';
            v.bg.setAttribute(VISUAL_OVERLAY,'background-current');
        }
        if(v.text.parentNode)v.text.parentNode.removeChild(v.text);
        for(var k=0;k<v.extras.length;k++){
            var clone=v.extras[k].clone;
            if(clone.parentNode)clone.parentNode.removeChild(clone);
        }
        if(v.bg && v.bg.parentNode && (!currentBackground||v.bg!==currentBackground.layer))
            v.bg.parentNode.removeChild(v.bg);
        if(v.incomingBg && v.incomingBg.parentNode && (!currentBackground||v.incomingBg!==currentBackground.layer))
            v.incomingBg.parentNode.removeChild(v.incomingBg);
        visualOverlay=null;
    }
    function holdVisual(img) {
        var v=previous.visual, parts=visualParts(img);
        if (!v || !parts || v.parts.track!==parts.track || v.parts.wrapper!==parts.wrapper ||
            v.parts.bg!==parts.bg || v.parts.bgParent!==parts.bgParent ||
            v.parts.controls!==parts.controls) return false;
        visualOverlay=v;
        parts.wrapper.appendChild(v.text);
        v.text.scrollTop=v.scrollTop;
        v.text.scrollLeft=v.scrollLeft;
        for(var i=0;i<v.extras.length;i++){
            var extra=v.extras[i];
            if(!parts.controls.contains(extra.parent))return false;
            extra.parent.appendChild(extra.clone);
        }
        maskText(v,parts);
        if(currentBackground && currentBackground.parts.bg===parts.bg &&
            parts.bg.classList.contains('np-bgnd-cover')){
            v.bg=currentBackground.layer;
            v.bg.setAttribute(VISUAL_OVERLAY,'background');
            v.bg.style.transition='none';
            v.bg.style.opacity='1';
        }else clearBackground();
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
            !img.classList.contains('np-cover-dim') && getComputedStyle(img).opacity === '1' &&
            !img.parentNode.querySelector('.np-emblem, .np-skip');
    }
    function snapshot(img, url) {
        var g = geometry(img), css = getComputedStyle(img), c = document.createElement('canvas');
        if (!img.complete || !img.naturalWidth || !img.naturalHeight || !g.width || !g.height) return null;
        // Bound memory to two ~4 MiB RGBA surfaces even on a 4K display.
        var scale = Math.min(window.devicePixelRatio || 1, 1024/Math.max(g.width,g.height));
        c.width = Math.max(1, Math.round(g.width*scale));
        c.height = Math.max(1, Math.round(g.height*scale));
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
        var visual=captureVisual(img);
        if (!visual) return null;
        return {canvas:c,url:url,geometry:g,parent:img.parentNode,visual:visual};
    }
    function showPrevious(img) {
        if (!previous || previous.parent !== img.parentNode ||
            !sameGeometry(previous.geometry,geometry(img))) return;
        if (!holdVisual(img)) { disable('changed-layout'); return; }
        overlay = previous.canvas;
        overlay.style.transition='none'; overlay.style.opacity='1';
        // Attach before masking the native replacement. MutationObserver runs
        // after Vue's DOM patch and before the browser's next normal paint.
        parent.appendChild(overlay);
        waitingImage=img;
        img.setAttribute(WAIT,'');
    }
    function finish(img,url,token) {
        if (stopped || token!==serial) return;
        try {
            if (getImage()!==img || img.getAttribute('src')!==url) { sync(); return; }
            if (!normal(img)) { sync(); return; }
            var next = snapshot(img,url);
            if (!next) { disable('snapshot-unavailable'); return; }
            cancelPending();
            previous=next;
            state.ready=true;
            if (!overlay) {
                setBackground(next.visual.parts,next.visual.raster);
                return;
            }
            var old=overlay, bg=visualOverlay && visualOverlay.bg;
            // Both background layers are unfiltered raster images. If the
            // incoming raster is not supported, immediately restore native
            // background (variant B) without affecting the other fades.
            var v=visualOverlay, transition='opacity '+duration+'ms ease-in-out';
            if(bg && next.visual.raster){
                v.incomingRaster=next.visual.raster;
                v.incomingBg=rasterLayer(v.incomingRaster,'background-incoming');
                v.parts.bgParent.insertBefore(v.incomingBg,bg);
                state.backgroundMode='raster';
                state.rasterTransitions++;

            }else{
                // Unsupported/missing background: do not leave an old raster
                // visible. If only the outgoing raster was missing, install
                // the new one directly (there is no compatible pair to fade).
                setBackground(next.visual.parts,next.visual.raster);
                v.bg=null;bg=null;
            }
            old.style.transition=transition;
            if(bg)bg.style.transition=transition;
            v.text.style.transition=transition;
            for(var i=0;i<v.extras.length;i++)v.extras[i].clone.style.transition=transition;
            frame=requestAnimationFrame(function(){
                frame=undefined;
                if (overlay!==old || stopped) return;
                if(waitingImage)waitingImage.removeAttribute(WAIT);
                waitingImage=null;
                var parts=visualParts(img);
                if(!parts){disable('unsupported-dom');return;}
                startTextFade(v,parts);
                old.style.opacity='0';
                if(bg)bg.style.opacity='0';
                clearTimeout(fadeTimer);
                fadeTimer=setTimeout(function(){if(overlay===old)removeOverlay();},duration+100);
            });
            // Safety bound for a hidden/stalled document whose frame never runs.
            fadeTimer=setTimeout(function(){if(overlay===old)removeOverlay();},duration+2000);
        } catch(e) { disable('render-fallback'); }
    }
    function onLoad() {
        var img=listeningImage, url=source, token=serial;
        if (!img || !img.complete || !img.naturalWidth) return;
        img.removeEventListener('load',onLoad);
        // decode() is optional on older Fire OS WebViews. Their load event
        // and natural dimensions are the compatibility fallback.
        if (typeof img.decode==='function') {
            try {
                img.decode().then(function(){finish(img,url,token);},function(){
                    if (token===serial && !stopped) disable('decode-fallback');
                });
            } catch(e) { disable('decode-fallback'); }
        } else finish(img,url,token);
    }
    function sync(force) {
        if (stopped) return;
        try {
            var next=getImage();
            if (!next) { disable('unsupported-dom'); return; }
            var url=next.getAttribute('src'), p=next.parentNode;
            if (parent && p!==parent && !force) { disable('changed-layout'); return; }
            if (!normal(next)) {
                cancelPending(); removeOverlay(); clearBackground(); previous=null;
                image=null; parent=p; source=null; state.ready=false;
                return;
            }
            if(visualOverlay) {
                var parts=visualParts(next), held=visualOverlay.parts;
                if(!parts || parts.track!==held.track || parts.wrapper!==held.wrapper ||
                    parts.bg!==held.bg || parts.bgParent!==held.bgParent ||
                    parts.controls!==held.controls) {
                    disable('changed-layout');return;
                }
                if(waitingImage)maskText(visualOverlay,parts);
                else if(visualOverlay.fading.length) {
                    // Unexpected replacement of a live incoming element
                    // during the fade: clean up rather than leave stale text.
                    var current=[parts.track].concat(parts.extra);
                    if(current.length!==visualOverlay.fading.length ||
                        current.some(function(n){return visualOverlay.fading.indexOf(n)<0;})) {
                        removeOverlay();
                    }
                }
            }
            if (!force && next===image && url===source) {
                // Same-album metadata is immediately native. Refresh the
                // detached snapshot so the next different cover holds the
                // most recent displayed text, not the first track of an album.
                if (previous && previous.url===url && !waitingImage) {
                    var visual=captureVisual(next);
                    if(!visual){disable('unsupported-dom');return;}
                    previous.visual=visual;
                    if(!visualOverlay)setBackground(visual.parts,visual.raster);
                }
                return;
            }
            cancelPending(); removeOverlay();
            if (force || (previous && !sameGeometry(previous.geometry,geometry(next)))) previous=null;
            image=next; parent=p; source=url;
            if (previous && previous.url!==url) showPrevious(next);
            if(stopped)return;
            listeningImage=next;
            next.addEventListener('load',onLoad);
            loadTimer=setTimeout(function(){ disable('load-timeout'); },loadLimit);
            onLoad();
        } catch(e) { disable('render-fallback'); }
    }
    function onResize() { rasterCache=null; removeOverlay(); clearBackground(); sync(true); }
    function relevant(records) {
        var parts=previous && previous.visual ? previous.visual.parts : (image && visualParts(image));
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
                     e.classList.contains('np-duration')||e===parts.controls))return true;
            } else {
                if (parent && (e===parent || parent.contains(e) || e.contains(parent))) return true;
                if(parts && (parts.wrapper.contains(e)||parts.bgParent.contains(e)||
                    e.contains(parts.wrapper)||e.contains(parts.bgParent)))return true;
                if(parts && (e.contains(parts.controls)||parts.controls.contains(e))) {
                    // Ignore progress bar mutations; refresh snapshots only
                    // for displayed text or structural controls changes.
                    if(!e.closest || !e.closest('#pos-slider'))return true;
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
            style.textContent='img['+WAIT+'],['+VISUAL_WAIT+'],['+BG_HELD+']{visibility:hidden!important;}'+
                '@keyframes lyrionIncomingText{from{opacity:0;}to{opacity:1;}}'+
                '['+TEXT_FADE+']{animation:lyrionIncomingText '+duration+'ms ease-in-out both!important;}';
            document.head.appendChild(style);
            observer=new MutationObserver(function(records){if(relevant(records))sync(false);});
            observer.observe(app,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['src','class','id','srcset','style']});
            window.addEventListener('resize',onResize);
            window.addEventListener('pagehide',onPageHide);
            report('active');
            sync(false);
        } catch(e) { disable('unsupported-dom'); }
    }
    if (!npOnly()) { report('unsupported-mode'); return state.status; }
    if (!compatibleVersion()) { report('unsupported-version'); return state.status; }
    if (!window.MutationObserver || !window.requestAnimationFrame || !window.cancelAnimationFrame) {
        report('unsupported-webview'); return state.status;
    }
    start(20);
    return state.status;
})()
