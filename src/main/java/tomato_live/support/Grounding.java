package tomato_live.support;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A last check on model text. It catches wrong statuses, invented numbers and false delivery
 * claims; it cannot prove every sentence true.
 */
public final class Grounding {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern DELIVERED_CLAIM =
            Pattern.compile("(?i)\\b(has been|was|is|been) delivered\\b");
    private static final String[] STATUSES =
            {"PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED"};

    private Grounding() {}

    /** status is null for questions that are not about one order. */
    public static boolean isGrounded(String reply, String status, String toolResults) {
        if (reply == null || reply.isBlank()) {
            return false;
        }
        if (status != null) {
            for (String other : STATUSES) {
                if (!other.equals(status) && Pattern.compile("\\b" + other + "\\b").matcher(reply).find()) {
                    return false;
                }
            }
            if (!status.equals("DELIVERED") && DELIVERED_CLAIM.matcher(reply).find()
                    && !reply.toLowerCase().contains("not been delivered")) {
                return false;
            }
        }
        Set<String> known = numbers(toolResults);
        return known.containsAll(numbers(reply));
    }

    private static Set<String> numbers(String text) {
        Set<String> found = new HashSet<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            found.add(m.group());
        }
        return found;
    }
}
