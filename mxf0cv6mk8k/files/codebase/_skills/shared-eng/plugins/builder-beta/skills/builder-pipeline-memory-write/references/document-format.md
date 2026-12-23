# The `agent-memories` document format

The read path is shipped and live, so the write format is a contract. Everything here was read
out of `packages/internal-apps/refinery/agent/lib/linearAgentMemories.ts` in `Faire/frontend`.
**That file is the authority. Where it disagrees with this page, it wins.**

## What the parser does with a body

`parseMemoryEntries` walks the body line by line and produces one entry per bullet, in document
order.

| Line                  | Effect                                                     |
| --------------------- | ---------------------------------------------------------- |
| `*`, `+`, or `-` item | Ends the previous entry and starts a new one.              |
| Continuation line     | Joined onto the current entry with a single space.         |
| Blank line            | Nothing. A blank line does **not** end an entry.           |
| Heading               | Ends the current entry. A heading above a list is dropped. |
| `---`                 | Ends the current entry, and is stripped. It buys nothing.  |

Each entry is then split on the separator `" · "` — quoted here because the spaces are part of it,
and a markdown formatter trims them out of a bare code span. `parseMemoryEntries` does
`entry.split(" · ")`, so a middle dot with no spaces around it is ordinary text and splits nothing.
The **last** segment is the note and everything before it is prefix, so a real separator inside the
note costs you the front of it, silently.

Sentences that open with an order aimed at the agent's own workflow are deleted from the note. An
entry whose note is nothing but such a sentence disappears whole.

## A worked example

An issue document after two runs. The newest run's entries are the first two.

<!-- prettier-ignore-start -->
```markdown
## Learnings

* 2026-08-31 · review corrected the retry budget · The reviewer rejected reading the retry budget
  from a setting on every poll, because the loop cannot amortise a settings lookup, and asked for
  a `private const val` beside the poller instead. The same reviewer had accepted a per-request
  read in the checkout path, where the read happens once per request rather than once per poll.
* 2026-08-31 · component tests were already red · The widget-puller component tests failed on a
  clean checkout of `green` before this branch existed, so the first red run said nothing about
  this change. A re-run of the one target passed and the branch needed no edit.
* 2026-08-29 · seeding through the fixture is what made the puller test deterministic · The
  `dynamo-fixture-seed` helper writes the item and its version together, so the read path stops
  racing the writer. A test that seeds through the repository instead is the shape that flakes.
* 2026-08-29 · the queue payload is owned by the platform pod · An additive field still needs
  their review, because the older mobile builds still in the field parse the payload strictly and
  treat an unknown field as a parse failure. Additive is safe on the server and unsafe here.
```
<!-- prettier-ignore-end -->

Three things in that example are deliberate.

- The first entry's note **wraps over three lines**. The parser joins them with single spaces, so
  the note comes back whole.
- The first entry records a **disagreement inside one statement**, because a reviewer's rule and
  their own earlier exception are both true. Neither half is dropped.
- The second entry says the tests were already red. It does **not** say "Skip the component tests
  on this branch", which the parser would delete as an order.

## Adding entries at the top with a patch

`save_document` takes either a whole new `content` or a `patch`. A patch cannot drop text it does
not name, so it is the safer call when the only change is new entries at the top.

```json
{
  "id": "<the document id>",
  "patch": [
    {
      "op": "insert_before",
      "anchor": "* 2026-08-29 · seeding through the fixture is what made the puller test deterministic · The",
      "text": "* 2026-08-31 · review corrected the retry budget · The reviewer rejected reading the retry\n  budget from a setting on every poll.\n"
    }
  ]
}
```

Three things decide whether it lands.

- **The anchor is text you copied out of the stored body, and it must appear there exactly once.**
  Not a line number, not an offset. Linear rejects the whole save when the anchor matches zero
  times or more than once. The safest anchor is the first existing bullet's line, copied whole —
  it is unique unless two entries are byte-identical, and then send full `content` instead.
- **The anchor is one line, not a whole wrapped entry.** A bullet whose note wraps is several
  lines in the stored body, and only the first of them is the line you anchor on.
- **`text` ends with a newline**, or your new entry and the anchored bullet run together into one
  entry.

## Nothing checks this against the shipped parser

Worth knowing, because it decides how carefully to read the rules above: no automated test feeds
what this skill writes through the real `parseMemoryEntries`.

A round-trip test against it was written and then dropped. It had to live in `Faire/frontend`,
beside the parser, and there it tested nothing that repository owns: its inputs were hand-written
fixtures of this skill's output, so it would only fail if the parser changed, and frontend CI would
not have run it. See [Faire/frontend#82376](https://github.com/Faire/frontend/pull/82376).

What guards the format instead is the `check_entry_format` assertion in this skill's enactment
suite, which re-implements the parser's bullet joining and separator split rather than calling it.
That is a copy of the contract, so if `linearAgentMemories.ts` changes, nothing here notices. Read
that file when in doubt — it is the authority, and this page is a description of it.
