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
        StringBuilder css = new StringBuilder();
        StringBuilder layoutCss = new StringBuilder();
        if (!showProgress) {
            // Hide progress independently of the technical/queue row.
            // Reclaim its reserved space only on the expanded Now Playing page.
            css.append(".np-controls-wide .np-time-layout,")
               .append(".np-controls .np-time-layout,")
               .append(".np-controls .np-pos,")
               .append(".np-controls .np-duration,")
               .append(".np-controls #pos-slider{display:none!important;}");
            appendHiddenProgressLayout(layoutCss, showTechnicalInfo || showPlaylistPosition);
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
                "style.textContent='" + css + "'+" +
                "(typeof LMS_MATERIAL_REVISION!=='undefined'&&LMS_MATERIAL_REVISION==='6.5.0'?" +
                "'" + layoutCss + "':'');" +
                clockSetup +
                "return 'ready';}catch(e){return 'missing';}})()";
    }

    /**
     * Keep Material's layout and its own cover/metadata elements. The regular
     * landscape and portrait views reserve vertical space for the controls
     * even after the progress elements are hidden. Wide landscape already
     * places those controls beside the artwork.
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
            // Material 6.5.0 puts the time row, its no-time placeholder,
            // portrait spacer and (already hidden) playback buttons in
            // sibling flex items. Hide those wrappers, not the metadata row.
            css.append("#np-page .np-controls>.flex:not(.np-tech),")
               .append("#np-page .np-controls-wide>.flex:not(.np-tech){display:none!important;}")
               .append("#np-page .np-controls{bottom:var(--bottom-pad)!important;}");
        } else {
            css.append("#np-page .np-controls,#np-page .np-controls-wide{display:none!important;}");
        }

        // In wide landscape the cover already uses its own height/width.
        // Only free the text column from the unused controls reservation.
        css.append("#np-page .np-details-landscape-wide{height:calc(var(--100vh) - var(--main-toolbar-height) - var(--bottom-pad) - var(--lyrion-controls-reserve)")
           .append(showMetadata ? " - 32px" : "").append(")!important;}");

        // All four original overrides are needed. Scope the variables to
        // regular landscape so that wide landscape keeps its native geometry.
        // Recompute the dependent top padding in the same CSS scope.
        // The calc/media-query fallback does not require CSS min()/max().
        css.append(regularLandscape).append("{")
           .append("--np-landscape-item-height:calc(var(--100vh) - var(--main-toolbar-height) - var(--bottom-pad) - var(--lyrion-controls-reserve))!important;")
           .append("--np-image-landscape-height:50vw!important;")
           .append("--np-image-landscape-size:calc(var(--np-image-landscape-height) - var(--np-image-border)*2)!important;")
           .append("--np-landscape-top-pad:calc((var(--np-landscape-item-height) - var(--np-image-landscape-size))/2)!important;}")
           .append("@media(min-aspect-ratio:10/7){").append(regularLandscape)
           .append("{--np-image-landscape-height:var(--np-landscape-item-height)!important;}}");

        // On newer WebViews, cap the cover column to 70% of the width and
        // preserve at least 240px of text width when the viewport permits it.
        // Also retain half the viewport height as horizontal text space where
        // possible. This protects narrow landscape views with wrapped text,
        // while keeping the two manually accepted cover dimensions.
        css.append("@supports (width:min(10px,5vw)) and (width:max(10px,5vw)){")
           .append(regularLandscape)
           .append("{--np-image-landscape-height:min(var(--np-landscape-item-height),70vw,max(50vw,calc(100vw - 256px)),max(50vw,calc(100vw - var(--100vh)*0.5)))!important;}")
           // Portrait needs a separate size and text-area calculation.
           // Retain a substantial text area; do not just grow the cover to
           // the full display height. Old WebViews keep native portrait sizing.
           .append("#np-page{--np-portrait-image-size:min(calc(100vw - var(--np-image-border)*2),")
           .append("calc(var(--100vh) - var(--main-toolbar-height) - var(--bottom-pad) - var(--lyrion-controls-reserve) - 220px - var(--np-image-border)*2),")
           .append("calc((var(--100vh) - var(--main-toolbar-height) - var(--bottom-pad) - var(--lyrion-controls-reserve))*0.75))!important;}")
           .append("#np-page .np-portrait-track-info{")
           .append("top:calc(var(--main-toolbar-height) + var(--np-portrait-image-size) + var(--np-image-border)*2 + 16px)!important;")
           .append("bottom:calc(var(--bottom-pad) + var(--lyrion-controls-reserve))!important;height:auto!important;}")
           .append("}");
    }
}
