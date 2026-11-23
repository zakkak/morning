package net.zakkak.morning.github.actions;

import java.util.Optional;

/** A job's log, or why it is not available. */
public record JobLog(long jobId, Optional<String> text, LogStatus status) {

    public enum LogStatus {
        OK,
        /** 410 Gone or 404: past GitHub's retention. */
        EXPIRED
    }

    public static JobLog expired(long jobId) {
        return new JobLog(jobId, Optional.empty(), LogStatus.EXPIRED);
    }
}
