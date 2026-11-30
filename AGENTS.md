# Project terminology and transition invariants

**Track Text** / **track-related text** / **track-bezogener Text** / **Track-Texte**: title (including track number), artist, album, technical track information, playlist position, elapsed playback time, total or remaining playback time. The native track-info container may include its inline rating; keep it with that container.

Track Text explicitly excludes the progress bar (track, fill and buffer), cover artwork, background artwork, clock and player name. Use the semantic `getTrackTextNodes(parts)` group in `app/src/main/assets/cover-transition.js`. Do not change the progress bar's existing full-duration crossfade when modifying Track Text transitions. Both artworks have independently selected effects; unchanged cover URLs never animate either artwork. All animated groups share one duration and timeline. Standard background changes at the midpoint. Preserve live native playback updates, exact Material Skin allowlist, legacy WebView support and fail-closed cleanup.

See [Track transition compatibility and implementation](docs/TRACK_TRANSITIONS.md). Add regression coverage when changing any of these contracts.

All three effect selectors expose the same choices: Standard, Fade out / in, Crossfade, Soft crossfade, Slide & fade, Scale & fade, Blur & fade, Blur & crossfade, Wipe. Scale & fade shrinks outgoing content from normal size and grows incoming content from the same smaller size back to normal; never start enlarged. Preserve native background filter/transform and use the single-layer midpoint switch where possible. Experimental GPU effects require physical testing.

Cover transition uses the same nine options as Background transition and Track text transition. Crossfade remains the foreground default, Standard the background default. Only the progress bar always crossfades. The outgoing foreground snapshot remains bounded and is retained for Standard to hold the old artwork reliably without mutating native URLs.

Blur & fade remains sequential; Blur & crossfade uses both outgoing and incoming opacity/filter animations for the entire duration with up to 5 px additional blur. Background Blur & crossfade requires the paired layers and preserves the native filter chain. Never add blur to the progress bar.
