# Now Playing layout regression matrix

## Contract

The app remains a display-only wrapper around native Material Skin.
The `/material/np-only` endpoint in Material 6.5.0 and 6.5.1 forces desktop layout
even on Android. Its expanded view has regular landscape, wide landscape,
and portrait variants.

When playback progress is off:

- If technical information and playlist position are both off, hide the
  entire native controls container and reserve no height for it.
- Otherwise keep the native metadata flex item and remove the time,
  placeholder, spacer and hidden transport-control flex items. Reserve
  40 CSS pixels (the measured metadata row including padding was 35px).
  This reservation is based on settings: a queue-only single-track
  display may conservatively leave the small reserve even if the native
  row is absent.
- Regular landscape overrides the native item height, cover-column
  width, cover size and dependent top padding. The size reaches the
  available height at the manually accepted 895x518 and 1392x928
  viewports. On engines supporting CSS min()/max(), the column preserves
  at least 240px and half the viewport height as horizontal text space
  (before the native 16px right border), where the original 50vw layout
  allows it. The additional aspect-ratio-sensitive cap avoids a verified
  long-metadata clipping regression at 1024x768 with the toolbar enabled.
- Wide landscape and portrait retain the exact native cover and track
  information geometry. Only playback control visibility changes.
  The native portrait layout may leave some unused space; we deliberately
  do not replace its separate sizing policy.
- No changes when playback progress is on beyond the existing independent
  display options. No new settings, runtime measurement or resize listeners.
- No runtime Material revision check. The overrides are scoped to the
  native Now Playing selectors and geometry is gated by CSS min()/max()
  support. Older engines keep native geometry and only hide controls.
  No :has() dependency, new observer, or version-specific layout branch.
  A changed upstream DOM/CSS contract may require a future adapter fix;
  a version number alone must never disable the feature.

## Reproduce the browser matrix

Check out Material Skin at commit
`f3cdaeacf9077dec4b8df25de5d721aed50862cf` (tag 6.5.0) or
`e0198cd3e2904aa43fc8d2f4baaa2f5c1f537947` (tag 6.5.1) beside this repo.
With a JDK and Python installed:

    python -m pip install playwright==1.56.0
    python -m playwright install chromium
    python tools/tests/now_playing_layout.py --material ../lms-material --revision 6.5.0 --output layout-results

For tag 6.5.1, use `--revision 6.5.1`. CI runs both pinned revisions independently.

GitHub Actions runs this on pull requests and main. The harness compiles
the production Java script generator, uses the pinned upstream CSS,
Vue/Vuetify, progress component, exact layout selection method and
relevant native template fragments, and supplies deterministic mock
player state. The browser matrix does not run a real LMS server or the
entire Material application.

Ten viewport sizes cover 16:9, 21:9, 3:2, 4:3, 1:1, 3:4 and 9:16.
All eight progress/technical/queue combinations, with and without toolbar
reservation and short/long metadata, yield 320 primary cases; 40
additional cases exercise the no-time placeholder, per tested release.
At each viewport, future, DEV and missing revision globals must produce
the same geometry as the actual tested release. The JSON geometry report and
before/after screenshots are CI artifacts. Tests verify visibility,
cover dimensions, available text space, overlap, clipping regressions
and the exact two manually approved cover sizes.

The suite is a native-component browser regression, not an Android
WebView compatibility, GPU stability or complete live LMS integration
test. A physical Fire TV/tablet check remains part of release acceptance.
