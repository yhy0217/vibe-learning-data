# Naming

- Class names should use Pascal case (e.g. `FooBar`)
  - Acronyms should follow [the Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html#choose-good-names)
    of capitalizing the acronym if it's only 2 letters (e.g. `IOStream`), but
    capitalizing only the first letter if it is longer (e.g. `KnnSearch`,
    `HttpInputStream`).
  - The exception is `CRUD`, which stays in capitals (e.g. `RetailerBoardCRUDService`).
- Class and interface names should be nouns or noun phrases, since they name things (e.g.
  `PaymentProcessor`). Verbs are for functions: don't name a type with a verb phrase (e.g.
  `ProcessPayment`).
- Constants and pseudo-constants (static values that hold immutable data, but cannot
  be defined with Kotlin's const keyword because they aren't a String or primitive
  type) should be named with SCREAMING_SNAKE_CASE. A static value that holds an object with
  behavior, like a `logger`, is not a pseudo-constant and uses camel case, as in
  [the Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html#property-names).
- Variables of database entity types (those that inherit from `DbEntity`) should have the
  prefix "db" — for example, `dbProduct` or `dbCart`.
- `@PathParam` and `@QueryParam` values should use snake case (e.g.
  `@PathParam("brand_token")`, `@QueryParam("page_size")`).
- Other variable names should use camel case (e.g. `fooBar`).
- New job queue names (`AmazonSqsQueueConfig.queueName(...)`) should be plural kebab case,
  since a queue holds many messages, matching how API resources are named (e.g.
  `retailers-compliance-request-emails`, not `retailers-compliance-request-email`). Don't
  rename existing queues just to pluralize them: a new name creates a new queue, and
  messages still on the old one are stranded.
