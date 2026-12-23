# Suggested DRI selection

How to pick the suggested DRI for an insight: one **mobile engineer** who should own the follow-up.
Step 9 renders the result as plain text, `dri: <ldap>`. The procedure is self-contained so that any
step that files or proposes a ticket (for example a later Linear dry-run filer) can call it and get
the same answer the digest shows.

The digest only **suggests** a DRI. It never assigns, tags, DMs, or notifies anyone. See "Rendering"
below.

## Contract

**Input:** one insight (a Notion row, or a rendered row in dry-run) with its `Surface`, `Platform`,
`Scope`, `Route to`, `Linked ticket`, `App versions`, and whatever source links and corroboration the
run already gathered for it: incident channel, PR, XP or setting name, related Slack thread, Linear
or Jira issue.

**Output:** exactly one record per insight.

| Field          | Value                                                                               |
| -------------- | ----------------------------------------------------------------------------------- |
| `ldap`         | the engineer's Faire email local part, e.g. `jane.doe` for `jane.doe@faire.com`     |
| `platform`     | `iOS` / `Android`, whichever platform the evidence points to                        |
| `signal`       | which tier below produced the pick (`change author`, `incident`, `ticket`, ...)     |
| `evidence`     | the link that justifies the pick: the PR, incident channel, thread or rotation post |
| `mobile_proof` | what shows the person is a mobile engineer (see Eligibility)                        |

Every insight gets a DRI. If no tier above the fallbacks produces an eligible engineer, a fallback
does. That's the intended result, not a failure.

## Eligibility: mobile engineers only

The DRI is **always** an iOS, Android, or mobile-platform engineer, including for Platform/policy
items owned by other pods. For those, the DRI is the mobile counterpart who works with the owning pod.
Never a PM, designer, CX, data or QA person, and never a web, frontend, or backend engineer from
another pod, even when that person wrote the change or owns the incident.

The only exception is the tier 7 last resort below. A candidate is eligible only when at least one
of these holds. Record which one in `mobile_proof`:

1. **On a mobile on-call rotation.** They appear in a recent iOS or Android Rotation Bot post: the
   current on-call or an `Upcoming turns` email in `#ios` (`CMS4H3QNP`) or `#android`
   (`C026WNYBX8U`). The source of truth is the `iOS On-call` / `Android On-call` entries in
   `Faire/frontend` `packages/autobots/autobots-settings-fsl/pr-bot-config/rotations.yml`; read
   it there when the repo is reachable.
2. **Regularly authors native app code.** They authored at least three merged PRs in `Faire/ios`
   or `Faire/android` in the last 6 months. Reviews don't count, and neither does a one-off PR:
   auto-requested reviewers and backend engineers making a single cross-repo change would
   otherwise pass.
3. **Their Slack profile title or team names iOS, Android, or mobile**, and they're an engineer
   (`Engineer`, `Senior Engineer`, `Staff Engineer`, ...). Search profiles with
   `slack_search_users` (keywords `iOS` or `Android`) or read one with `slack_read_user_profile`.

A job title of `Engineer` on its own isn't enough. Neither is posting in a mobile channel: PMs and
backend engineers post there too. If a candidate fails every check, **skip them and go to the next
tier**. Don't stretch the evidence to keep them.

## Tiers, highest first

Take the first tier that yields an eligible engineer. Within a tier, prefer the person nearest the
fix: whoever is fixing it beats whoever caused it, and that beats whoever discussed it.

1. **Change author.** If a PR, commit, XP, or setting is identified as the cause or the fix (from
   `Linked ticket`, corroboration, an incident write-up, or a related thread), take the author of
   the fix, then the author of the cause. An XP or setting counts as owned by whoever is changing it
   or fixing the bug it causes. A web or backend author fails Eligibility, so keep going down.
2. **Incident.** If the insight maps to an incident channel (`#incident-*`) or Rootly incident,
   take the mobile engineer who declared it or is driving it. That's usually the person posting the
   status updates, not the incident commander assigned from another org.
3. **Ticket.** If `Linked ticket` or a corroborating Linear/Jira issue has an assignee, take the
   assignee. Next, take the engineer it was routed to for prioritization, e.g. "tag Jane for
   prioritization" in the thread that created it.
4. **Thread.** Take the mobile engineer who investigated or answered in a Slack thread about this
   specific problem (in `#pod-value-mobile`, `#pod-value-mobile-eng`, `#ios`, `#android`, `#mobile-qa`,
   a feature channel, or this channel's past digests). Investigating means they did a repro, an
   analysis, or a code reading. Being cc'd or reacting doesn't count.
5. **Area.** Take a mobile engineer with recent work on the same surface or feature (a feature channel
   for that surface, or recent native PRs touching it). For a Platform/policy category, this is the
   mobile engineer working with the owning pod: for example, someone active in
   `#f-faire-pay-native-mobile` for Payments or Credit & terms.
6. **Fallback: mobile on-call.** Take this week's on-call for the insight's platform, from the
   `#ios` / `#android` channel topic (`On-call: <@U...>`) or the latest Rotation Bot post. Resolve the
   user id to an email with `slack_read_user_profile`. Platform rule: use the platform on the row. If
   it has both, use the one with more of this week's occurrences. iPadOS counts as iOS. A tie or no
   platform goes to iOS, the larger population. If that platform's rotation can't be read this run
   but the other one can, take the other platform's on-call. A mobile engineer on the wrong
   platform still beats leaving the DRI blank.
7. **Last resort: app pod lead.** Use this only when neither rotation can be read this run. Take
   the app pod lead, currently `alec.kazakova`, who has agreed to be this fallback (update the name
   here when the lead changes). This is the one deliberate exception to Eligibility. Record
   `signal: pod-lead fallback`, `evidence: rotations unreadable`, `mobile_proof: pod-lead
exception`. Because these picks aren't evidence-based, the post's footer gets one clause:
   `DRIs: on-call unreadable, pod-lead fallback`.

**Platform / policy categories.** A category line bundles several records, so run the tiers on the
category's highest-occurrence record. On a tie, use the most recently seen one. That record's inputs,
including its platform, decide the pick. Its DRI stands for the whole line.

**Search budget.** Spend at most about three targeted searches per insight on tiers 1–5, and reuse
what Steps 6–8 already found (the corroboration pass usually surfaces the incident, PR, or thread).
Searches that come up empty fall through to the next tier without comment.

## Rules

- **Never invent a DRI.** The `ldap` must come from a real `@faire.com` email in a Slack profile, a
  rotation post, or a commit. Never derive it from a display name or a GitHub login. If a candidate
  can't be resolved to an email, treat them as not found and move down a tier.
- **Mapping a PR or commit author to an `ldap`.** GitHub logins (`jdoe-faire`) and noreply
  addresses (`123+JDoe@users.noreply.github.com`) aren't LDAPs.
  1. Use the commit's author email if it ends in `@faire.com`.
  2. Otherwise, search Slack profiles (`slack_search_users`) for the GitHub profile's full name.
     Accept the result only when exactly one engineer matches.
  3. Otherwise, take a human Slack user who claims the PR as their own in Slack, e.g. "Got a fix
     as well" with the link, or "fixed in #N" from its author. Accept them only if their Slack name
     matches the PR's GitHub author name. Read their email with `slack_read_user_profile`.
     Posting, citing, or reviewing someone else's PR doesn't count, and neither do bot posts.
  4. If none of these resolves, the author is not found.
- **One DRI per insight.** If two people tie in a tier, pick the one nearest the fix. Never list two.
- **Stable across weeks.** The aim is that a DRI doesn't move to whoever is on-call each week. The
  post doesn't record which tier produced last week's pick, so carry-over doesn't compare tiers.
  Resolve each insight in this order:
  1. If tiers 1–3 (change author, incident, ticket) name an eligible engineer this week, use them.
     These signals are specific to the item, so they always override.
  2. Otherwise, if there's a previous DRI who still passes Eligibility, keep them. Look for it in
     the most recent live post in this channel from the last 14 days. For an insight, use the line
     with the same symptom. For a Platform / policy line, use the line with the same category name,
     e.g. "Credit & terms", whichever record tops it now.
  3. Otherwise, run tiers 4–7. That happens with no recent live post (after dry-run-only weeks), with
     an insight that only appeared in the watchlist, or when the previous DRI is no longer eligible.

  Notion has no DRI property; don't add one.

- **Reusable as an assignee.** A consumer that files tickets maps `ldap` to `<ldap>@faire.com` to
  look up the assignee in that system. While that consumer runs as a dry run, it should render the
  same record (`ldap`, `signal`, `evidence`) in its proposed ticket instead of assigning anyone.

## Rendering

In the Slack post, put the DRI at the end of the insight's line as inline code: `` `dri: jane.doe` ``.
Inline code stops Slack from linking or notifying anyone.

- Never write `<@U…>`, `@name`, `<mailto:…>`, or a bare email address in the post. All of them
  either notify the person or expose an address.
- The post shows only `dri: <ldap>`. The `signal`, `evidence`, and `mobile_proof` are audit detail.
  A dry run renders them next to the proposed Notion writes, never as one of their fields, so a
  human can check the pick before anyone relies on it. A live run keeps them in its own reasoning.
  The pod-lead fallback footer clause is the only DRI detail that ever reaches the post.
