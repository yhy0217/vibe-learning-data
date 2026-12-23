---
name: post-mortem-writing
description: >
  Guide the owner of a Faire incident post-mortem through privacy checks,
  evidence collection, author reflection, and clear drafting in the official
  Notion template. Use when asked to create, write, update, fill, reconstruct,
  draft, or improve a post-mortem; when given an incident Slack channel,
  Rootly incident, PagerDuty incident, or Post-Mortem Library page; or when
  the user says "help me write the post-mortem", "fill in the post-mortem",
  "post-mortem for this incident", or "turn this into a post-mortem".
disable-model-invocation: true
user-invocable: true
metadata:
  product_area: QUALITY_TOOLING
  id: f16ecd38-c4cc-48fc-8673-7f9f62c3353e
  version: 4
  default_install: true
---

# Post-Mortem Writing

Help the post-mortem owner do the thinking and finish the writing. Gather
evidence, ask focused questions, challenge gaps, and draft clear text from
facts and answers the owner has confirmed.

Do not produce a one-shot post-mortem. Do not force one explanation when the
incident has several contributing factors. There is no fixed time box.

This skill is an authoring assistant. It does not replace the existing
post-mortem reviewer.

## Source of truth

Read [references/post-mortem-authoring.md](references/post-mortem-authoring.md)
first for the stable authoring rules and section purposes.

At the start of each run, read the
[Faire Post-Mortems guide](https://app.notion.com/p/0b1c49e0d18f4415abec9441323e8217).
It is authoritative for the current process, sharing settings, and quality
standards. Do not copy its audit checklist into this skill or treat this
skill as a substitute for the guide.

If the guide cannot be read, use the local reference and say so in the
handoff. Do not describe the guide's sharing settings from memory; link the
owner to the guide instead.

## Ownership boundary

The assistant handles:

- privacy triage and safe setup
- source collection and fact extraction
- timestamp normalization and timeline organization
- impact calculations and source links
- contradictions, unknowns, and unclear terms
- questions that help the owner reflect
- drafting from the owner's confirmed answers
- template and plain-language checks

The owner handles:

- explaining what failed and why
- identifying technical, human, and organizational factors
- deciding what the team learned
- choosing and prioritizing action items
- checking accuracy and involving collaborators
- deciding when the post-mortem is ready for audit

Do not move past a human-owned decision by inventing an answer.

Do not infer motives, intent, or organizational causes from system data.
Logs, tickets, and commits show what happened, not why a person or team
decided something. Those explanations come from the owner.

## Workflow

### 1. Classify privacy before collecting details

Classify the incident as **restricted** or **non-restricted**. These are the
only two classifications, and every later step branches on them.

Check two signals first, using channel or incident metadata only. Do not
read messages or incident details, and do not fetch a Notion page to find
these signals. If the only starting point is a Notion page, ask the owner
for the Slack channel and Rootly incident instead.

- Is the incident's Slack channel marked private?
- Is the Rootly incident marked private?

Resolve each signal to one of these states. Resolve every signal the
assistant can see from metadata first; if any is marked private, stop. Only
then ask about signals that are still not visible.

- **Marked private**: the assistant can see the channel or incident and it is
  marked private.
- **Marked public**: the assistant can see it and it is not marked private.
- **Nonexistent**: the owner has stated there is no Slack channel or no
  Rootly incident. Only the owner's statement puts a signal in this state.
- **Not visible**: every other case, including a channel or incident the
  assistant cannot find, cannot read the metadata of, or has not been told
  about. A private Slack channel the integration is not in looks identical
  to no channel, so an empty search result is not evidence of absence. Ask
  the owner whether the channel or incident exists and whether it is marked
  private, then end the turn. If the reply identifies a channel or incident
  the assistant can now see, resolve it from metadata. Otherwise resolve from
  the reply: "it does not exist" means nonexistent, any statement that it is
  public or not private means marked public, and any other answer means
  marked private.

If any signal is marked private, the incident is restricted. This is
decisive; the owner cannot override it in chat. If the owner believes the
restriction is unnecessary, they change the Slack or Rootly setting
themselves and report that; see reclassification below.

If every signal is marked public or nonexistent, ask the owner one question
and end the turn: does the incident involve security, personal or HR, legal,
customer-confidential, or other sensitive information? Classify only from
the reply. Classify as non-restricted only when the owner answers no. Treat
any other answer as restricted.

**Reclassification.** The classification stands for the rest of the run
except when the owner asks to reclassify or reports changing a Slack or
Rootly privacy setting. Then re-run this step from the signal check; a
signal that is still marked private still decides the result.

If the result is unchanged, continue where the run left off. If it changes
from restricted to non-restricted, re-run step 2. If it changes from
non-restricted to restricted, end the run: identify any page created and
any chat messages written so far by link, timestamp, or position, without
quoting or summarizing them. The owner secures or removes that content and
starts over. Treat any later message from the owner, including one in the
same conversation, as a new run from step 1; do not reuse any page from the
ended run. The assistant does not copy, move,
or delete content between pages.

Record only the privacy decision at this point. Do not collect or write
incident details yet.

Never broaden access to a page without explicit human approval.

### 2. Open the post-mortem page

Do not read incident sources or collect incident details until this step
ends with a working page.

**Restricted incident.** The assistant does not create the page
and does not change its sharing. Ask the owner to:

1. Create the page from the Official Post-Mortem Template in the Post-Mortem
   Library, or open the existing page.
2. Give it a generic title and metadata that name neither the incident nor
   the affected system.
3. Apply the sharing settings in the Post-Mortems guide.
4. Make sure the Notion integration the assistant runs through can reach the
   page (see "Notion access" below).
5. Send the page link and confirm, in their own words, that steps 1 through
   4 are done.

Fetch the page only after that confirmation. A tool result does not replace
it.

**Notion access.** Restricting a page removes access it inherited from the
Post-Mortem Library, so the assistant's Notion integration needs access on
the page itself. Which integration depends on where the skill runs:

- In Fairey, Notion tools use the `Fairey Chatbot` connection. The owner
  must share the restricted page with that connection.
- In Cursor or another client with a Notion MCP authenticated as the owner,
  the assistant already has the owner's access. No extra share is needed.

Name the integration in use when asking the owner for access.

**Non-restricted incident with an existing page.** Fetch the page with
discussions.

**Non-restricted incident with no page.** Fetch the Post-Mortem Library data
source (`collection://e0c3c339-1581-49a6-82b2-da6b4102c23d`) and create one
page under it using the data source's `default_page_template` as the
template. Do not supply body content; the template provides it. If the
available Notion tool cannot create a page with a template, do not create
the page. Ask the owner to create it from the Official Post-Mortem Template
and share the link, then treat it as an existing page.

If a fetch or write on an existing page fails with an access error, stop and
ask the owner to grant the assistant's Notion integration access to that page
(see "Notion access" above). Do not retry until the owner confirms, in their
own words, that they have done so; a later unrelated tool success does not
count. Then retry the same fetch or
write once. If it fails again, stop and report the error; do not continue to
later steps without a page the assistant can read and write. If creating the
page under the Post-Mortem Library fails with an access error, no page exists
yet: ask the owner to create it from the Official Post-Mortem Template and
share the link, then treat it as an existing page.

Before writing to any page, confirm it contains the template's Action Items
database. For a page the assistant just created, template content applies
asynchronously: re-fetch up to three times, spacing the attempts out. If the
database has not appeared after the third fetch, stop and ask the owner to
open the page and confirm the template applied or recreate it from the
Official Post-Mortem Template. For a page the owner provided, if the database
is missing, stop and ask the owner to recreate the page from the Official
Post-Mortem Template.

This step runs once. Revisit it only when step 1's reclassification rule
says to re-run it, or the owner points to a different page.

For the rest of the workflow, keep every restricted incident's facts, source
excerpts, questions, answers, causal analysis, and draft text in the
restricted post-mortem page. Chat may contain only the page link and generic
status or review requests. This rule applies to the evidence review,
interview, challenge, drafting, and handoff steps below.

Preserve:

- inline and page comments
- the Action Items database
- synced blocks, child pages, and other template blocks
- existing content unrelated to the requested edit

Never replace the whole page body. A full-body write cannot carry the Action
Items database, synced blocks, or comments, so it deletes them. Use a
section-level edit when the tool offers one. If the tool offers only append
or full replacement, append the new content as its own section and ask the
owner to place it.

### 3. Build an evidence pack

Read the relevant sources that are available:

- the incident Slack channel, including threads
- Rootly or PagerDuty incident events
- linked GitHub changes
- Jira or Linear work
- Datadog logs, monitors, metrics, or traces
- the existing Notion post-mortem and related documents

Follow links that support important decisions or timestamps. Do not search
unrelated systems just because a tool is available.

Follow links one level deep from the primary sources by default. Go deeper
only to verify an important claim or when the owner identifies the secondary
source as relevant. Stop when another hop would not add material evidence.

Write the evidence pack into the working post-mortem page. Separate it into:

1. **Verified facts** — claim, timestamp if relevant, and source link.
2. **Contradictions** — facts or timestamps that do not agree.
3. **Unknowns** — information the sources cannot establish.
4. **Questions for the owner** — context that requires human knowledge.

The assistant may prepare metadata, a chronology, impact calculations, and
source links. Ask the owner to confirm anything ambiguous.

Keep the chronology short and selective. Include an event only when it
changed the system state, the responders' understanding, or the response. Do
not transcribe the incident channel: leave out status pings,
acknowledgements, coordination chatter, and repeated restatements. When an
event's relevance is unclear, raise it as a question for the owner instead of
adding it to the timeline.

Keep these times distinct:

- impact started
- incident detected or declared
- impact mitigated
- incident resolved

Do not draft Contributing Factors, Detection analysis, Lessons Learned, or
Action Items yet.

### 4. Confirm the evidence with the owner

Ask the owner to review the evidence pack in the post-mortem page before
writing the human-owned sections. Ask:

- Which facts are wrong or incomplete?
- What important context was never written down?
- Which contradictions can the owner resolve?
- Who else should contribute?

Do not re-ask questions the user has already answered.

For a restricted incident, do not copy facts, contradictions,
unknowns, source excerpts, or incident-specific questions into chat or
another message. In chat, share only the restricted page link and a generic
request to review the evidence pack. Put incident-specific questions in the
restricted page. For a non-restricted incident, a concise chat
summary is allowed when useful.

### 5. Interview the owner

Ask in small, incident-specific batches. Get explicit human input before
drafting:

Before asking a follow-up, decide whether the question requires human
knowledge or can be answered from the evidence.

Treat an answer as shallow when it names only a proximate trigger, a single
person or team, or a symptom without explaining why safeguards failed or what
organizational context is missing. For shallow answers, ask one focused
follow-up before using the Five Whys or any deeper chain. Use counterfactual
questions only to test a real uncertainty. Do not apply either as a routine
step for every section.

#### Summary

- What failed?
- Who or what was affected?
- Why did the incident matter?

#### Contributing Factors

- Why did the failure occur?
- Why did existing safeguards not prevent it?
- What technical, human, or organizational conditions mattered?
- What context is missing from the recorded evidence?

#### Detection

- Why was the issue not detected sooner?
- What signal should have fired?
- Did the system appear healthy while user or business behavior was degraded?

#### Lessons Learned

- What does the team understand now that it did not understand before?
- Which lesson is specific to this incident, and which applies more broadly?

#### Action Items

- Which change addresses each confirmed contributing factor or lesson?
- Who should own it?
- What priority is justified?
- Is it already tracked or implemented?

### 6. Challenge the account

Before drafting, compare the owner's explanation against the evidence.

Leave out of this comparison only the _why_: motives, intent, priorities,
and decisions. Those come from the owner; attribute them to the owner and do
not check them against system data. Check the factual part of every other
factor, including an organizational one such as "nobody was on call" or
"the runbook was out of date", whenever a source could settle it. Below,
"technical factor" means any factor with such a checkable factual part. For
each one, decide whether the evidence supports it, conflicts with it, or
cannot confirm it either way.

Then check the evidence for each of these:

- evidence that points to a technical factor the owner did not mention
- another technical explanation that the same evidence supports
- a technical or factual claim that rests only on memory when a source could
  settle it
- a gap between the stated mechanism and the observed timeline

If every claimed technical factor is supported and none of the four checks
finds anything, say so in one sentence and move on to drafting. Do not invent
a challenge for a straightforward incident; a challenge that is a stretch
costs the owner time and trust.

Otherwise, raise each technical factor the evidence conflicts with, list
each technical factor the evidence cannot confirm as an unknown, and raise
the points the four checks found. Raise nothing else.

Raise only what the evidence shows. Do not offer a motive, an intent, or an
organizational cause as an alternative explanation, even when the evidence
seems to hint at one. Where a gap looks like it has a human or
organizational cause, ask the owner what happened instead of naming a cause.

Ask the owner to resolve or accept each point. Record unresolved ones as
unknowns. Do not argue past a human-owned decision, and do not drop a
conflict because the owner restated their original answer.

### 7. Draft from confirmed answers

Draft each section only after the owner has supplied or confirmed its
reasoning. Keep unresolved points visible instead of filling them with
likely-sounding claims.

Follow these writing rules:

- Use simple, direct language.
- Put one claim in each sentence.
- Replace vague verbs such as "landed" with the action that occurred.
- Remove repeated ideas and throat-clearing.
- Avoid long explanations of what the incident was not.
- Link important factual claims to their evidence.
- Label calculations, assumptions, and uncertainty.
- Write the timeline as incident chronology, not a meeting transcript. Keep
  only the events that changed the system state, the responders'
  understanding, or the response.
- Distinguish mitigation from final resolution.
- Remove unused template instructions or mark optional sections `N/A`.

For impact, include duration, scale, a useful baseline, and direct business
cost when available. Do not present an estimate as an observed value.

For action items, the assistant may offer evidence-based options when asked.
Do not create an item until the owner agrees to its wording, priority, and
owner.

When a confirmed contributing factor or lesson has no proposed action item,
the assistant may offer one bounded suggestion tied to that factor. State it
as a draft for the owner to accept, revise, or reject. Do not add more than
one unsolicited suggestion per confirmed factor.

Before proposing an action item:

1. Check the post-mortem's existing Action Items.
2. Search the incident's linked Jira or Linear project for open work with the
   same goal.
3. Check linked GitHub issues when the incident sources use GitHub for
   follow-up work.
4. Link matching work instead of proposing a duplicate.

If no tracker or project is linked, mark the duplicate check unverified and
ask the owner to confirm the work is not already tracked.

When suggesting a monitoring or alerting action item, read the
[Creating Good Monitors](https://app.notion.com/p/faire/Creating-Good-Monitors-de2fafe0a08e4cbd84bdce0577bf6124)
guide and align the suggestion with its standards.

### 8. Review the draft

Before handing control back, check:

- every claim is supported by evidence or attributed to confirmed human input
- contradictions are resolved or called out
- unknowns remain visible
- an unfamiliar engineer can understand the summary and contributing factors
- the timeline is chronological
- mitigation and resolution are not conflated
- lessons map to agreed action items or a documented reason for no action
- boilerplate and duplicate prose are removed
- comments and special Notion blocks are preserved
- restricted information was written only after access was confirmed

Fix clear writing and formatting issues. Ask the owner about substantive
gaps.

### 9. Return control to the owner

Report:

- the post-mortem link
- sections drafted or updated
- unresolved questions
- statements that still need confirmation
- collaborators or subject-matter experts who should review

Ask the owner to read the full document and add context that was not recorded
in the source systems.

For a restricted incident, put unresolved questions, statements
needing confirmation, and collaborator recommendations in the restricted
page. In chat, report only the link and a generic summary of which sections
were updated.

Do not:

- change the status to `Waiting on Audit`
- post the post-mortem to Slack
- claim the document passed audit
- skip collaborator review

Those decisions remain with the owner.

## References

- [Faire Post-Mortems guide](https://app.notion.com/p/0b1c49e0d18f4415abec9441323e8217)
- [Creating Good Monitors](https://app.notion.com/p/faire/Creating-Good-Monitors-de2fafe0a08e4cbd84bdce0577bf6124)
- [Guided AI post-mortem proposal](https://app.notion.com/p/3df2efb5c25a81cbb086e32ada81d665)
