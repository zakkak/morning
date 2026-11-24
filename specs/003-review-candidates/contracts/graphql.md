# Contract: GraphQL documents

Both are checked-in documents validated against the vendored schema (`GraphQLDocumentsTest`).
Variables only, no runtime query text (Principle III).

## `review-scan.graphql` (`Query.REVIEW_SCAN`, operation `ReviewScan`)

```graphql
# One page of open, non-draft PRs not authored by the viewer. $q is built by
# ReviewCandidatesFetcher from the validated repo only (research R1).
query ReviewScan($q: String!, $after: String) {
  viewer { login }
  search(query: $q, type: ISSUE, first: 50, after: $after) {
    issueCount
    pageInfo { hasNextPage endCursor }
    nodes {
      ... on PullRequest {
        id number title url createdAt
        author { login }
        additions deletions changedFiles
        labels(first: 30) { nodes { name } }
        files(first: 100) { nodes { path } }
        reviewRequests(first: 20) { nodes { requestedReviewer { __typename ... on User { login } } } }
      }
    }
  }
}
```

`$q` = `repo:<repo> is:pr is:open -is:draft -author:@me archived:false sort:created-asc`.

## `review-details.graphql` (`Query.REVIEW_DETAILS`, operation `ReviewDetails`)

```graphql
# Details for the matching PRs only, at most 100 IDs per request (research R1).
# $withBody is always sent (AGENTS.md: omitted non-null variables are rejected).
query ReviewDetails($ids: [ID!]!, $withBody: Boolean!) {
  nodes(ids: $ids) {
    ... on PullRequest {
      id mergeable reviewDecision headRefOid
      bodyText @include(if: $withBody)
      latestOpinionatedReviews(first: 30) { nodes { author { login } state commit { oid } } }
      commits(last: 1) { nodes { commit { statusCheckRollup { state } } } }
    }
  }
}
```
