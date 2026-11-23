package net.zakkak.morning.ci;

/** An issue or PR reference. {@link #toString()} is {@code owner/repo#N}. */
public record IssueRef(String repo, int number) implements Comparable<IssueRef> {

    public String url() {
        return "https://github.com/" + repo + "/issues/" + number;
    }

    public String owner() {
        return repo.substring(0, repo.indexOf('/'));
    }

    public String name() {
        return repo.substring(repo.indexOf('/') + 1);
    }

    @Override
    public String toString() {
        return repo + "#" + number;
    }

    @Override
    public int compareTo(IssueRef o) {
        int c = repo.compareToIgnoreCase(o.repo);
        return c != 0 ? c : Integer.compare(number, o.number);
    }
}
