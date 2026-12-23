# Mode C: building a net-new trigger

Used by `taktile-xp-trigger` Step 6.

The design is the approved **Proposed approach** of **When they're sent to Taktile**, as it reads now
(shared contract, **Approval**). Only an approved doc counts: a draft approach, or one with an
unresolved comment thread on it, is still being worked out, so STOP. Check the approach against every
item below. **If any item is missing, vague, or open to two readings, STOP.** Quote the gap, write
the question for Ops and the Eng reviewer to settle in the doc (a comment or an edit), and change
nothing. Never pick an answer on their behalf, even an obvious one.

1. **Hook location**: module, class, method, and the branch inside it.
2. **Fire condition**: the exact predicate, including what must _not_ fire it (for example, comments
   our own robot user writes).
3. **Transaction context** at the hook. A publish inside a read-write transaction is fine:
   `RealJobPublisher` sends it only if the transaction commits.
4. **Job payload**: every field and where its value comes from.
5. **Publish-site gate**: whether the hook checks the XP bucket first.
6. **Re-entry**: keep the 24-hour per-type guard, or name another window.
7. **Who can fire it**: for a trigger a person causes, which users or roles count.
8. **Build dependencies**: any `BUILD.bazel` dependency the hook's module gains.
9. **Handler differences** from Step 3b, or "none".
10. **The test**: which test class and level asserts the publish and the non-publish cases.

When the design is complete, build layers 4 and 5 as in Steps 2 and 3, then put only the hook the
approach describes, plus its test, in layer 6. If the design needs a new API endpoint, event
consumer, scheduled task, database change or frontend work, STOP: Eng builds that, and this skill
wires the job to it afterwards.
