# Logging

Use the most appropriate logging level for the message.

Use ERROR when the system did not work correctly. Generally this level is used where we
could have thrown an exception but we are deciding to log a message instead.

- Good - A refund job is targeting a brand order that has no payment.
- Bad - An API request has an invalid value. This is not an error in the system.

Use WARN when the happy-path workflow does not happen. This could be caused by bad input,
data modification due to concurrency, etc. It's not an error because we realize it is
a valid situation for the system to handle, but it is something we do want to
designate as different from other log messages.

- Good - A refund job is attempting to refund an already refunded brand order because
  the job was published twice.
- Good - An input proto has an outdated value, so it is a bad request.
- Good - A user is fuzz-testing URLs and is trying invalid API paths.

Use INFO for any other appropriate log message.

- Good - Logging that a payment was received.
- Good - Logging a destructive action before it starts such as deleting a promotion as part of editing an order.
- Bad - Logging something that should have been a metric.

Only log messages that are valuable for individual traces. Logging the elapsed time of a
function is not an appropriate use case unless you restrict the logging to outliers,
for example. Use metrics to track this information instead.

Only log information that is not already being recorded. All API endpoint calls are
already logged, so additional log messages are redundant. Changes to an entity are
recorded in the entity change log, so they usually won't need to be logged either.

Remove log messages that are excessive or redundant. If you add log messages to help with
debugging an issue appearing in production, for example, remove the excessive log
messages when the issue is resolved.

Pass constant messages and cheap metadata to `Logger`'s plain `String` / `Map` overloads, e.g.
`logger.warn(e, "Dynamo load failed", metadata)`, not `logger.warn(e) { "Dynamo load failed" }`. The
lambda (supplier) overloads only exist to skip expensive work when the level is disabled; wrapping a
constant string in one buys nothing.

Log through Faire's `Logger` (see the `logging` skill), not through SLF4J, log4j, KotlinLogging, or logback
directly; detekt bans those imports. Third-party libraries' logs go SLF4J → logback (each service's only SLF4J
provider) → the service's `logback.xml`, which includes the shared `faire-logback-base.xml` from
`core/core-logging/core-logging-logback`. To quiet a noisy library in one service, add a
`<logger name="the.library.package" level="WARN"/>` (or `OFF`) to that service's `src/main/resources/logback.xml`;
change `faire-logback-base.xml` only when every service should get the same level.
