package net.zakkak.morning.reviews;

import java.time.Instant;

/**
 * A review or a comment on a PR (research R10): who, when, and (with {@code --explain} only) the
 * text of a comment.
 */
public record Activity(String author, Kind kind, Instant at, String text) {

    public enum Kind {
        REVIEW, COMMENT
    }
}
