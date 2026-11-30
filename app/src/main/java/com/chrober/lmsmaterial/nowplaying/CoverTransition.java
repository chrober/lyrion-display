package com.chrober.lmsmaterial.nowplaying;

import android.content.Context;
import android.util.Log;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Optional, fail-closed foreground artwork adapter. Never gates page readiness. */
final class CoverTransition {
    private CoverTransition() { }

    static final int DEFAULT_DURATION_MS = 1500;
    static final int[] DURATIONS_MS = {500, 750, 1000, 1500, 2000, 2500, 3000};

    static final String[] EFFECT_KEYS = {"sync", "sequential", "crossfade", "soft", "slide", "scale", "blur", "blur-crossfade", "wipe"};
    static final String[] EFFECT_LABELS = {"Standard", "Fade out / in", "Crossfade", "Soft crossfade",
            "Slide & fade", "Scale & fade", "Blur & fade", "Blur & crossfade", "Wipe"};

    private static String normalizeEffect(String mode, String fallback) {
        for (String allowed : EFFECT_KEYS) if (allowed.equals(mode)) return allowed;
        return fallback;
    }

    static String normalizeTextMode(String mode) {
        return normalizeEffect(mode, "crossfade");
    }

    static String normalizeCoverMode(String mode) {
        return normalizeEffect(mode, "crossfade");
    }

    static int normalizeDuration(int duration) {
        for (int allowed : DURATIONS_MS) if (duration == allowed) return duration;
        return DEFAULT_DURATION_MS;
    }

    static String normalizeMode(String mode) {
        // Removed experimental modes and unknown values use sync.
        return normalizeEffect(mode, "sync");
    }

    static String javascript(Context context) throws IOException {
        return javascript(context, "sync");
    }

    static String javascript(Context context, String mode) throws IOException {
        return javascript(context, mode, "crossfade", DEFAULT_DURATION_MS);
    }

    static String javascript(Context context, String mode, String textMode, int duration) throws IOException {
        return javascript(context, mode, textMode, "crossfade", duration);
    }

    static String javascript(Context context, String mode, String textMode, String coverMode, int duration) throws IOException {
        return javascript(context, mode, textMode, coverMode, duration, true);
    }

    static String javascript(Context context, String mode, String textMode, String coverMode, int duration, boolean animate) throws IOException {
        try (InputStream input = context.getAssets().open("cover-transition.js");
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            // Mode is normalized to a fixed allowlist before injection.
            return new String(output.toByteArray(), StandardCharsets.UTF_8)
                    .replace("/*__ANIMATE_TRACK_CHANGES__*/true", Boolean.toString(animate))
                    .replace("/*__BACKGROUND_MODE__*/'sync'", "'" + normalizeMode(mode) + "'")
                    .replace("/*__TRACK_TEXT_MODE__*/'crossfade'", "'" + normalizeTextMode(textMode) + "'")
                    .replace("/*__COVER_MODE__*/'crossfade'", "'" + normalizeCoverMode(coverMode) + "'")
                    .replace("/*__TRANSITION_DURATION__*/1500", Integer.toString(normalizeDuration(duration)));
        }
    }

    static String disableJavascript() {
        return "(function(){var s=window.__lyrionCoverTransition;"
                + "if(s&&typeof s.stop==='function')s.stop();"
                + "return 'disabled';})()";
    }

    static void configure(Context context, WebView view, String mode, String textMode, String coverMode, int duration, boolean enabled) {
        try {
            view.evaluateJavascript(javascript(context, mode, textMode, coverMode, duration, enabled), raw -> {
                // Do not log arbitrary WebView content, URLs or player information.
                if (raw != null && raw.matches("\\\"(active|checking|disabled|unsupported-mode|unsupported-version|unsupported-webview|unsupported-dom|render-fallback|snapshot-unavailable|decode-fallback|load-timeout|changed-layout|page-hidden)\\\""))
                    Log.i("LyrionCoverTransition", "state=" + raw);
            });
        } catch (Exception ignored) {
            Log.i("LyrionCoverTransition", "state=unavailable");
        }
    }
}
