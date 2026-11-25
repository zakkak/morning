package net.zakkak.morning.reviews;

/**
 * A relevant PR waiting on its author: my latest review or comment is newer than its head commit
 * (research R10).
 *
 * @param reason {@code you requested changes}, {@code you approved} or {@code you commented}
 */
public record Blocked(int number, String title, String url, String reason) {
}
