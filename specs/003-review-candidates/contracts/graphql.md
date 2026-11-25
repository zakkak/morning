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

The checked-in document (`src/main/resources/graphql/review-details.graphql`) is the contract.
It is called once with `$explain: false` for every matching PR (at most 100 IDs per request), and,
with `--explain` and the LLM in use, once more with `$explain: true` for the top `explain-top`
rows (research R10). Always: `mergeable`, `reviewDecision`, `updatedAt`, `headRefOid`,
`latestOpinionatedReviews`, `reviews(last: 20)` and `comments(last: 30)` (authors and times), the
head commit's `committedDate` and rollup state. With `$explain`: `bodyText`, comment texts, and the
head commit's check contexts.
