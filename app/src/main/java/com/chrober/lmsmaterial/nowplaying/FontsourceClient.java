package com.chrober.lmsmaterial.nowplaying;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Native HTTPS only; never inject provider URLs or metadata into the WebView. */
final class FontsourceClient {
    static final String CATALOGUE = "https://api.fontsource.org/v1/fonts?type=google";
    static final int MAX_JSON = 8 * 1024 * 1024;
    static final int MAX_FONT = 8 * 1024 * 1024;

    static boolean safeId(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9-]{0,119}");
    }

    static final class Response {
        final int status;
        final String etag;
        final byte[] body;
        Response(int status, String etag, byte[] body) {
            this.status = status;
            this.etag = etag;
            this.body = body;
        }
        String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    interface Transport {
        Response get(String url, String etag, int limit) throws IOException;
    }

    static boolean allowedUrl(String value) {
        try {
            URL url = new URL(value);
            String host = url.getHost();
            return "https".equals(url.getProtocol()) && url.getUserInfo() == null
                    && url.getRef() == null && (url.getPort() == -1 || url.getPort() == 443)
                    && ("api.fontsource.org".equals(host) || "cdn.jsdelivr.net".equals(host));
        } catch (Exception e) { return false; }
    }

    static final Transport HTTPS = (value, etag, limit) -> {
        if (!allowedUrl(value)) throw new IOException("Unexpected font provider URL");
        HttpsURLConnection connection = (HttpsURLConnection) new URL(value).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (etag != null && !etag.isEmpty())
                connection.setRequestProperty("If-None-Match", etag);
            int status = connection.getResponseCode();
            String tag = connection.getHeaderField("ETag");
            if (status == 304) return new Response(status, tag, new byte[0]);
            if (status != 200) throw new IOException("Font provider returned HTTP " + status);
            try (InputStream raw = connection.getInputStream();
                 InputStream input = "gzip".equalsIgnoreCase(connection.getContentEncoding())
                         ? new GZIPInputStream(raw) : raw) {
                return new Response(status, tag, read(input, limit));
            }
        } finally { connection.disconnect(); }
    };

    static byte[] read(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = input.read(chunk)) != -1) {
            if (buffer.size() > limit - n) throw new IOException("Font response too large");
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }

    static JSONArray parseCatalogue(String body) throws JSONException {
        JSONArray array = new JSONArray(body);
        if (array.length() == 0 || array.length() > 20000)
            throw new JSONException("Invalid catalogue length");
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject font = array.getJSONObject(i);
            String id = font.getString("id");
            String name = font.getString("family");
            if (!safeId(id) || name.trim().isEmpty() || name.length() > 200
                    || !"google".equals(font.getString("type")) || !ids.add(id))
                throw new JSONException("Invalid catalogue entry");
        }
        return array;
    }

    private FontsourceClient() { }
}
