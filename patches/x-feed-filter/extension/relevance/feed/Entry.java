package relevance.feed;

import org.json.JSONException;
import org.json.JSONObject;

/** One post, or conversation, and what was decided about it. */
final class Entry {
    static final int OPEN = 0, SHOWN = 1, HIDDEN = 2;

    final String id;
    String author = "", handle = "", text = "", problem;
    int verdict = OPEN;
    /** How well it fits each description, from 0 to 1. Below 0 if it wasn't asked. */
    double show = -1, hide = -1;
    boolean byUser;
    String rules = "";
    long at = System.currentTimeMillis();

    Entry(String id) {
        this.id = id;
    }

    /** What is to be hidden wins. Without a description of what to show, everything else stays. */
    void decide() {
        verdict = hide >= .5 || (show >= 0 && show < .5) ? HIDDEN : SHOWN;
    }

    /** True if the description of what to hide made the difference. */
    boolean unwanted() {
        return hide >= .5;
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("author", author).put("handle", handle).put("text", text).put("problem", problem)
                .put("verdict", verdict).put("show", show).put("hide", hide).put("byUser", byUser).put("rules", rules).put("at", at);
    }

    static Entry of(JSONObject o) throws JSONException {
        Entry e = new Entry(o.getString("id"));
        e.author = o.optString("author");
        e.handle = o.optString("handle");
        e.text = o.optString("text");
        e.problem = o.has("problem") ? o.getString("problem") : null;
        e.verdict = o.getInt("verdict");
        e.show = o.optDouble("show", -1);
        e.hide = o.optDouble("hide", -1);
        e.byUser = o.optBoolean("byUser");
        e.rules = o.optString("rules");
        e.at = o.getLong("at");
        return e;
    }
}
