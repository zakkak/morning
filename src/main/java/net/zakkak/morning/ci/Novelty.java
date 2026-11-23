package net.zakkak.morning.ci;

/** Whether a failed job also failed in the previous run of its group (FR-002b). */
public enum Novelty {
    NEW("new"),
    SEEN_BEFORE("seen before"),
    SEEN_BEFORE_DIFFERENT("seen before, different failure");

    private final String label;

    Novelty(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
