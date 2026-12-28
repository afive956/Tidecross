package org.oppobridge.diagnostic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Small HTTPS-only reader for the two explicit opt-in/online services used by Tidecross. */
final class TideHttp {
    private TideHttp() {
    }

    static String get(String rawUrl, int maxBytes, int timeoutMs, String accept) throws IOException {
        URL url = new URL(rawUrl);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("HTTPS required");
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setInstanceFollowRedirects(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "Tidecross/1.2.7 (Android)");
            connection.setRequestProperty("Accept", accept == null ? "application/json" : accept);
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            byte[] body = readLimited(stream, maxBytes);
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            return new String(body, StandardCharsets.UTF_8);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] readLimited(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) return new byte[0];
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) throw new IOException("response too large");
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }
}
