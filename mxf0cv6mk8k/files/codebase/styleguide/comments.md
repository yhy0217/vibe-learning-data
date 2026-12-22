# Faire Backend Comment Style Guide

This document provides some Faire specific guidelines for writing good comments, as well
as linking out to some public guidelines.

## Why is good commenting important?

Good documentation is important! And the best place for good documentation is right next
to the code it is documenting. Good documentation provides context and clarity that
can help save time and prevent errors. It also makes it easier for other developers
to maintain and update the code in the future, even if they did not write the
original code.

Some benefits of good comments include:

- helping the author frame their own thoughts as they write the code
- helping the reviewer of a change get a sense of the intention before reading the
  actual code
- helping a future reader of the code understand more quickly what it does. Remember,
  code is written once, but might be read 100 times!

## What makes a comment good?

Keep the following in mind when writing comments:

- Keep it concise: Comments should be short and to the point. Avoid writing lengthy
  paragraphs that are difficult to read.
- Explain why, not what: Your comments should explain the purpose behind the code,
  not simply what the code does.
- Comment complex or obscure code: If you have written complex or
  difficult-to-understand code, first you should try to re-write it in a simpler
  way. If that is not possible, make sure to add comments that explain what is
  happening and why.
- Strongly consider commenting when fixing a bug: give the future reader of the code
  more context on why the fix was needed. If possible, link to the jira ticket
- Add links when needed: good comments should be short. If more detail is needed
  consider linking out to a design doc with diagrams to give even more context.

## When to write a comment?

Public top-level classes should preferably have a human-written KDoc explaining what the
class is and how to use it. This ensures that someone can use the class without having to
fully understand the internals of how it works. This is the beauty of abstraction.

If the purpose of a code block or variable is not immediately clear, consider adding a
comment to help the review and future readers of the code. A good question to ask
yourself is "would I **quickly** understand the intent this code if I were doing a
code review?" If not, you should add a comment. Comments like this can speed up your
PR merge times, since readers will be able to review the code more quickly!

## Examples of good top level class comments

- [Event.kt](https://github.com/Faire/backend/blob/main/core/core-events/core-events-api/src/main/kotlin/com/faire/core/event/Event.kt)
  and [EventWrapper.kt](https://github.com/Faire/backend/blob/main/core/core-events/core-events-api/src/main/kotlin/com/faire/core/event/EventWrapper.kt)
- [TokenCharGenerator.kt](https://github.com/Faire/backend/blob/main/core/core-ids/src/main/kotlin/com/faire/common/TokenCharGenerator.kt)

## When NOT to write a comment

Just as important as writing the right comments is **deleting comments that add no
information**. A comment that restates what the code already says is noise: it makes
the file longer, it has to be kept in sync with the code, and it dilutes the
high-value comments around it.

Default to **deleting** a comment when any of the following are true:

- **It restates what the next line does.** If the comment paraphrases the code rather
  than explaining the intent or constraint behind it, delete it.

  ```kotlin
  // ❌ Adds nothing
  // Check purchase-order first, then brand-invoice.
  if (purchaseOrderCartChecker.isCartForPurchaseOrder(cartToken) ||
      brandInvoiceCartChecker.isCartForBrandInvoice(cartToken)
  ) {
      return AvailabilityFilter.NONE
  }
  ```

- **The method/class name and its body already convey the meaning.** Multi-paragraph
  KDocs on private helpers are rarely worth keeping. If the helper needs that much
  context to read, rename it instead.

- **The information is already documented elsewhere in scope.** Don't repeat in a
  class-level KDoc what a callee's KDoc, an inline comment, or a unit test already
  explains. The reader will see one of those — pick the most local one.

- **It's a class-level KDoc on a test class.** The class name and the source set
  (`src/test`, `src/componentTest`, `src/integrationTest`) already convey what the
  class is. A `/** Verifies that [Foo].bar(...) returns NONE for X */` preamble is
  noise.

- **It narrates test scaffolding** (e.g. "the mock returns X so that if Y is reached
  the test fails"). The test body already shows this; the reader can follow.

- **It documents an obvious or default behaviour.** "Returns null if no result" is
  conveyed by the nullable return type. "This is a singleton" is conveyed by
  `@Singleton`.

- **It says "TODO" without a ticket and without a deadline.** Either file a ticket and
  link it, or delete the TODO.

When in doubt, delete. A future reader can read the code; an unnecessary comment costs
them attention and trust without giving anything back.

## External resources

- [Stack overflow blog on good comments](https://stackoverflow.blog/2021/12/23/best-practices-for-writing-code-comments/)
