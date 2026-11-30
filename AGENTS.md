# Project terminology and transition invariants

**Track Text** / **track-related text** / **track-bezogener Text** / **Track-Texte**: title (including track number), artist, album, technical track information, playlist position, elapsed playback time, total or remaining playback time. The native track-info container may include its inline rating; keep it with that container.

Track Text explicitly excludes the progress bar (track, fill and buffer), cover artwork, background artwork, clock and player name. Use the semantic `getTrackTextNodes(parts)` group in `app/src/main/assets/cover-transition.js`. Do not change the progress bar's existing full-duration crossfade when modifying Track Text transitions. Both artworks preserve their existing modes; unchanged cover URLs never animate either artwork. All animated groups share one duration and timeline. Standard background changes at the midpoint. Preserve live native playback updates, exact Material Skin allowlist, legacy WebView support and fail-closed cleanup.

See [Track transition compatibility and implementation](docs/TRACK_TRANSITIONS.md). Add regression coverage when changing any of these contracts.
