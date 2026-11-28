# Diagnostic variant B: native background, no background crossfade

This isolated build is based on 7d7d280. Keep Show background image enabled for the comparison. The adapter does not create, hide, or animate a background overlay; Material Skin's own background updates normally, potentially earlier than the foreground/text fade. The foreground and all track text retain the same 1500 ms animation. All other code and compatibility gates are unchanged. Compare repeated transitions into the known problematic track with the original signed RC and record the crash buffer if a crash occurs. Do not merge or publish this diagnostic variant.

# Experimental synchronized cover transition

This is an experimental Lyrion Display 0.4.4 RC, not a public release.

- Allowlisted revision: **6.5.0**. Exact /np-only markers and expanded Now Playing cover, track-info and background DOM/CSS contracts are required. Unknown versions or structural changes fail closed, removing all temporary layers and visibility markers.
- The previous foreground is a bounded canvas snapshot. The previous text and background are detached clones of the native visual elements. The background layer reuses the already displayed CSS image URL and computed filter/geometry; normal browser caching applies, no explicit preload request.
- When Vue updates the cover, metadata and background together, hold the previous visual state until the new foreground is loaded/decoded. Reveal both native images and start the outgoing text fade and incoming live text fade in the same animation frame; fade both old image layers out over the same 1500 ms.
- The technical/queue row, elapsed and total/remaining playback times join the outgoing text snapshots and incoming live text animation. The progress bar and cover-based accent color remain native and live. No Vue state, text, URL, server preference or persistent client preference is modified.
- Same-cover title changes remain immediate and refresh the held snapshot. If metadata and cover change in separate Vue updates, text already painted before the cover change cannot be retroactively held; verify on real devices.
- Background disabled is supported (no background overlay). Missing covers, unsupported WebView features, decode failures, layout changes and an eight-second load timeout return to native rendering; resizing resets the snapshot.
- Initial load is not animated. Special dimmed/placeholder/overlay/emblem states use native rendering. Rapid skips discard outdated pending work. Test physical Fire TV performance with both layers, particularly the CSS blur, and check no stale text or image remains after fallback.
- `window.__lyrionCoverTransition.status` exposes the compatibility decision without URLs or names.

The held text snapshot freezes the measured bounding boxes of its original direct children (title, artist, album and optional rating) so changing from a native flex item to a fixed overlay does not change paragraph gaps or wrapping. No native paragraph style is changed. The WebView test compares row geometry before and during a deliberately delayed cover load.

Only visible text is snapshotted. Existing settings remain authoritative; hidden fields are not recreated. Incoming text uses a temporary opacity-only CSS animation on the native element (rather than a frozen incoming snapshot), so elapsed/remaining time continues updating during the fade. All markers and layers are removed on completion or compatibility fallback. Same-cover transitions remain immediate for now.

Wrapped text snapshots also freeze computed typography on nested inline elements, including the artist/album links and localized context prefixes. In particular, preserve the original resolved line-height for every nested font size rather than changing inheritance when a paragraph is positioned in the overlay. A regression fixture uses the multi-line artist example with Material's inline `<obj>` elements and compares actual Range line rectangles and computed inline styles before and during the transition.
