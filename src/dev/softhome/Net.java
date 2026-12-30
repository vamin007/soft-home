package dev.softhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fetches pages and pictures. Never on the main thread. */
final class Net {
    private static final String NAME = "Mozilla/5.0 (Linux; Android) SoftHome/5 (home screen for a TV)";

    static final class Answer {
        String address;           // where it came from in the end
        String type = "";
        byte[] body;

        String text() {
            Matcher m = Pattern.compile("charset=[\"']?([A-Za-z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(type);
            if (!m.find()) m.reset(new String(body, 0, Math.min(body.length, 2048), Charset.forName("ISO-8859-1"))).find();
            Charset c = Charset.forName("UTF-8");
            try {
                c = Charset.forName(m.group(1));
            } catch (RuntimeException e) {
                // it didn't say, or named one nobody knows
            }
            return new String(body, c);
        }
    }

    /** The server asked to be left alone for this many seconds. */
    static final class Busy extends IOException {
        final int seconds;

        Busy(int seconds) {
            super("too many requests, wait " + seconds + " s");
            this.seconds = seconds;
        }
    }

    /** The server answered, but not with what was asked for. */
    static final class Refused extends IOException {
        Refused(Object code) {
            super("answered " + code);
        }
    }

    private Net() {
    }

    /** Fetches at most this many bytes. What is longer is cut off, which is fine for the top of a page. */
    static Answer get(String address, int most) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
            try {
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", NAME);
                c.setRequestProperty("Accept-Language", "en-US,en;q=0.8");
                int code = c.getResponseCode();
                String to = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && to != null) {
                    address = new URL(new URL(address), to).toString();
                    if (!address.startsWith("http://") && !address.startsWith("https://")) throw new IOException("led to " + address);
                    continue;
                }
                if (code == 429 || code == 503) throw new Busy(Math.max(2, Math.min(60, c.getHeaderFieldInt("Retry-After", 10))));
                if (code != 200) throw new Refused(code);
                Answer a = new Answer();
                a.address = address;
                if (c.getContentType() != null) a.type = c.getContentType();
                a.body = read(c.getInputStream(), most);
                return a;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("sent round in circles");
    }

    private static byte[] read(InputStream in, int most) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] part = new byte[16384];
        try {
            for (int n; out.size() < most && (n = in.read(part)) > 0; ) out.write(part, 0, Math.min(n, most - out.size()));
        } finally {
            in.close();
        }
        return out.toByteArray();
    }
}
