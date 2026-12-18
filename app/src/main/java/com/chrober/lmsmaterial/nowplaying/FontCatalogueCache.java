package com.chrober.lmsmaterial.nowplaying;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** App-owned catalogue snapshot, not an HTTP freshness claim. No bundled data. */
final class FontCatalogueCache {
    static final long REFRESH_INTERVAL = 24L * 60L * 60L * 1000L;
    static final class Snapshot {
        final JSONArray fonts;
        final String etag;
        final long checkedAt;
        Snapshot(JSONArray fonts, String etag, long checkedAt) {
            this.fonts = fonts;
            this.etag = etag;
            this.checkedAt = checkedAt;
        }
        boolean fresh(long now) {
            return checkedAt > 0 && now >= checkedAt && now - checkedAt < REFRESH_INTERVAL;
        }
    }

    private final AtomicFile file;
    FontCatalogueCache(File directory) {
        file = new AtomicFile(new File(directory, "fontsource-catalogue.json"));
    }

    synchronized Snapshot load() {
        try (java.io.InputStream input = file.openRead()) {
            JSONObject json = new JSONObject(new String(FontsourceClient.read(input,
                    FontsourceClient.MAX_JSON + 4096), StandardCharsets.UTF_8));
            JSONArray fonts = FontsourceClient.parseCatalogue(json.getJSONArray("fonts").toString());
            return new Snapshot(fonts, json.optString("etag", ""), json.getLong("checkedAt"));
        } catch (Exception invalid) { return null; }
    }

    synchronized Snapshot refresh(FontsourceClient.Transport transport, boolean force, long now)
            throws Exception {
        Snapshot old = load();
        if (!force && old != null && old.fresh(now)) return old;
        FontsourceClient.Response response = transport.get(FontsourceClient.CATALOGUE,
                old == null ? null : old.etag, FontsourceClient.MAX_JSON);
        Snapshot next;
        if (response.status == 304 && old != null) {
            next = new Snapshot(old.fonts, response.etag == null ? old.etag : response.etag, now);
        } else if (response.status == 200) {
            next = new Snapshot(FontsourceClient.parseCatalogue(response.text()),
                    response.etag == null ? "" : response.etag, now);
        } else throw new IOException("Unexpected catalogue response");
        JSONObject json = new JSONObject();
        json.put("fonts", next.fonts);
        json.put("etag", next.etag);
        json.put("checkedAt", next.checkedAt);
        FileOutputStream out = file.startWrite();
        try {
            out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (Exception e) {
            file.failWrite(out);
            throw e;
        }
        return next;
    }
}
