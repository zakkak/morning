package net.zakkak.morning.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.ci.GroupSummary;
import net.zakkak.morning.ci.JobFailure;
import net.zakkak.morning.ci.KnownIssue;
import net.zakkak.morning.ci.LinkedPr;
import net.zakkak.morning.ci.RootCause;
import net.zakkak.morning.ci.RunGroup;
import net.zakkak.morning.ci.TrackedIssue;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.WorkflowRun;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.prs.CheckFailure;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.prs.Outcome;
import net.zakkak.morning.prs.PullRequestNode;
import net.zakkak.morning.prs.PullRequestStatus;

/** {@code --format json}: schema {@code morning.my-prs/1} (contracts/output-json.md). */
public final class JsonRenderer {

    public static final String SCHEMA = "morning.my-prs/1";
    public static final String CI_SCHEMA = "morning.ci-status/1";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private JsonRenderer() {
    }

    public static String render(MyPrsReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", SCHEMA);
        root.put("section", report.section());
        root.put("generatedAt", report.generatedAt().toString());
        List<Object> prs = new ArrayList<>();
        for (PullRequestStatus s : report.prs()) {
            PullRequestNode pr = s.pr();
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("repo", pr.repo());
            p.put("number", pr.number());
            p.put("title", pr.title());
            p.put("url", pr.url());
            p.put("draft", pr.isDraft());
            p.put("group", s.group().name());
            p.put("reviewDecision", pr.reviewDecision() == null ? null : pr.reviewDecision().name());
            p.put("mergeable", pr.mergeable().name());
            p.put("ci", pr.rollupState() == null ? null : pr.rollupState().name());
            List<Object> failures = new ArrayList<>();
            for (CheckFailure f : s.failures()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("check", f.check().name());
                m.put("url", f.check().url());
                m.put("class", f.failureClass().name());
                m.put("evidence", f.evidence());
                failures.add(m);
            }
            p.put("failures", failures);
            p.put("cancelled", pr.checks().stream().filter(c -> c.outcome() == Outcome.CANCELLED)
                    .map(c -> c.name()).toList());
            p.put("actions", s.actions().stream().map(Enum::name).toList());
            p.put("updatedAt", pr.updatedAt().toString());
            prs.add(p);
        }
        root.put("prs", prs);
        root.put("apiRequests", report.apiRequests());
        root.put("warnings", report.warnings());
        return write(root);
    }

    /** Schema {@code morning.ci-status/1} (specs/002-ci-status/contracts/output-json.md). No excerpts, no logs. */
    public static String render(CiStatusReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", CI_SCHEMA);
        root.put("section", report.section());
        root.put("repo", report.repo());
        root.put("generatedAt", report.generatedAt().toString());
        root.put("window", Map.of("from", report.from().toString(), "to", report.to().toString()));
        List<Object> groups = new ArrayList<>();
        for (RunGroup g : report.groups()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("workflow", g.workflowName());
            m.put("workflowPath", g.latest().workflowPath());
            m.put("branch", g.key().branch());
            m.put("event", g.latest().event());
            m.put("run", run(g.latest(), true));
            if (g.previous() != null) {
                m.put("previousRun", run(g.previous(), false));
            }
            List<Object> failures = new ArrayList<>();
            for (JobFailure f : g.failed()) {
                Map<String, Object> fm = new LinkedHashMap<>();
                List<Object> jobs = new ArrayList<>();
                for (Job j : f.jobs()) {
                    Map<String, Object> jm = new LinkedHashMap<>();
                    jm.put("id", j.id());
                    jm.put("name", j.name());
                    jm.put("url", j.url());
                    jobs.add(jm);
                }
                fm.put("jobs", jobs);
                fm.put("novelty", f.novelty().name());
                f.signature().ifPresent(s -> fm.put("signature", s.hash()));
                fm.put("tracked", f.tracked().stream().map(JsonRenderer::tracked).toList());
                fm.put("rootCause", rootCause(f.rootCause()));
                failures.add(fm);
            }
            m.put("failures", failures);
            m.put("cancelledJobs", g.cancelledJobs());
            groups.add(m);
        }
        root.put("groups", groups);
        root.put("green", report.green().stream().map(g -> summary(g, false)).toList());
        root.put("cancelled", report.cancelled().stream().map(g -> summary(g, true)).toList());
        LlmUsage u = report.llm();
        Map<String, Object> llm = new LinkedHashMap<>();
        llm.put("calls", u.calls());
        llm.put("cachedHits", u.cachedHits());
        llm.put("skippedBudget", u.skippedBudget());
        llm.put("inputTokens", u.inputTokens());
        llm.put("outputTokens", u.outputTokens());
        llm.put("error", u.error() == null ? null : Map.of("kind", u.error().kind().name(), "detail", u.error().detail()));
        root.put("llm", llm);
        root.put("apiRequests", Map.of("rest", report.restRequests(), "graphql", report.graphqlRequests()));
        root.put("warnings", report.warnings());
        return write(root);
    }

    private static Map<String, Object> run(WorkflowRun r, boolean attempt) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id());
        m.put("number", r.number());
        m.put("url", r.url());
        if (attempt) {
            m.put("attempt", r.attempt());
        }
        return m;
    }

    private static Map<String, Object> tracked(TrackedIssue t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issue", Map.of("ref", t.ref().toString(), "url", t.ref().url()));
        List<Object> known = new ArrayList<>();
        for (KnownIssue k : t.knownIssues()) {
            Map<String, Object> km = new LinkedHashMap<>();
            km.put("ref", k.ref().toString());
            km.put("url", k.url());
            km.put("title", k.title());
            km.put("kind", k.kind());
            km.put("status", k.status().name());
            List<Object> prs = new ArrayList<>();
            for (LinkedPr p : k.linkedPrs()) {
                prs.add(Map.of("ref", p.ref().toString(), "state", p.state(), "closes", p.closes()));
            }
            km.put("linkedPrs", prs);
            known.add(km);
        }
        m.put("knownIssues", known);
        return m;
    }

    private static Map<String, Object> rootCause(RootCause r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("state", r.state().name());
        if (r.state() == RootCause.State.ANALYSED) {
            m.put("source", r.source() == null ? null : r.source().name());
            m.put("matchedIssue", r.matchedIssue());
            m.put("text", r.text());
            m.put("confidence", r.confidence());
        }
        return m;
    }

    private static Map<String, Object> summary(GroupSummary g, boolean withCancelled) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("workflow", g.workflowName());
        m.put("branch", g.branch());
        m.put("runUrl", g.runUrl());
        if (withCancelled) {
            m.put("cancelledJobs", g.cancelledJobs());
        }
        return m;
    }

    private static String write(Object root) {
        try {
            return JSON.writeValueAsString(root) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
