package net.zakkak.morning.reviews;

/** One entry of {@code latestOpinionatedReviews}: a reviewer's latest approval or change request. */
public record OpinionatedReview(String author, ReviewState state, String commitOid) {
}
