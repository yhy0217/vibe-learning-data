# Stable post-mortem authoring reference

Use this reference for stable authoring rules and when the live Faire
Post-Mortems guide cannot be read. Always try the live guide at the start of
each run. It remains authoritative for the current template, sharing
settings, process, and audit standards.

## Privacy principles

- Classify privacy before collecting or writing incident details. The only
  two classifications are restricted and non-restricted.
- An incident is restricted if the Slack channel associated with that
  incident is marked private, or if the Rootly incident is marked private.
- The full classification procedure, including signals the assistant cannot
  see, the owner question when no signal is private, and reclassification,
  is SKILL.md step 1. This reference does not restate it; follow step 1 as
  written.
- For a restricted incident, the owner creates or opens the page,
  gives it a generic title and metadata, applies the guide's sharing
  settings, makes sure the Notion integration the assistant runs through can
  reach the page, and confirms before the assistant reads or writes it. The
  assistant never creates that page or changes its sharing. A tool result
  does not replace the owner's confirmation.
- Never broaden access without explicit human approval.
- Do not copy restricted evidence into a less restricted page or message.
  Keep a restricted incident's evidence pack, questions, and drafts in the
  restricted page. In chat, share only the page link and generic status.
- When challenging an account, raise only evidence-backed technical points:
  conflicts, factors the evidence cannot confirm, and alternative technical
  explanations. Where a gap looks human or organizational, ask the owner
  what happened. Do not name a motive, an intent, or an organizational
  cause.

## Section purposes

### Summary

State in **one sentence** what failed, who or what was affected, and why the
incident mattered. The reader should understand the general idea of the
incident without reading the rest of the document.

### Impact

Describe the duration, scale, affected users or systems, useful baselines, and
direct business cost when known. Label estimates and assumptions.

### Timeline

Record the incident chronology: impact start, detection or declaration,
investigation decisions, mitigation, and resolution. Keep only the events
that changed the system state, the responders' understanding, or the
response.

Do not transcribe the incident call or list every message.
Keep each line short.

### Detection

Explain how the issue was found: monitoring/alerting, team members, or
external reports. Then explain why it was not found sooner and which signal
should have fired.

### Contributing factors

In paragraph form, provide a thorough analysis of the incident. Include
technical, human, and organizational context that the owner confirms. Do not
force one explanation when several factors mattered.

This is the main section to explain the incident in. It should not be longer than 3 paragraphs.

### Resolution

State what restored acceptable behavior and how the team verified it.
Distinguish immediate mitigation from final resolution.

Generally, one line.

### Lessons Learned

Capture what the team understands now that it did not understand before.
Separate incident-specific lessons from broader lessons.

Point form, and one to three bullets for each of "What went well", "What went wrong" and "Where we got lucky".

### Action Items

Record agreed changes that address confirmed contributing factors or lessons.
Each item needs clear wording, an owner, and a justified priority. Link
existing work instead of creating duplicates.

Action items require focus to complete, so you should generally propose one to five action items.
Review your action items and present only the most important ones.

When a confirmed factor has no proposed action, offer at most one bounded
suggestion for the owner to accept, revise, or reject. For monitoring or
alerting items, check the
[Creating Good Monitors guide](https://app.notion.com/p/faire/Creating-Good-Monitors-de2fafe0a08e4cbd84bdce0577bf6124)
on Notion before proposing specific monitoring changes.

## Writing rules

- Use simple, direct language.
- Put one claim in each sentence.
- Replace vague verbs with the action that occurred.
- Remove repeated ideas and filler.
- Link important claims to evidence.
- Keep unknowns and uncertainty visible.
- Preserve comments and special Notion blocks when editing.

## Interview heuristics

- Treat answers that name only a proximate trigger, a single person or team,
  or a symptom as shallow. Ask one focused follow-up before deeper chains.
- Use the Five Whys only to deepen a confirmed shallow answer, not as a
  routine step for every section.
