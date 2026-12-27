package relevance.history;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Cloudflare's decision model, asked through OpenRouter, and the title and channel it decides on. */
final class Clef {
    private static final String MODEL = "cloudflare/clef-2";
    private static final String QUESTION = "The user described which videos they want in their watch history in \"wanted\". "
            + "It may list several kinds; one match is enough. Does \"video\" fit that description?";

    static final class Problem extends Exception {
        final boolean retry;

        Problem(String text, boolean retry) {
            super(text);
            this.retry = retry;
        }
    }

    private static final class Answer {
        int code;
        String body;
    }

    private Clef() {
    }

    /** Title and channel as the uploader wrote them. YouTube's own app may show a translated title. */
    static void describe(Entry e) throws Problem {
        try {
            String page = "https://www.youtube.com/watch?v=" + e.id;
            Answer a = request("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(page, "UTF-8"), null, null);
            if (a.code == 401 || a.code == 403 || a.code == 404)
                throw new Problem("YouTube doesn't give out the title of this video, for example because it is private.", false);
            if (a.code != 200) throw new Problem("YouTube didn't give the title of this video (" + a.code + ").", true);
            JSONObject o = new JSONObject(a.body);
            e.title = o.getString("title");
            e.channel = o.optString("author_name");
        } catch (IOException x) {
            throw new Problem("No connection to YouTube.", true);
        } catch (JSONException x) {
            throw new Problem("YouTube's answer about this video could not be read.", true);
        }
    }

    /** How likely the video fits the description, from 0 to 1. */
    static double ask(String title, String channel, String wanted, String key) throws Problem {
        try {
            JSONObject body = new JSONObject()
                    .put("model", MODEL)
                    .put("state", new JSONObject()
                            .put("video", new JSONObject().put("title", title).put("channel", channel))
                            .put("wanted", wanted))
                    .put("questions", new JSONObject().put("keep", new JSONObject().put("type", "noul").put("instructions", QUESTION)));
            Answer a = request("https://openrouter.ai/api/v1/decisions", body.toString(), key);
            if (a.code == 401) throw new Problem("OpenRouter refused the key. It may be mistyped, switched off or deleted.", false);
            if (a.code == 402) throw new Problem("Your credit at OpenRouter is used up, or the key has reached its limit.", true);
            if (a.code != 200) {
                String why = reason(a.body);
                if (a.code == 429) throw new Problem("OpenRouter's limit is reached for now." + why, true);
                throw new Problem("OpenRouter answered with an error (" + a.code + ")." + why, a.code >= 500);
            }
            JSONObject keep = new JSONObject(a.body).getJSONObject("answers").getJSONObject("keep");
            if ("refusal".equals(keep.optString("type"))) throw new Problem("Clef refused to decide about this video.", false);
            return keep.getDouble("noul");
        } catch (IOException x) {
            throw new Problem("No connection to OpenRouter.", true);
        } catch (JSONException x) {
            throw new Problem("OpenRouter's answer could not be read.", true);
        }
    }

    /** What OpenRouter says about an error. In front of it may be another server that answers with a web page. */
    private static String reason(String body) {
        try {
            return " " + new JSONObject(body).getJSONObject("error").getString("message");
        } catch (JSONException x) {
            return "";
        }
    }

    private static Answer request(String url, String body, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            Answer a = new Answer();
            a.code = c.getResponseCode();
            InputStream in = a.code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            if (in != null) try (InputStream s = in) {
                byte[] b = new byte[8192];
                for (int n; (n = s.read(b)) > 0; ) all.write(b, 0, n);
            }
            a.body = all.toString("UTF-8");
            return a;
        } finally {
            c.disconnect();
        }
    }
}
