package net.zakkak.morning.reviews;

import java.util.List;

/**
 * The scanned PRs of one section.
 *
 * @param total the search's {@code issueCount}, which can exceed what was scanned (at most 1,000)
 */
public record Scan(String viewer, int total, List<ScannedPr> prs) {

    public Scan {
        prs = List.copyOf(prs);
    }
}
