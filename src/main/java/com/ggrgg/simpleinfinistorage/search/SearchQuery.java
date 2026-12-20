package com.ggrgg.simpleinfinistorage.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared AE-style search expression: whitespace is AND, {@code |} is OR and a leading {@code !}
 * negates the following term. Terms are display name, {@code @mod}, {@code #tag}, {@code *item id}
 * or {@code $tooltip}. The terminal evaluates every kind; persistent output rules additionally
 * call {@link #requireAutomationSafe()} because localized/client-only text cannot drive the server.
 */
public final class SearchQuery {
    public static final int MAX_LENGTH = 512;
    public static final int MAX_TERMS = 64;

    public enum Kind {
        TEXT,
        MOD,
        TAG,
        ITEM_ID,
        TOOLTIP
    }

    public record Term(Kind kind, String text, boolean negated) {
    }

    /** Facts are only requested for operators the expression actually uses. */
    public interface Facts {
        String itemId();

        String displayName();

        String modId();

        String modName();

        String tooltipText();

        boolean hasTagMatching(String lowerTerm);
    }

    private final String raw;
    private final List<List<Term>> clauses;
    private final boolean usesText;
    private final boolean usesTooltip;

    private SearchQuery(String raw, List<List<Term>> clauses, boolean usesText, boolean usesTooltip) {
        this.raw = raw;
        this.clauses = clauses;
        this.usesText = usesText;
        this.usesTooltip = usesTooltip;
    }

    public static SearchQuery empty() {
        return new SearchQuery("", List.of(), false, false);
    }

    public static SearchQuery parse(String input) {
        String raw = input == null ? "" : input.trim();
        if (raw.isEmpty()) {
            return empty();
        }
        if (raw.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("search is longer than " + MAX_LENGTH + " characters");
        }
        String lowered = raw.toLowerCase(Locale.ROOT);
        String[] alternatives = lowered.split("\\|", -1);
        List<List<Term>> clauses = new ArrayList<>(alternatives.length);
        int totalTerms = 0;
        boolean usesText = false;
        boolean usesTooltip = false;
        for (String alternative : alternatives) {
            if (alternative.isBlank()) {
                throw new IllegalArgumentException("empty alternative around |");
            }
            List<Term> terms = new ArrayList<>();
            for (String word : alternative.trim().split("\\s+")) {
                if (++totalTerms > MAX_TERMS) {
                    throw new IllegalArgumentException("search has more than " + MAX_TERMS + " terms");
                }
                boolean negated = false;
                while (word.startsWith("!")) {
                    negated = !negated;
                    word = word.substring(1);
                }
                if (word.isEmpty()) {
                    throw new IllegalArgumentException("! must be followed by a search term");
                }
                Kind kind;
                String text;
                char first = word.charAt(0);
                switch (first) {
                    case '@' -> {
                        kind = Kind.MOD;
                        text = word.substring(1);
                    }
                    case '#' -> {
                        kind = Kind.TAG;
                        text = word.substring(1);
                    }
                    case '*' -> {
                        kind = Kind.ITEM_ID;
                        text = word.substring(1);
                    }
                    case '$' -> {
                        kind = Kind.TOOLTIP;
                        text = word.substring(1);
                    }
                    default -> {
                        kind = Kind.TEXT;
                        text = word;
                    }
                }
                // A bare * is the explicit "all items" wildcard. Every other prefix needs a body.
                if (text.isEmpty() && !(kind == Kind.ITEM_ID && word.equals("*"))) {
                    throw new IllegalArgumentException("missing text after search operator");
                }
                if (kind == Kind.TEXT) {
                    usesText = true;
                } else if (kind == Kind.TOOLTIP) {
                    usesTooltip = true;
                }
                terms.add(new Term(kind, text, negated));
            }
            clauses.add(List.copyOf(terms));
        }
        return new SearchQuery(raw, List.copyOf(clauses), usesText, usesTooltip);
    }

    /** Output automation only accepts facts that are identical on a dedicated server. */
    public static SearchQuery parseForOutput(String input) {
        SearchQuery query = parse(input);
        query.requireAutomationSafe();
        return query;
    }

    public void requireAutomationSafe() {
        if (usesText || usesTooltip) {
            throw new IllegalArgumentException("display names and $tooltip are terminal-only search terms");
        }
    }

    public boolean isEmpty() {
        return clauses.isEmpty();
    }

    public String raw() {
        return raw;
    }

    public boolean uses(Kind kind) {
        for (List<Term> clause : clauses) {
            for (Term term : clause) {
                if (term.kind() == kind) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Empty is the neutral search view (show everything); output handles empty separately. */
    public boolean matches(Facts facts) {
        if (clauses.isEmpty()) {
            return true;
        }
        for (List<Term> clause : clauses) {
            boolean all = true;
            for (Term term : clause) {
                if (matchesTerm(term, facts) == term.negated()) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesTerm(Term term, Facts facts) {
        return switch (term.kind()) {
            case TEXT -> normalize(facts.displayName()).contains(term.text());
            case MOD -> normalize(facts.modId()).contains(term.text())
                    || normalize(facts.modName()).contains(term.text());
            case TAG -> facts.hasTagMatching(term.text());
            case ITEM_ID -> normalize(facts.itemId()).contains(term.text());
            case TOOLTIP -> facts.tooltipText().contains(term.text());
        };
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
