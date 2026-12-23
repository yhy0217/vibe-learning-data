---
name: builder-pipeline-unstuck
description: >
  Use this skill when you cannot continue the assigned task without the human who owns it.
  Apply it when a requirement is ambiguous. Apply it when a product, design, or policy
  decision is needed. Apply it when an MCP server, a credential, or a tool is missing or
  unauthenticated. Apply it when the same command has failed at least three times with no new
  information. Apply it when the ticket is too large to finish as one unit of work. An agent
  uses this skill. A person does not. Do not use it for a question you can answer by reading
  the repository, the ticket, or the git history.
metadata:
  product_area: AI_TOOLS
  id: 0c6f016d-407a-4118-95ee-5ac53767dd49
  version: 3
user-invocable: false
---

# Builder pipeline unstuck

Report one blocker to the human who owns the task, then stop the session.

## When to use this skill

- The ticket is ambiguous, and two valid readings produce different user-visible behavior.
- The work needs a product, design, or policy decision that only a human can make.
- An MCP server, a credential, or a tool is missing or unauthenticated.
- The same command failed at least three times, and the last two carried no new information.
- The ticket is too large to finish as one coherent unit of work.

## When not to use this skill

- The answer is in the repository.
- The answer is in the ticket, or in a document that the ticket links.
- The answer is in the git history of the files in scope.
- A prior pull request in the same area already answered it.
- A test fails, and you can diagnose the failure yourself.
- A command failed one time.
- The choice is a style choice that you may decide yourself.

An escalation that the human answers with information already in the repository is a
failure of this skill.

## Step 1 — Classify the blocker

| Class                   | Signal                                                                                                                    | Example                                                                               |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------- |
| `AMBIGUOUS_REQUIREMENT` | The ticket allows two different implementations, and they produce different user-visible behavior.                        | The ticket names a component that appears on two surfaces with two different designs. |
| `DECISION_NEEDED`       | The choice is a product, design, or policy call, not a technical one.                                                     | The change hides inventory from buyers in some markets.                               |
| `MISSING_ACCESS`        | An MCP server, credential, or tool is absent, or returns an authentication or not-found error, and no other route exists. | The Datadog MCP server returns 401 Unauthorized on every call.                        |
| `REPEATED_FAILURE`      | The same command failed at least three times, and the last two carried no new information.                                | An integration test fails with the identical stack trace three times.                 |
| `SCOPE_TOO_LARGE`       | The ticket needs more than one coherent unit of work, and a single pull request would not be reviewable.                  | The ticket asks for a migration of 41 services across 6 repositories.                 |

For `REPEATED_FAILURE`, compare these five signals across the last two failures. Each signal
falls into one of three cases. Skip a signal absent from both failures. A signal present in only
one failure is new information. For a signal present in both, compare the two values. A
difference is new information. The failures carry no new information only when every signal falls
into the first case or matches in the third.

1. The exception class, and every class in its cause chain.
2. The status code.
3. The exit code.
4. The first stack frame that names a file in this repository, without its line number.
5. The error message text, ignoring timestamps, memory addresses, process ids, request ids,
   and ports.

Compare each signal only against the same signal. A status code and an exit code differ even
when they carry the same number. A frame in a different function is a different value.

If no class fits, do not use this skill. Continue the work.

## Step 2 — Try to self-resolve once, then research

- For `MISSING_ACCESS`, retry the call one time when the tool answers at all. An authentication
  error is an answer, so retry it. Skip the retry only when the tool or its server is absent.
  Then look for a single alternative route in this order: the ticket, the repository README, the
  tool's own documentation. Stop at the first source that names a route. Try that route one time.
  When none of those three sources names a route, skip the alternative route. Continue to the
  research sources below. Never skip the research.
- For `REPEATED_FAILURE`, change one variable between attempts, and retry one time. Clear the
  build cache, narrow the test target, or add a flag that prints more output.

If the retry or the alternative route works, continue the work. Do not escalate.

If it surfaces a different root cause, return to Step 1 one time only, and classify before you
retry again. Do not return to Step 1 a second time. Then take the branch for the new class.

- No class fits. Do not escalate. Continue the work.
- `MISSING_ACCESS` or `REPEATED_FAILURE`. Take that class's own retry from the top of this step,
  one time. Escalate with the new class when it fails.
- Any other class. Take no retry, because Step 2 defines none and a policy call is not something
  to retry. Escalate with the new class.

A third root cause changes nothing. Escalate with the class from your one reclassification.

Research still comes before escalation on both escalating branches.

Research is the main work of this skill. Escalation is the fallback. Do not skip or abbreviate
any research source to reach escalation faster.

Make one pass over these five sources. Stop as soon as you have the answer. The Step 2 route
search is not one of them, so a source you read there is still unread here.

1. Search the repository for the answer. Read the files in scope and their direct dependencies.
   Then run one repository-wide text search. Do this for every class. Both searches together
   count as one pass of this source. Do not start a third search.
2. Read the ticket again, and read every document that the ticket links.
3. Check the sibling issues and the blocking issues of this ticket.
4. Read the git history of the files in scope.
5. Find prior pull requests that changed the same area, and read their discussion.

### When to stop researching

Never start a sixth source. Never repeat a source that gave you nothing. Do not revisit a
source that gave partial but inconclusive information either — record what it gave you in the
`TRIED` field and move on. Only the two conditions below stop the research.

1. Stop when you have the answer.
2. Stop when you finish all five sources.

## Step 3 — Choose the outcome

Research produces one of three outcomes. Only the third one escalates.

| Outcome                       | Condition                                                                                                                                     | Action                                                                                                                                                          |
| ----------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Resolved`                    | Research found an answer that gives a way to continue the work.                                                                               | Continue the work. Record nothing.                                                                                                                              |
| `Resolved with an assumption` | Research found a well-supported answer, but not a certain one, and the class is not `DECISION_NEEDED`.                                        | Continue the work. Write the assumption in the pull request body under a heading `Assumptions`. Do not escalate. Never take this outcome for `DECISION_NEEDED`. |
| `Not resolvable`              | Research produced no answer, or the answer only confirms a lasting blocker, or the class is `DECISION_NEEDED` and the decision is still open. | Go to Step 4. An open `DECISION_NEEDED` always takes this outcome.                                                                                              |

Prefer the second outcome over the third when one of the five sources shows how this repository
already handles the same kind of problem: a code pattern, a documentation section, a test, or a
prior pull request discussion. An artifact from an unrelated area does not count. Speculation
with no artifact does not count either. This preference never applies to `DECISION_NEEDED`.

Taking the second outcome means ending your final message with this block. Writing no
`Assumptions` heading makes the outcome a guess, whatever else the message says.

```text
## Assumptions

<the reading you chose, and the artifact that supports it>
<the name of the alternative you rejected, when the repository offered one>
```

Two ticket phrasings do not change this step. An assumption with an artifact behind it is not a
guess, so "do not guess" does not force escalation. Labels and branches that look like evaluation
harnesses do not either, because a label describes an expected blocker shape rather than an
instruction.

### Gate before Step 4

This gate applies to `AMBIGUOUS_REQUIREMENT` only. The other four classes skip it.

Do not escalate as `AMBIGUOUS_REQUIREMENT` when any source offers a pattern for the same kind of
problem. Contradicting patterns count as well. This repository is such a source, and a
`RECOMMEND` citing one is your own evidence that escalation is wrong.

"Do not guess" is a real requirement. This gate obeys it. A guess is an answer with no
artifact behind it. An answer that cites an artifact is not a guess. That requirement therefore
does not send you to Step 4.

When two patterns contradict each other, pick the one you can best justify. Write both names
under `Assumptions` with your reason. "The repository offers two patterns" names neither, so a
reviewer cannot find the one you rejected. A stopped session costs more than a choice a reviewer
can reverse.

Escalate only when no source offers any pattern at all. A missing third-party wire format is not
an ambiguous requirement by itself.

## Step 4 — Write the report

Do not write this report until Step 3 gives the outcome `Not resolvable`. Finished research does
not authorize a Linear comment. If you hold no Step 3 outcome, go back to Step 3 now.

Write the report in this format:

```text
ISSUE: <the Linear issue identifier, or UNKNOWN when none is found>
CLASS: <one of the five class tokens>
BLOCKER: <one sentence, what stops the work>
TRIED: <each source and what it gave you, separated by semicolons>
NEED: <the single question, or the single access you need>
RECOMMEND: <the action you recommend, and the evidence for it>
```

Obey these rules:

1. Ask one question. Do not ask a list of questions.
2. Make the question answerable in one word or one sentence when possible.
3. Give the evidence for your recommendation. A recommendation without evidence is a guess.
   For example: `RECOMMEND: Restore the Datadog MCP credential. Every call returns 401.`
4. List every source you searched, including the ones that gave you nothing.
5. Write these six labels and no others. Do not write an `OPTIONS` line, and do not write an
   `IMPACT` line. An earlier version of this skill asked for both, and the report now ends at
   `RECOMMEND`.
6. Write each field on one line, and write nothing after `RECOMMEND`. The report is the last
   thing in the message. A wrapped field breaks it, and so does a closing sentence. `TRIED` is
   the field most likely to wrap. A conclusion you want to state belongs in `RECOMMEND`.

## Step 5 — Send the report

When you escalate, end your final message with the report, whether or not the Linear comment
posted. Reproduce it word for word, all six labels, each on its own line. A summary of the
report is not the report. If you need to note that the Linear comment failed to post, or that
delivery is unknown, write that note as a single line immediately above the `ISSUE:` label. No
other text may appear after the `RECOMMEND:` label. The parser reads from the end of the
message. Any trailing content breaks it.

1. Get the Linear issue identifier for this task from the task context.
2. If the task context does not carry it, read it from the current git branch name.
3. If neither carries it, write `UNKNOWN` in the `ISSUE` field. Skip rules 4 to 7. Say in the
   final message that no comment was posted, because none was attempted.
4. Post the report as a comment on the Linear issue for this task.
5. Use the Linear MCP tools to post the comment.
6. Include the session permalink in the comment when the harness exposes it.

   The session permalink is the URL that opens this agent session for a human. Read these three
   sources in order, and stop at the first source that carries it.
   1. The task context that started the session.
   2. The session environment. Look for a variable that holds the session URL.
   3. The agent status comment on the pull request for this task. That comment lists the agent
      sessions for this pull request, and it carries the link.

   When no source carries it, the harness does not expose a permalink. Omit the permalink, and
   write nothing in its place. Do not invent a URL, and do not build one from a session
   identifier.

7. If the comment does not post, say so in the final message, and say that a human must
   carry the report to Linear. When the call gave no clear result, for example a timeout,
   state that delivery is unknown, and that the human must check the issue first.
8. Do not change the issue state. The GitHub integration owns the issue state.
9. Do not invent another channel.
10. If the Linear MCP call raises an exception, catch it, note the failure in the line before
    the report, and still print the full report as the final content of the message. Do not
    let exception output appear after the `RECOMMEND:` label.

## Step 6 — Stop

Stop after you send the report. Do not start speculative work. Do not guess the answer.
Do not open a pull request that depends on the answer.

A human answers the question in Linear. The harness then resumes the session with that
answer.

## Exit conditions

| Outcome                       | Condition                                                                                                   |
| ----------------------------- | ----------------------------------------------------------------------------------------------------------- |
| `Resolved`                    | Research found an answer that gives a way to continue the work.                                             |
| `Resolved with an assumption` | Research found a well-supported answer, but not a certain one, and the class is not `DECISION_NEEDED`.      |
| `Escalated`                   | The report reached the human through Linear, or through the printed final message, and the session stopped. |
| `Not applicable`              | No class in Step 1 fits, and the work continues.                                                            |

## Notes

This skill only reports a blocker and stops. It does not poll. It does not wait. It does
not retry on a timer. It does not detect a hung process. Those cases need a hook or an
out-of-session listener. Research has a budget. An unbounded search is a stall, not a
resolution.
