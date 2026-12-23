# Lease outcomes: one sandbox or many?

Use this when a `:wrench: Prepare` failed on a main pipeline (smoke pipelines do not create a
sandbox) and you need to know whether one sandbox is unlucky or
sandbox creation is failing for E2E runs in general. It needs no sandbox name, so it also serves
on-call triage when only a pipeline alert fired. If the runtime has no Datadog metrics tool, record
that gap in `evidence`; do not guess.

## Lease outcomes

Split them on the
[Crafting E2E sandboxes dashboard](https://faire.datadoghq.com/dashboard/q46-pn6-ks3/crafting-e2e-sandboxes),
or query `sum:faire.sandman.sandbox_acquisition_outcomes{env:tools2,client:e2e} by {outcome}`:

- `cancelled`: the Buildkite executor gave up waiting (35 minute timeout) and unleased. Sandboxes
  are being created but not reaching READY in time.
- `provisioning_timeout` and `provisioning_failed`: the lease expired or the sandbox vanished before
  READY.
- `provisioning_complete` is the success outcome.

A high share of failed outcomes (more than half of the leases in the last 30 minutes, with at least 6) suggests a shared cause but does not prove one: these outcomes are only timeout and vanish
buckets and can mix causes. Confirm the same failed services or error class across the failed
sandboxes. One failed lease among many completed ones is a one-off.

## Create attempts

Check whether `cs create` itself is failing:
`sum:faire.sandman.sandbox_create_attempts{env:tools2,client:e2e} by {result}`. A high `failed` rate
points at Crafting or the `faire-sandbox-oci-pool` template. Escalate to Agentic Foundations in
#ext-crafting-faire.

## Create succeeds but leases never reach READY

Check apply-updates and the sandbox namespaces in agent-dojo-worker logs:
`env:tools2 service:agent-dojo-worker @product_area:sandbox`. Follow the
[Crafting Sandboxes Runbook](https://app.notion.com/p/faire/Crafting-Sandboxes-Runbook-3f8185cf39fb416e8b4d8f71de38810c).

A sandbox that hangs or crash-loops can be caused by a recent change, not the platform. Example,
2026-11-19: backend sandbox startup hung on a DynamoDB table missing from
`TABLES_PREFIXED_IN_SANDBOX`, fixed in
[Faire/backend#326117](https://github.com/Faire/backend/pull/326117).

## Related alerts

These can fire for the same incident:

- `The sandman SQS queue ... is backing up`: sandman is not processing create actions fast enough.
- `We have 0 sandboxes in ready status`: see
  [Zero Ready sandboxes](https://www.notion.so/faire/Zero-Ready-sandboxes-in-the-faire-sandbox-oci-pool-pool-2942efb5c25a80c08dcde04410492da2).
- `E2E pipelines are failing in {repo}` (the pipeline alert).
