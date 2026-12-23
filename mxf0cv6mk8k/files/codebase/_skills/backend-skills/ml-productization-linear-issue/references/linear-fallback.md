# Linear tool fallback

Use this reference only when the normal Linear MCP calls are unavailable.

## Resolution order

1. Discover another Linear MCP server exposing `get_user`, `list_issues`, and
   `save_issue` with link attachments.
2. If `LINEAR_API_KEY` is available, use Linear GraphQL.
3. Otherwise, draft the issue title/description and proposed PR edit. Tell the
   user what is unavailable; do not create a placeholder identifier.

## GraphQL

Send requests to `https://api.linear.app/graphql` with:

```bash
-H "Authorization: $LINEAR_API_KEY" \
-H "Content-Type: application/json"
```

Search the confirmed team, including completed issues:

```graphql
query Search($term: String!, $team: String!) {
  searchIssues(term: $term, first: 20, filter: { team: { key: { eq: $team } } }) {
    nodes {
      id
      identifier
      title
      url
      state {
        name
        type
      }
      team {
        key
      }
    }
  }
}
```

Post-filter the fuzzy results locally. Keep titles containing
`ML Productization` and the normalized model name; normalize by lowercasing and
replacing each run of hyphens, underscores, or whitespace with one space.

Create only after confirmation:

```graphql
mutation CreateIssue($input: IssueCreateInput!) {
  issueCreate(input: $input) {
    success
    issue {
      id
      identifier
      url
    }
  }
}
```

Resolve the team UUID from the confirmed team key before creating:

```graphql
query TeamByKey($key: String!) {
  teams(filter: { key: { eq: $key } }) {
    nodes {
      id
      key
    }
  }
}
```

Pass that UUID as `teamId` together with `title` and `description` in `input`.

Attach the PR when the integration has not linked it:

```graphql
mutation AttachPR($input: AttachmentCreateInput!) {
  attachmentCreate(input: $input) {
    success
    attachment {
      id
      url
    }
  }
}
```

Pass the created issue UUID, PR URL, and a short title in `input`. If the
workspace schema does not support `attachmentCreate`, append the PR URL to the
issue description and report the fallback.
