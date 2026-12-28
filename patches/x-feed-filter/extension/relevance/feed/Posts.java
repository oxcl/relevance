package relevance.feed;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads X's own post objects. */
final class Posts {
    private static final int MAX_TEXT = 4000;
    private static final Pattern USER = Pattern.compile("screenName=(.*?), name=(.*?), profileImageUrl=", Pattern.DOTALL);
    private static final Pattern ALT = Pattern.compile("MediaContentImage\\(.*?, altText=(.*?), primaryColors=", Pattern.DOTALL);
    private static final Pattern CARD = Pattern.compile("CardBinding\\(key=(title|description|domain|vanity_url), value=StringValue\\(value=(.*?)\\)\\)", Pattern.DOTALL);
    private static final Pattern ARTICLE = Pattern.compile("^Article\\(id=.*?, title=(.*?), previewText=(.*?), mediaInfo=", Pattern.DOTALL);

    /** What is judged as a whole: a single post, or a conversation of several. */
    static final class Unit {
        String id;
        String author = "", handle = "", text = "";
        JSONObject state;
    }

    private static volatile Map<String, Field> fields;

    private Posts() {
    }

    /** The patch puts the answer in here. */
    private static String fields() {
        return "";
    }

    private static Map<String, Field> all() throws ReflectiveOperationException {
        Map<String, Field> m = fields;
        if (m == null) {
            m = new HashMap<>();
            for (String line : fields().split(";")) {
                String[] p = line.split(" ");
                Field f = Class.forName(p[1], false, Posts.class.getClassLoader()).getDeclaredField(p[2]);
                f.setAccessible(true);
                m.put(p[0], f);
            }
            fields = m;
        }
        return m;
    }

    /** Null if there is no such field, or if the object is of another kind. */
    private static Object get(String key, Object of) throws ReflectiveOperationException {
        Field f = all().get(key);
        return f == null || !f.getDeclaringClass().isInstance(of) ? null : f.get(of);
    }

    /** Null for everything that isn't made of posts only: cursors, suggested accounts, headings, … */
    static Unit unit(Object item) throws ReflectiveOperationException, JSONException {
        List<Object> found = new ArrayList<>();
        Object single = get("item.post", item);
        if (single != null) found.add(single);
        else if (get("module.items", item) instanceof List) {
            for (Object inner : (List<?>) get("module.items", item)) {
                Object part = get("moduleItem.item", inner);
                Object post = get("item.post", part);
                if (post != null) found.add(post);
                else if (part != null && !part.toString().startsWith("UrtTimelineCursor(")) return null;
            }
        }
        Unit u = null;
        JSONArray before = new JSONArray();
        StringBuilder ids = new StringBuilder();
        for (Object result : found) {
            Unit one = post(result);
            if (one == null) continue; // deleted or not available
            if (u != null) before.put(u.state);
            ids.append(ids.length() == 0 ? "" : "-").append(one.id);
            u = one;
        }
        if (u == null) return null;
        // in a conversation the last post is the one the others lead to
        if (before.length() > 0) u.state.put("earlier_in_conversation", before);
        u.id = ids.toString();
        return u;
    }

    private static Unit post(Object shown) throws ReflectiveOperationException, JSONException {
        Object post = get("shown.post", shown), quoted = get("shown.quoted", shown), reposted = get("shown.reposted", shown);
        if (post == null) return null;
        String by = null;
        if (get("reposted.post", reposted) != null) {
            by = user(post)[1];
            post = get("reposted.post", reposted);
            if (get("reposted.quoted", reposted) != null) quoted = get("reposted.quoted", reposted);
        }
        Unit u = new Unit();
        u.id = String.valueOf(get("post.id", post));
        String[] who = user(post);
        u.author = who[0];
        u.handle = who[1];
        u.state = describe(post);
        u.text = u.state.optString("text");
        if (by != null) u.state.put("reposted_by", "@" + by);
        Object inner = get("shown.post", quoted);
        if (inner != null) {
            u.state.put("quoted_post", describe(inner));
            if (u.text.isEmpty()) u.text = u.state.getJSONObject("quoted_post").optString("text");
        }
        return u;
    }

    /** Name and @name. */
    private static String[] user(Object post) throws ReflectiveOperationException {
        Matcher m = USER.matcher(String.valueOf(get("post.author", post)));
        return m.find() ? new String[]{known(m.group(2)), known(m.group(1))} : new String[]{"", ""};
    }

    private static JSONObject describe(Object post) throws ReflectiveOperationException, JSONException {
        JSONObject o = new JSONObject();
        String[] who = user(post);
        o.put("author", (who[0] + " @" + who[1]).trim());
        String text = String.valueOf(get("post.text", post));
        String full = longest(get("long.result", get("post.long", post)));
        if (full.length() > text.length()) text = full;
        o.put("text", cut(text));
        Object to = get("post.replyTo", post);
        if (to != null) o.put("reply_to", "@" + to);

        Object media = get("post.media", post);
        if (media instanceof List && !((List<?>) media).isEmpty()) {
            int images = 0, videos = 0;
            JSONArray alt = new JSONArray();
            for (Object m : (List<?>) media) {
                String s = String.valueOf(m);
                int video = s.indexOf("MediaContentVideo("), gif = s.indexOf("MediaContentGif(");
                if (video >= 0 || gif >= 0) videos++;
                else images++;
                Matcher a = ALT.matcher(s);
                if (a.find() && !known(a.group(1)).isEmpty()) alt.put(cut(a.group(1)));
            }
            o.put("attached", (images > 0 ? images + (images == 1 ? " image" : " images") : "") + (images > 0 && videos > 0 ? ", " : "")
                    + (videos > 0 ? videos + (videos == 1 ? " video" : " videos") : ""));
            if (alt.length() > 0) o.put("image_descriptions", alt);
        }
        Object card = get("post.card", post);
        if (card != null) {
            JSONObject link = new JSONObject();
            Matcher m = CARD.matcher(card.toString());
            while (m.find()) if (!known(m.group(2)).isEmpty()) link.put(m.group(1).equals("vanity_url") ? "domain" : m.group(1), cut(m.group(2)));
            if (link.length() > 0) o.put("link", link);
        }
        Object article = get("post.article", post);
        if (article != null) {
            Matcher m = ARTICLE.matcher(article.toString());
            if (m.find()) o.put("article", new JSONObject().put("title", cut(known(m.group(1)))).put("start", cut(known(m.group(2)))));
        }
        return o;
    }

    /** The text of a long post is the only long string in its object. */
    private static String longest(Object of) throws ReflectiveOperationException {
        String best = "";
        if (of != null) for (Field f : of.getClass().getDeclaredFields()) {
            if (f.getType() != String.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            String s = (String) f.get(of);
            if (s != null && s.length() > best.length()) best = s;
        }
        return best;
    }

    private static String known(String s) {
        return s == null || s.equals("null") ? "" : s;
    }

    private static String cut(String s) {
        if (s.length() <= MAX_TEXT) return s;
        // never through the middle of an emoji
        return s.substring(0, Character.isHighSurrogate(s.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT) + "…";
    }
}
