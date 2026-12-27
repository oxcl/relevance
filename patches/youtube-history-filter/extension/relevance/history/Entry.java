package relevance.history;

import org.json.JSONException;
import org.json.JSONObject;

/** One line of the list: a video and what was decided about it. */
final class Entry {
    static final int OPEN = 0, KEPT = 1, OUT = 2;

    final String id;
    String title = "", channel = "", problem;
    int verdict = OPEN;
    double score = -1;
    boolean byUser;
    String rule = "";
    long at = System.currentTimeMillis();

    Entry(String id) {
        this.id = id;
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("title", title).put("channel", channel).put("problem", problem)
                .put("verdict", verdict).put("score", score).put("byUser", byUser).put("rule", rule).put("at", at);
    }

    static Entry of(JSONObject o) throws JSONException {
        Entry e = new Entry(o.getString("id"));
        e.title = o.optString("title");
        e.channel = o.optString("channel");
        e.problem = o.has("problem") ? o.getString("problem") : null;
        e.verdict = o.getInt("verdict");
        e.score = o.optDouble("score", -1);
        e.byUser = o.optBoolean("byUser");
        e.rule = o.optString("rule");
        e.at = o.getLong("at");
        return e;
    }
}
