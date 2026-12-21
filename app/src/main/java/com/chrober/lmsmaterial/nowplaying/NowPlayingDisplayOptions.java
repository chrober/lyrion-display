package com.chrober.lmsmaterial.nowplaying;

/**
 * Per-display customization of Material Skin's existing Now Playing UI.
 *
 * Material Skin's /np-only endpoint redirects to the ordinary application and
 * injects np-only.css. Technical info, track number, background image and
 * artist context use Material's origin-local preferences. Progress, queue
 * position, the optional clock and player name use scoped overrides of
 * the original Material Skin components.
 *
 * No changes are made to the Lyrion server or any other Material Skin client.
 */
final class NowPlayingDisplayOptions {
    private NowPlayingDisplayOptions() { }

    static String script(int colorUsage, boolean showProgress,
            boolean showTechnicalInfo, boolean showPlaylistPosition, boolean showClock,
            boolean showPlayerName, boolean showTrackNumber, boolean showBackgroundImage,
            boolean showArtistContext) {
        return script(colorUsage, showProgress, showTechnicalInfo, showPlaylistPosition,
                showClock, showPlayerName, showTrackNumber, showBackgroundImage,
                showArtistContext, DisplayFonts.DEFAULT);
    }

    static String script(int colorUsage, boolean showProgress,
            boolean showTechnicalInfo, boolean showPlaylistPosition, boolean showClock,
            boolean showPlayerName, boolean showTrackNumber, boolean showBackgroundImage,
            boolean showArtistContext, String displayFont) {
        return scriptWithFontCss(colorUsage, showProgress, showTechnicalInfo, showPlaylistPosition,
                showClock, showPlayerName, showTrackNumber, showBackgroundImage, showArtistContext,
                displayFont, "");
    }

    // Only the app's validated local font store generates onlineFontCss.
    static String scriptWithFontCss(int colorUsage, boolean showProgress,
            boolean showTechnicalInfo, boolean showPlaylistPosition, boolean showClock,
            boolean showPlayerName, boolean showTrackNumber, boolean showBackgroundImage,
            boolean showArtistContext, String displayFont, String onlineFontCss) {
        StringBuilder fontCss = new StringBuilder();
        DisplayFonts.appendCss(fontCss, displayFont);
        fontCss.append(onlineFontCss);
        String fontSetup = fontCss.length() == 0 ? "" : startupFontScript(fontCss.toString());
        StringBuilder css = new StringBuilder();
        if (!showProgress) {
            // Hide progress independently of the technical/queue row.
            // Reclaim its reserved space only on the expanded Now Playing page.
            css.append(".np-controls-wide .np-time-layout,")
               .append(".np-controls .np-time-layout,")
               .append(".np-controls .np-pos,")
               .append(".np-controls .np-duration,")
               .append(".np-controls #pos-slider{display:none!important;}");
            appendHiddenProgressLayout(css, showTechnicalInfo || showPlaylistPosition);
        }
        if (!showPlaylistPosition) {
            if (showTechnicalInfo) {
                // Material renders the technical <obj> and the queue position
                // as separate children of the SAME .np-tech row: the latter
                // is a bare text node. CSS cannot target a bare text node, so
                // suppress inherited text, then restore text within <obj>.
                css.append(".np-tech{font-size:0!important;}")
                   .append(".np-tech obj{font-size:.85rem!important;}");
            } else {
                css.append(".np-tech{display:none!important;}");
            }
        }

        if (showClock || showPlayerName) {
            // np-only.css hides Material's toolbar and sets its height to zero.
            // Restore its existing clock and/or player title without moving them
            // or exposing the unrelated toolbar controls.
            css.append(":root{--main-toolbar-height:48px!important;}")
               .append("#main-toolbar{display:flex!important;}");
            if (showPlayerName) {
                // Vuetify renders the original v-layout as .layout and the
                // v-toolbar-title inside it as .v-toolbar__title.
                css.append("#main-toolbar>.v-toolbar__content>:not(.layout)")
                   .append(showClock ? ":not(.toolbar-clock)" : "")
                   .append("{display:none!important;}")
                   .append("#main-toolbar>.v-toolbar__content>.layout>:not(.v-toolbar__title),")
                   .append("#main-toolbar .v-toolbar__title .maintoolbar-subtitle,")
                   .append("#main-toolbar .v-toolbar__title .player-status-icon{display:none!important;}")
                   .append("#main-toolbar .v-toolbar__title{pointer-events:none!important;}");
            } else {
                css.append("#main-toolbar>.v-toolbar__content>:not(.toolbar-clock){display:none!important;}");
            }
        }

        // On wide desktop viewports Material Skin renders its clock directly.
        // On smaller Android WebViews, the original Vue component suppresses
        // it at <1300 CSS pixels. Relax only that computed visibility check,
        // keeping the clock's own DOM, formatting, localization and timer.
        // A future Material Skin update may require revisiting this adapter.
        String clockSetup = showClock
                ? "var installClock=function(tries){" +
                  "var bar=document.getElementById('main-toolbar');" +
                  "var vm=bar&&bar.__vue__;" +
                  "while(vm&&vm.$options&&vm.$options.name!=='lms-toolbar'&&" +
                  "vm.$options._componentTag!=='lms-toolbar'){vm=vm.$parent;}" +
                  "if(vm&&vm.$store&&typeof vm.$forceUpdate==='function'){" +
                  "if(!vm.__lyrionDisplayClock){" +
                  "Object.defineProperty(vm,'showClock',{configurable:true," +
                  "get:function(){return !!this.$store.state.nowPlayingClock&&" +
                  "this.nowPlayingExpanded;}});" +
                  "vm.__lyrionDisplayClock=true;}" +
                  "vm.$forceUpdate();return;}" +
                  "if(tries>0)setTimeout(function(){installClock(tries-1);},250);" +
                  "};installClock(20);"
                : "";

        return "(function(){try{" +
                "if(!document.getElementById('app'))return 'missing';" +
                "var colorKey='lms-material::colorUsage';" +
                "var expected='" + colorUsage + "';" +
                "var techKey='lms-material::techInfo';" +
                "var techWanted='" + showTechnicalInfo + "';" +
                "var clockKey='lms-material::nowPlayingClock';" +
                "var clockWanted='" + showClock + "';" +
                "var trackNumKey='lms-material::nowPlayingTrackNum';" +
                "var trackNumWanted='" + showTrackNumber + "';" +
                "var backdropKey='lms-material::nowPlayingBackdrop';" +
                "var backdropWanted='" + showBackgroundImage + "';" +
                "var contextKey='lms-material::nowPlayingContext';" +
                "var contextWanted='" + showArtistContext + "';" +
                "var changed=false;" +
                "if(localStorage.getItem(colorKey)!==expected){" +
                "localStorage.setItem(colorKey,expected);changed=true;}" +
                "if(localStorage.getItem(techKey)!==techWanted){" +
                "localStorage.setItem(techKey,techWanted);changed=true;}" +
                "if(localStorage.getItem(clockKey)!==clockWanted){" +
                "localStorage.setItem(clockKey,clockWanted);changed=true;}" +
                "if(localStorage.getItem(trackNumKey)!==trackNumWanted){" +
                "localStorage.setItem(trackNumKey,trackNumWanted);changed=true;}" +
                "if(localStorage.getItem(backdropKey)!==backdropWanted){" +
                "localStorage.setItem(backdropKey,backdropWanted);changed=true;}" +
                "if(localStorage.getItem(contextKey)!==contextWanted){" +
                "localStorage.setItem(contextKey,contextWanted);changed=true;}" +
                "if(changed){location.reload();return 'reload';}" +
                "var style=document.getElementById('lyrion-display-options');" +
                "if(!style){style=document.createElement('style');" +
                "style.id='lyrion-display-options';document.head.appendChild(style);}" +
                "style.__lyrionFontReady=null;document.documentElement.removeAttribute('data-lyrion-font-pending');" +
                "style.textContent='" + css + "';" +
                fontSetup +
                clockSetup +
                "return 'ready';}catch(e){return 'missing';}})()";
    }

    private static String startupFontScript(String fontCss) {
        return "(function(){" +
                "if(!document.fonts||typeof document.fonts.load!=='function'||typeof Promise!=='function')return;" +
                "var base=style.textContent,root=document.documentElement;" +
                "var pending='data-lyrion-font-pending';" +
                "function finish(loaded){" +
                "if(style.__lyrionFontReady!==finish)return;" +
                "style.__lyrionFontReady=null;clearTimeout(timeout);" +
                "if(!loaded)style.textContent=base;root.removeAttribute(pending);" +
                "}" +
                "style.__lyrionFontReady=finish;" +
                "var timeout=setTimeout(function(){finish(false);},2500);" +
                "root.setAttribute(pending,'');style.textContent=base+'" + fontCss + "'" +
                "+'html[data-lyrion-font-pending] #np-track-info{visibility:hidden!important;}';" +
                "function loadTrackFont(){" +
                "if(style.__lyrionFontReady!==finish)return;" +
                "try{" +
                "var info=document.getElementById('np-track-info');" +
                "if(!info){requestAnimationFrame(loadTrackFont);return;}" +
                "var family=getComputedStyle(info).fontFamily.split(',')[0];" +
                "var texts={},walk=document.createTreeWalker(info,NodeFilter.SHOW_TEXT,null,false),node;" +
                "while((node=walk.nextNode())){" +
                "var text=node.nodeValue.trim();if(!text)continue;" +
                "var metrics=getComputedStyle(node.parentElement);" +
                "if(metrics.fontFamily.split(',')[0]!==family)continue;" +
                "var weight=metrics.fontWeight;texts[weight]=(texts[weight]||'')+text;" +
                "}" +
                "var loads=Object.keys(texts).map(function(weight){" +
                "return document.fonts.load(weight+' 16px '+family,texts[weight]);});" +
                "if(!loads.length){requestAnimationFrame(loadTrackFont);return;}" +
                "Promise.all(loads).then(function(){finish(true);},function(){finish(false);});" +
                "}catch(e){finish(false);}" +
                "}loadTrackFont();})();";
    }

    /**
     * Keep Material's layout and its own cover/metadata elements. The regular
     * landscape view reserves vertical space for the controls even after
     * the progress elements are hidden. Other layouts keep native sizing.
     */
    private static void appendHiddenProgressLayout(StringBuilder css, boolean showMetadata) {
        final String regularLandscape =
                "#np-page .np-image-landscape:not(.np-image-landscape-wide),"
                + "#np-page .np-details-landscape:not(.np-details-landscape-wide)";
        // A visible metadata row is about 35 CSS px including native padding.
        // Leave a small margin; do not reserve space if both fields are off.
        css.append("#np-page{--lyrion-controls-reserve:")
           .append(showMetadata ? "40px" : "0px").append(";}");
        if (showMetadata) {
            // Material's native controls put the time row, its no-time placeholder,
            // portrait spacer and (already hidden) playback buttons in
            // sibling flex items. Hide those wrappers, not the metadata row.
            css.append("#np-page .np-controls>.flex:not(.np-tech),")
               .append("#np-page .np-controls-wide>.flex:not(.np-tech){display:none!important;}")
               .append("#np-page .np-controls{bottom:var(--bottom-pad)!important;}");
        } else {
            css.append("#np-page .np-controls,#np-page .np-controls-wide{display:none!important;}");
        }

        // Wide landscape already uses the available cover height. Leave
        // both wide and portrait geometry entirely to Material Skin.
        // On regular landscape only, replace the fixed native controls
        // reservation and the 50vw cover limit. Retain enough text width
        // to avoid the verified 4:3 wrapping regression. Engines without
        // CSS min()/max() keep their original native geometry.
        css.append("@supports (width:min(10px,5vw)) and (width:max(10px,5vw)){")
           .append(regularLandscape).append("{")
           .append("--np-landscape-item-height:calc(var(--100vh) - var(--main-toolbar-height) - var(--bottom-pad) - var(--lyrion-controls-reserve))!important;")
           .append("--np-image-landscape-height:min(var(--np-landscape-item-height),max(50vw,calc(100vw - max(256px,var(--100vh)*0.5))))!important;")
           .append("--np-image-landscape-size:calc(var(--np-image-landscape-height) - var(--np-image-border)*2)!important;")
           .append("--np-landscape-top-pad:calc((var(--np-landscape-item-height) - var(--np-image-landscape-size))/2)!important;")
           .append("}}");
    }
}
