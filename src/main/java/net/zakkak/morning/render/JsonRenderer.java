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
import net.zakkak.morning.prs.Relatedness;
import net.zakkak.morning.reviews.Candidate;
import net.zakkak.morning.reviews.Reason;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.summary.Item;
import net.zakkak.morning.summary.Ranked;
import net.zakkak.morning.summary.Source;
import net.zakkak.morning.summary.SummaryReport;

/** {@code --format json}: schema {@code morning.my-prs/1} (contracts/output-json.md). */
public final class JsonRenderer {

    public static final String SCHEMA = "morning.my-prs/1";
    public static final String CI_SCHEMA = "morning.ci-status/1";
    public static final String REVIEWS_SCHEMA = "morning.review-candidates/1";
    public static final String SUMMARY_SCHEMA = "morning.summary/1";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private JsonRenderer() {
    }

    public static String render(MyPrsReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", SCHEMA);
        root.put("section", report.section());
        root.put("generatedAt", report.generatedAt().toString());
        Map<CheckFailure, Integer> refs = MyPrsView.refs(report);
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
                m.put("verdict", verdict(f, refs.get(f)));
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
        root.put("llm", report.llm() == null ? null : llm(report.llm()));
        return write(root);
    }

    /** US2 (contracts/output-json.md): the state, and the verdict only when analysed. */
    private static Map<String, Object> verdict(CheckFailure f, Integer ref) {
        Map<String, Object> v = new LinkedHashMap<>();
        Relatedness r = f.verdict();
        v.put("state", r.state().name());
        if (r.analysed()) {
            v.put("source", r.source() == null ? null : r.source().name());
            v.put("related", r.related().name());
            v.put("confidence", r.confidence().name());
            v.put("reason", r.reason());
            v.put("signature", f.signature() == null ? null : f.signature().hash());
            v.put("ref", ref);
        }
        return v;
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
        root.put("llm", llm(report.llm()));
        root.put("apiRequests", Map.of("rest", report.restRequests(), "graphql", report.graphqlRequests()));
        root.put("warnings", report.warnings());
        return write(root);
    }

    private static Map<String, Object> llm(LlmUsage u) {
        Map<String, Object> llm = new LinkedHashMap<>();
        llm.put("calls", u.calls());
        llm.put("cachedHits", u.cachedHits());
        llm.put("skippedBudget", u.skippedBudget());
        llm.put("inputTokens", u.inputTokens());
        llm.put("outputTokens", u.outputTokens());
        llm.put("error", u.error() == null ? null : Map.of("kind", u.error().kind().name(), "detail", u.error().detail()));
        return llm;
    }

    /** Schema {@code morning.review-candidates/1} (specs/003-review-candidates/contracts/output-json.md). */
    public static String render(ReviewCandidatesReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", REVIEWS_SCHEMA);
        root.put("section", report.section());
        root.put("repo", report.repo());
        root.put("generatedAt", report.generatedAt().toString());
        root.put("scanned", report.scanned());
        List<Object> candidates = new ArrayList<>();
        for (Candidate c : report.candidates()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", c.pr().number());
            m.put("title", c.pr().title());
            m.put("url", c.pr().url());
            m.put("author", c.pr().author());
            m.put("createdAt", c.pr().createdAt().toString());
            List<Object> reasons = new ArrayList<>();
            for (Reason r : c.reasons()) {
                Map<String, Object> rm = new LinkedHashMap<>();
                rm.put("kind", r.kind().name());
                rm.put("detail", r.detail());
                reasons.add(rm);
            }
            m.put("reasons", reasons);
            m.put("matchingPaths", c.matchingPaths());
            Map<String, Object> size = new LinkedHashMap<>();
            size.put("additions", c.pr().additions());
            size.put("deletions", c.pr().deletions());
            size.put("files", c.pr().changedFiles());
            size.put("tooBig", c.tooBig());
            m.put("size", size);
            m.put("ci", c.ci().name());
            m.put("mergeable", c.details().mergeable().name());
            m.put("reviewDecision", c.details().reviewDecision() == null ? null : c.details().reviewDecision().name());
            m.put("approvals", c.approvals());
            m.put("why", c.why());
            m.put("score", c.score());
            m.put("terms", c.terms().stream().map(t -> {
                Map<String, Object> tm = new LinkedHashMap<>();
                tm.put("weight", t.weight());
                tm.put("value", t.value());
                return tm;
            }).toList());
            if (c.hint() == null) {
                m.put("hint", null);
            } else {
                Map<String, Object> h = new LinkedHashMap<>();
                h.put("state", c.hint().state().name());
                h.put("source", "llm");
                h.put("text", c.hint().text());
                h.put("confidence", c.hint().confidence());
                m.put("hint", h);
            }
            candidates.add(m);
        }
        root.put("candidates", candidates);
        root.put("hiddenReviewed", report.blocked().size());
        root.put("blocked", report.blocked().stream().map(b -> {
            Map<String, Object> bm = new LinkedHashMap<>();
            bm.put("number", b.number());
            bm.put("title", b.title());
            bm.put("url", b.url());
            bm.put("reason", b.reason());
            return bm;
        }).toList());
        root.put("llm", report.llm() == null ? null : llm(report.llm()));
        root.put("apiRequests", Map.of("graphql", report.graphqlRequests()));
        root.put("warnings", report.warnings());
        return write(root);
    }

    /** Schema {@code morning.summary/1} (specs/004-daily-summary/contracts/output-json.md). */
    public static String render(SummaryReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", SUMMARY_SCHEMA);
        root.put("section", report.section());
        root.put("generatedAt", report.generatedAt().toString());
        List<Object> sources = new ArrayList<>();
        for (Source s : report.sources()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("section", s.section());
            m.put("type", s.type());
            m.put("savedAt", s.savedAt() == null ? null : s.savedAt().toString());
            m.put("lastError", s.lastError() == null ? null
                    : Map.of("at", s.lastError().at().toString(), "message", s.lastError().message()));
            sources.add(m);
        }
        root.put("sources", sources);
        List<Object> items = new ArrayList<>();
        for (Item i : report.items()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", i.id());
            m.put("category", i.category().name());
            m.put("section", i.section());
            m.put("ref", i.ref());
            m.put("url", i.url());
            m.put("title", i.title());
            m.put("state", i.state());
            m.put("reason", i.reason());
            items.add(m);
        }
        root.put("items", items);
        root.put("moreReviews", report.moreReviews());
        List<Object> ranked = new ArrayList<>();
        for (Ranked r : report.ranked()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.item().id());
            m.put("why", r.why());
            m.put("source", "llm");
            ranked.add(m);
        }
        root.put("ranked", ranked);
        root.put("unranked", report.unranked().stream().map(Item::id).toList());
        root.put("llmState", report.llmState());
        root.put("llm", report.llm() == null ? null : llm(report.llm()));
        Map<String, Object> total = new LinkedHashMap<>();
        total.put("calls", report.runTotal().calls());
        total.put("cachedHits", report.runTotal().cachedHits());
        total.put("inputTokens", report.runTotal().inputTokens());
        total.put("outputTokens", report.runTotal().outputTokens());
        root.put("runTotal", total);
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
