package net.zakkak.morning.reviews;

import java.util.Locale;

import net.zakkak.morning.prs.RollupState;

/** The head commit's checks, as shown in the CI column (research R6). */
public enum CiState {
    GREEN, FAILING, PENDING, NONE;

    public static CiState of(RollupState rollup) {
        if (rollup == null) {
            return NONE;
        }
        return switch (rollup) {
            case SUCCESS -> GREEN;
            case FAILURE, ERROR -> FAILING;
            case PENDING, EXPECTED -> PENDING;
        };
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
