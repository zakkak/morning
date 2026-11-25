package net.zakkak.morning.reviews;

/** One non-zero contribution to a score, for example ("ci-green", 2.0). */
public record ScoreTerm(String weight, double value) {
}
