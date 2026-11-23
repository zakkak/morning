package net.zakkak.morning.ci;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;

/** {@link CiActions} over the REST fixtures, recording which logs were downloaded. */
final class FakeActions implements CiActions {

    final List<Long> downloads = new ArrayList<>();

    @Override
    public List<Job> jobs(long runId) {
        try {
            JsonNode root = new ObjectMapper().readTree(CiFixtures.DIR.resolve("rest/jobs-" + runId + ".json").toFile());
            List<Job> jobs = new ArrayList<>();
            for (JsonNode j : root.get("jobs")) {
                jobs.add(new Job(j.get("id").asLong(), runId, j.get("name").asText(), j.get("conclusion").asText(null),
                        j.get("html_url").asText()));
            }
            return jobs;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized JobLog log(long jobId) {
        downloads.add(jobId);
        Path f = CiFixtures.DIR.resolve("rest/logs/" + jobId + ".txt");
        if (!Files.exists(f)) {
            return JobLog.expired(jobId);
        }
        try {
            return new JobLog(jobId, Optional.of(Files.readString(f)), JobLog.LogStatus.OK);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
