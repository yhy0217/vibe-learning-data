# Linear writes for this launch

This file is the procedure for every Linear write. Confirm the draft
before calling the Linear API.

## Confirm before every write

Show the draft: title, body, project, who will be tagged, and which existing
issue would change. Wait for yes. That confirmation covers the following
comment as well. Do not call the Linear API until they answer.

This applies to the enum task, later IC tickets, and any ticket left for a
missing repository. A missing-repository ticket names the skill, the
agreed names, and the gate. It stands in for work this workspace cannot
do. Do not file one for an out-of-scope client.

## Find or create the task

Search the agreed Linear project for a task that already covers this work.

If one exists, stop and ask: update that task, create a new one, or skip.
Skip only when that existing task already holds what this write would put
there.

Otherwise create one task. Do not open a second ticket for the same work.

Resolve mentions with Linear user lookup; do not guess a handle.

## Enum task (end of intake)

The work is adding the proto enums. Put the agreed surface, containers,
variants, platforms, and endpoint in the description.
Step 1 uses this same task.

When the user chose `proceed anyway` with an in-scope repository missing,
also add a `Workspace` note to the description with the roots that were
present, the roots that were missing, and the decision. This is durable
resume state. Create a separate missing-repository ticket for each missing
root after this task exists and after its own draft is confirmed.

After the task exists, if the analytics partner is known, comment tagging
them (`@displayName`) so they know the change and the proposed names.
Ask them to flag anything that looks wrong. Do not wait for approval
before step 1.

If the analytics partner is still unknown, create or update the task with
the names and skip the tag. Do not block later steps on a missing
partner.
