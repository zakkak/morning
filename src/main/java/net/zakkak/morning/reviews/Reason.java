package net.zakkak.morning.reviews;

/**
 * Why a PR is listed.
 *
 * @param detail the label, glob or keyword; null for {@code REVIEW_REQUESTED} and {@code RE_REVIEW}
 */
public record Reason(Kind kind, String detail) {

    public enum Kind {
        REVIEW_REQUESTED, RE_REVIEW, LABEL, PATH, KEYWORD
    }

    public static final Reason REVIEW_REQUESTED = new Reason(Kind.REVIEW_REQUESTED, null);
    public static final Reason RE_REVIEW = new Reason(Kind.RE_REVIEW, null);

    /** The text shown in the Why column (contracts/cli.md). */
    public String label() {
        return switch (kind) {
            case REVIEW_REQUESTED -> "review requested";
            case RE_REVIEW -> "re-review";
            case LABEL -> "label: " + detail;
            case PATH -> detail;
            case KEYWORD -> "keyword: " + detail;
        };
    }
}
