package net.zakkak.morning.ci;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * References to known issues in a tracking issue's current failure streak (research R6): full
 * issue and PR URLs, {@code owner/repo#N} and {@code #N}. Comment anchors, other tracking issues,
 * and anything inside code fences or {@code <details>} (the bot's log excerpts) are ignored.
 */
public final class ReferenceExtractor {

    /** A tracking issue comment. */
    public record Comment(Instant createdAt, String body) {
    }

    /**
     * @param refs    in order of appearance, without duplicates
     * @param warning set when the streak may have started before the fetched comments
     */
    public record Result(List<IssueRef> refs, String warning) {
    }

    private static final Pattern FENCE = Pattern.compile("(?s)```.*?(```|$)");
    private static final Pattern DETAILS = Pattern.compile("(?is)<details\\b.*?(</details>|$)");
    /** One pass, so references keep their order of appearance: a full URL, {@code owner/repo#N}, or {@code #N}. */
    private static final Pattern REF = Pattern.compile(
            "https?://github\\.com/(?<uo>[A-Za-z0-9-]{1,39})/(?<ur>[A-Za-z0-9._-]{1,100})/(?:issues|pull)/(?<un>\\d{1,9})(?<anchor>[#?][^\\s)\\]>]*)?"
                    + "|(?<![\\w/.-])(?<fo>[A-Za-z0-9-]{1,39})/(?<fr>[A-Za-z0-9._-]{1,100})#(?<fn>\\d{1,9})\\b"
                    + "|(?<![\\w/&#])#(?<sn>\\d{1,9})\\b");

    private ReferenceExtractor() {
    }

    /**
     * @param comments      the fetched comments, oldest first
     * @param totalComments the issue's comment count (more than fetched means older ones exist)
     * @param reopenedAt    the latest reopen, or null if never reopened
     * @param tracking      the tracking issue itself, for {@code #N}
     * @param trackingRefs  every tracking issue of the section (never known issues)
     */
    public static Result extract(List<Comment> comments, int totalComments, Instant reopenedAt, IssueRef tracking,
            Set<IssueRef> trackingRefs) {
        Set<String> excluded = trackingRefs.stream().map(ReferenceExtractor::key).collect(Collectors.toSet());
        List<IssueRef> refs = new ArrayList<>();
        for (Comment c : comments) {
            if (reopenedAt != null && !c.createdAt().isAfter(reopenedAt)) {
                continue;
            }
            String text = DETAILS.matcher(FENCE.matcher(c.body() == null ? "" : c.body()).replaceAll(" ")).replaceAll(" ");
            Matcher m = REF.matcher(text);
            while (m.find()) {
                if (m.group("un") != null) {
                    String anchor = m.group("anchor");
                    if (anchor == null || !anchor.toLowerCase(Locale.ROOT).contains("issuecomment-")) {
                        add(refs, excluded, new IssueRef(m.group("uo") + "/" + m.group("ur"), Integer.parseInt(m.group("un"))));
                    }
                } else if (m.group("fn") != null) {
                    add(refs, excluded, new IssueRef(m.group("fo") + "/" + m.group("fr"), Integer.parseInt(m.group("fn"))));
                } else {
                    add(refs, excluded, new IssueRef(tracking.repo(), Integer.parseInt(m.group("sn"))));
                }
            }
        }
        String warning = null;
        boolean olderExist = totalComments > comments.size();
        if (olderExist && (reopenedAt == null || comments.isEmpty() || comments.get(0).createdAt().isAfter(reopenedAt))) {
            warning = "tracking issue " + tracking + ": older comments not read (streak longer than " + comments.size()
                    + " comments)";
        }
        return new Result(refs, warning);
    }

    private static void add(List<IssueRef> refs, Set<String> excluded, IssueRef ref) {
        if (!excluded.contains(key(ref)) && refs.stream().noneMatch(r -> key(r).equals(key(ref)))) {
            refs.add(ref);
        }
    }

    static String key(IssueRef r) {
        return r.toString().toLowerCase(Locale.ROOT);
    }
}
