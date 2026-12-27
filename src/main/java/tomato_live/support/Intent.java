package tomato_live.support;

import java.util.Locale;

/** Keyword routing used only when no model answers. */
public enum Intent {
    OPERATIONS, RIDER_STILL, DELAY, ARRIVAL, ASSIGNMENT, LOCATION, STATUS;

    public static Intent of(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("delays") && !q.contains(" my ")) {
            return OPERATIONS;
        }
        if (has(q, "not moved", "not moving", "hasn't moved", "stuck", "same place")) {
            return RIDER_STILL;
        }
        if (has(q, "late", "delay", "why", "taking so long")) {
            return DELAY;
        }
        if (has(q, "when", "arrive", "eta", "how long")) {
            return ARRIVAL;
        }
        if (has(q, "assigned", "have a rider", "rider yet")) {
            return ASSIGNMENT;
        }
        return has(q, "where", "location", "track") ? LOCATION : STATUS;
    }

    private static boolean has(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
