#!/usr/bin/env bash
# shellcheck disable=SC2016  # GraphQL `$count` and jq `$root`/`$me`/`$pr` variables are intentionally single-quoted to skip shell expansion.
set -euo pipefail

# Fetches the current GitHub user's recent inline PR review comments.
#
# Inline comments are the high-signal source for review voice (substantive,
# code-attached). Review-level bodies (e.g. "LGTM", "Re-request review") are
# dropped entirely — they're verdict stamps, not voice samples.
#
# Uses the GitHub search API (commenter:@me) so private-repo activity is
# included (contributionsCollection misses Faire's private repos).
#
# Output: JSON array of inline comments, each shaped as:
#   {
#     "pr": "owner/repo#number",
#     "review_url": "https://...",
#     "path": "path/to/file.kt",
#     "body": "the comment text"
#   }
# Reviews with no inline comments are dropped.
#
# Usage:
#   fetch-review-samples.sh [pr_count]
#     pr_count   Number of recent PRs to scan (default: 15)

PR_COUNT="${1:-15}"

gh api graphql -F count="${PR_COUNT}" -f query='
query($count: Int!) {
  viewer { login }
  search(query: "commenter:@me type:pr sort:updated-desc", type: ISSUE, first: $count) {
    nodes {
      ... on PullRequest {
        number
        url
        repository { nameWithOwner }
        reviews(first: 20) {
          nodes {
            author { login }
            url
            comments(first: 15) {
              nodes { author { login } body path }
            }
          }
        }
      }
    }
  }
}' --jq '
  .data as $root |
  $root.viewer.login as $me |
  [
    $root.search.nodes[] as $pr
    | $pr.reviews.nodes[]
    | select(.author.login == $me)
    | .url as $review_url
    | .comments.nodes[]
    | select(.author.login == $me)
    | select((.body | length) > 0)
    | {
        pr: ($pr.repository.nameWithOwner + "#" + ($pr.number | tostring)),
        review_url: $review_url,
        path: .path,
        body: .body
      }
  ]
'
