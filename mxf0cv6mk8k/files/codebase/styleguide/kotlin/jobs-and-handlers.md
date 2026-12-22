# Jobs & Handlers

You should always put the `**Job` and the `**JobHandler` classes in separate files. This
makes it easier to separate in to different modules, with the job acting as an API to
the handler.

## Naming

A job and its handler must share the same name, with the handler adding the `Handler`
suffix: `FooJob` is handled by `FooJobHandler`. Don't use a generic nested name like
`FooJobHandler.Job`, and don't let the two names drift apart (e.g. `SendEmailJob` handled
by `EmailDeliveryJobHandler`).

```kotlin
// ❌ Avoid: generic job name nested in the handler
internal class SendWelcomeEmailJobHandler : JobHandler<SendWelcomeEmailJobHandler.Job> {
    data class Job(val retailerToken: Token<RETAILER>) : MqJob
}

// ✅ Prefer: SendWelcomeEmailJob.kt
data class SendWelcomeEmailJob(val retailerToken: Token<RETAILER>) : MqJob

// ✅ Prefer: SendWelcomeEmailJobHandler.kt
internal class SendWelcomeEmailJobHandler : JobHandler<SendWelcomeEmailJob>
```

## Publishing and handling

- Check feature flags where the job is **published**, never in the handler. A handler must
  process every job that was published; a handler-side gate strands in-flight jobs when the
  flag flips. Inline a single flag check rather than wrapping it in a gate class.
- Don't publish a job just to defer work whose inputs are already in memory. Each hop adds a
  retry, dead-letter queue (DLQ) and ordering surface; use a job only when you need isolation,
  retries or fan-out.
- Keep the database state a job needs until the job succeeds, so a DLQ redrive can still re-run
  it after retries are exhausted.
