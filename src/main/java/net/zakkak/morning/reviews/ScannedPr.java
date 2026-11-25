package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.List;

/**
 * One PR from a scan page ({@code review-scan.graphql}).
 *
 * @param paths at most the first 100 changed files
 * @param requestedUsers logins of users (not teams) whose review is requested
 */
public record ScannedPr(String id, int number, String title, String url, Instant createdAt, String author,
        int additions, int deletions, int changedFiles, List<String> labels, List<String> paths,
        List<String> requestedUsers) {

    public ScannedPr {
        labels = List.copyOf(labels);
        paths = List.copyOf(paths);
        requestedUsers = List.copyOf(requestedUsers);
    }
}
