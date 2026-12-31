package dev.yiftach.donutprofit;

import java.text.Normalizer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a server message into a money change: positive = earned, negative = spent. */
public final class Money {
    private Money() {}

    private static final String AMT = "\\s*\\$?\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbBtT](?![A-Za-z]))?";
    private static final String NAME = "\\.?[A-Za-z0-9_]{1,20}";

    private record Rule(Pattern pattern, int sign) {}

    private static Rule rule(String regex, int sign) {
        return new Rule(Pattern.compile(regex, Pattern.CASE_INSENSITIVE), sign);
    }

    // Every rule must match from the start of the line, so chat typed by players ("Bob: ...") is ignored.
    private static final List<Rule> RULES = List.of(
        // /sell shows just the amount, e.g. "$360"
        rule("^\\$\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbBtT])?$", 1),
        rule("^" + NAME + " paid you" + AMT, 1),
        rule("^you paid " + NAME + AMT, -1),
        rule("^you (?:bought|purchased) .{1,60}? for" + AMT, -1),
        rule("^you sold .{1,60}? for" + AMT, 1),
        rule("^your .{1,60}? sold for" + AMT, 1),
        rule("^" + NAME + " bought your .{1,60}? for" + AMT, 1),
        rule("^you delivered .{1,60}? and received" + AMT, 1),
        rule("^\\+\\s*\\$\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbBtT](?![A-Za-z]))?", 1),
        rule("^-\\s*\\$\\s*(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbBtT](?![A-Za-z]))?", -1)
    );

    public static String clean(String s) {
        return Normalizer.normalize(s.replaceAll("§.", ""), Normalizer.Form.NFKC).strip();
    }

    private static final Pattern ANY_AMOUNT = Pattern.compile("\\$" + AMT.replace("\\s*\\$?", ""));
    private static final Pattern NOT_A_SALE =
        Pattern.compile("[:\u00BB>]|\\b(paid|pay|bought|balance|bal|price|worth)\\b", Pattern.CASE_INSENSITIVE);

    /** Used only right after /sell: any "$amount" that is not chat, a payment, a purchase or a balance. */
    public static OptionalDouble sale(String message) {
        String text = clean(message);
        Matcher m = ANY_AMOUNT.matcher(text);
        if (NOT_A_SALE.matcher(text).find() || !m.find()) return OptionalDouble.empty();
        return parse("+$" + m.group(1) + (m.group(2) == null ? "" : m.group(2)));
    }

    public static OptionalDouble parse(String message) {
        String text = clean(message);
        for (Rule r : RULES) {
            Matcher m = r.pattern.matcher(text);
            if (!m.find()) continue;
            double v = Double.parseDouble(m.group(1).replace(",", ""));
            if (m.group(2) != null) {
                v *= switch (Character.toLowerCase(m.group(2).charAt(0))) {
                    case 'k' -> 1e3;
                    case 'm' -> 1e6;
                    case 'b' -> 1e9;
                    default -> 1e12;
                };
            }
            return OptionalDouble.of(v * r.sign);
        }
        return OptionalDouble.empty();
    }
}
