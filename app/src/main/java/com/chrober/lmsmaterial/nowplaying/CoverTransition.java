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

    static String normalizeMode(String mode) {
        // Migrate the removed experimental dim mode and unknown values.
        return "crossfade".equals(mode) || "none".equals(mode) ? mode : "sync";
    }

    static String javascript(Context context) throws IOException {
        return javascript(context, "sync");
    }

    static String javascript(Context context, String mode) throws IOException {
        try (InputStream input = context.getAssets().open("cover-transition.js");
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            // Mode is normalized to a fixed allowlist before injection.
            return new String(output.toByteArray(), StandardCharsets.UTF_8)
                    .replace("/*__BACKGROUND_MODE__*/'sync'", "'" + normalizeMode(mode) + "'");
        }
    }

    static void install(Context context, WebView view, String mode) {
        try {
            view.evaluateJavascript(javascript(context, mode), raw -> {
                // Do not log arbitrary WebView content, URLs or player information.
                if (raw != null && raw.matches("\\\"(active|checking|unsupported-mode|unsupported-version|unsupported-webview|unsupported-dom|render-fallback|snapshot-unavailable|decode-fallback|load-timeout|changed-layout|page-hidden)\\\""))
                    Log.i("LyrionCoverTransition", "state=" + raw);
            });
        } catch (Exception ignored) {
            Log.i("LyrionCoverTransition", "state=unavailable");
        }
    }
}
