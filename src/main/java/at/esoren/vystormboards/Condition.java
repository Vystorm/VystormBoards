package at.esoren.vystormboards;

import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code if:} of a board element (1.25): the element shows only while the condition holds for the viewer, so one
 * board shows different content to different players.
 * <ul>
 *   <li>{@code "%vault_eco_balance% >= 1000"}, {@code "{online} < 5"}: both sides are numbers after the placeholders are
 *       filled in: compared as numbers ({@code > >= < <= == = !=}).</li>
 *   <li>{@code "{world} == world_nether"}, {@code "%luckperms_primary_group_name% != default"}: text, compared without
 *       case ({@code == = !=}); {@code contains} looks for the right side in the left one.</li>
 *   <li>{@code "%some_flag%"} alone: shows unless it is empty, {@code false}, {@code no}, {@code 0} or still an unfilled
 *       placeholder; {@code "!%some_flag%"} is the opposite.</li>
 * </ul>
 * A placeholder that cannot be filled in stays as written, so a comparison with it is simply false; nothing throws.
 */
final class Condition {
    private static final Pattern COMPARISON = Pattern.compile("^(.*?)\\s*(>=|<=|!=|==|=|>|<|\\scontains\\s)\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("^[-+]?(\\d{1,3}(,\\d{3})+|\\d+)?(\\.\\d+)?$");

    private Condition() {}

    static boolean holds(String condition, UnaryOperator<String> placeholders) {
        if (condition == null || condition.isBlank()) return true;
        String raw = condition.trim();
        Matcher m = COMPARISON.matcher(raw);
        if (!m.matches() || m.group(1).isBlank()) {
            boolean negate = raw.startsWith("!");
            String value = fill(negate ? raw.substring(1) : raw, placeholders);
            return truthy(value) != negate;
        }
        String left = fill(m.group(1), placeholders), right = fill(m.group(3), placeholders);
        String op = m.group(2).trim().toLowerCase(Locale.ROOT);
        if (op.equals("contains")) return left.toLowerCase(Locale.ROOT).contains(right.toLowerCase(Locale.ROOT));
        Double a = number(left), b = number(right);
        if (a != null && b != null) {
            int c = Double.compare(a, b);
            return switch (op) {
                case ">" -> c > 0;
                case ">=" -> c >= 0;
                case "<" -> c < 0;
                case "<=" -> c <= 0;
                case "!=" -> c != 0;
                default -> c == 0;
            };
        }
        return switch (op) {
            case "==", "=" -> left.equalsIgnoreCase(right);
            case "!=" -> !left.equalsIgnoreCase(right);
            default -> false; // < and > need numbers
        };
    }

    private static String fill(String text, UnaryOperator<String> placeholders) {
        String value;
        try { value = placeholders.apply(text.trim()); } catch (RuntimeException broken) { value = text.trim(); }
        value = value == null ? "" : value.trim();
        if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"") || value.startsWith("'") && value.endsWith("'")))
            value = value.substring(1, value.length() - 1);
        return value;
    }

    private static boolean truthy(String value) {
        if (value.isEmpty() || value.matches("^%[^%\\s]+%$") || value.matches("^\\{[^}\\s]+}$")) return false;
        String v = value.toLowerCase(Locale.ROOT);
        return !(v.equals("false") || v.equals("no") || v.equals("0") || v.equals("0.0") || v.equals("off"));
    }

    /** A plain number ("1,234.5", "-3", "42%"), or null. */
    static Double number(String text) {
        String t = text.trim();
        if (t.endsWith("%")) t = t.substring(0, t.length() - 1).trim();
        if (t.isEmpty() || !NUMBER.matcher(t).matches() || t.equals("+") || t.equals("-")) return null;
        try { return Double.parseDouble(t.replace(",", "")); } catch (NumberFormatException no) { return null; }
    }
}
