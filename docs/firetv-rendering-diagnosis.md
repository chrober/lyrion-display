# Fire TV rendering diagnosis — 2026-12-02

Scope: Fire TV Stick 4K (2018), v0.5.2 diagnostic builds. No diagnostic code is intended for release.

## Results

| Background | Animation | Background transition | Result |
|---|---|---|---|
| On | On | Crossfade | Process exited during first switch |
| Off | On | — | 10 switches without process exit |
| On | On | Standard | 10 switches without process exit |
| On | Off | — | 10 switches without process exit |

Diagnostic runs: [initial](https://github.com/chrober/lyrion-display/actions/runs/46897180933), [follow-up](https://github.com/chrober/lyrion-display/actions/runs/46900877078). The follow-up used a different playlist from the initial test. These are short device tests, not a general stability guarantee.

The prior log analysis reported a native SIGSEGV in the PowerVR EGL/GLES driver on the Chromium GPU thread, during artwork preparation before the crossfade began. An additional background layer is a plausible trigger, not a proven root cause. Standard avoids the additional background clone. No further rendering experiments are planned.

## Decision

Use the existing Standard background transition on the affected device. Preserve existing settings, defaults and help text. Do not merge this diagnostic branch. Do not claim a Fire TV crash fix in the release notes.

Regular release baseline: `35652f7583d214550369d225137ef4c501c0eb25`. Restored RC `74acbe19b5d9a981909d70c2e2badbdc8e1b021b` has the identical source tree. [Regular signed RC](https://github.com/chrober/lyrion-display/actions/runs/46901771777).