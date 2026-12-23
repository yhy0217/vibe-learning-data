---
name: personal-styleguide
description: >
  Create a personal writing style guide by analyzing a user's writing samples.
  Use this skill whenever someone wants to create, build, or generate a personal
  style guide, writing guide, tone guide, or voice profile. Also trigger when a
  user asks you to learn their writing style, match their voice, write like them,
  or capture how they write. Covers analyzing docs, Notion pages, or pasted text
  to extract patterns, then producing a reusable style guide with concrete rules
  and examples.
metadata:
  id: 371e6883-25c3-4d5f-8190-412bae0170de
  version: 1
  product_area: AI_TOOLS
---

# Personal Style Guide Creator

Build a reusable writing style guide from a person's actual writing samples. The
guide captures voice, tone, structure, punctuation habits, vocabulary
preferences, and explicit rules — then packages everything into a document the
user (or an AI) can reference to produce writing that sounds like them.

## When this skill activates

Trigger phrases include (but aren't limited to):

- "create a style guide for my writing"
- "learn how I write"
- "build a voice profile"
- "I want AI to write like me"
- "capture my writing style"
- "make a tone guide from my docs"

---

## Workflow overview

```text
1. Gather samples  →  2. Analyze patterns  →  3. Collect explicit rules
       ↓                      ↓                         ↓
4. Draft style guide  →  5. Review with user  →  6. Run self-evals
       ↓
7. Refine until user is satisfied
```

---

## Step 1 — Scope the guide and gather writing samples

### First: ask about media scope

Before collecting samples, ask the user whether they want a single guide for
document writing or a multi-medium guide that covers different contexts. People
often write very differently on Slack vs in a PRD vs in an engineering doc, and
a good style guide should reflect that.

Frame the question naturally:

> "Quick question before we start — do you want a style guide just for your
> doc writing (PRDs, specs, memos), or should we also capture how you write on
> Slack, in code reviews, emails, etc.? People often have pretty different
> styles across those, so I can build separate sections for each medium if
> that's useful."

Based on their answer, the guide will have one of two structures:

- **Single-medium** — One set of rules. Simpler. Good when the user mostly
  writes in one context or wants a unified voice.
- **Multi-medium** — A shared "core voice" section plus per-medium sections
  (e.g., "Slack style", "Doc style", "Code review style"). Each medium gets
  its own analysis, rules, and positive/negative examples.

If the user isn't sure, default to multi-medium if they mention writing in
more than one context (e.g., "I write docs and Slack messages"). It's easy to
collapse sections later if the styles turn out to be similar.

### Collect samples per medium

Good style guides need real writing to learn from. For single-medium guides,
aim for **3–10 samples**. For multi-medium guides, aim for **2–5 samples per
medium** — enough to spot patterns within each context.

Ask the user which approach works best for each medium:

1. **Paste directly** — The user copies text into the chat.
2. **Point to files** — The user provides file paths or URLs.
3. **Search Notion** — If the user has Notion connected, offer to search for
   docs they've authored. Use the Notion search tool with a query like their
   name or a topic they write about, then let them pick which docs to include.
   Best for: PRDs, specs, engineering docs, RFCs, memos.
4. **Search Slack** — If the user wants their Slack style captured, offer to
   search for messages they've written. This is often the most revealing source
   for casual/conversational voice. See "Collecting Slack samples" below.
5. **Search for code reviews / PR comments** — If the user writes a lot of
   code review feedback, offer to search GitHub or relevant tools.

When suggesting sources, frame it by medium:

> "For your doc style, want me to search Notion for PRDs and specs you've
> authored? And for Slack, I can search for longer messages or threads you've
> posted — those are great for capturing your conversational voice."

### Collecting Slack samples

Slack messages are a rich source of someone's casual writing voice but require
some filtering — not every Slack message is useful.

**How to search for Slack samples:**

Use the Slack search tools to find messages by the user. Search with the
`from:` modifier and filter for longer messages. Good search strategies:

- Search for the user's messages in team/project channels (not DMs, which may
  be too context-dependent)
- Look for messages with substantial content — announcements, technical
  explanations, updates, opinions. Short "sounds good" or emoji-only messages
  don't help.
- Search terms like "update", "heads up", "proposal", "question", or
  "thinking" in combination with `from:@user` often surface the meatier
  messages.

**What makes a good Slack sample:**

- At least 2–3 sentences long (one-liners don't reveal patterns)
- Written by the user, not quoted/forwarded
- Shows their natural voice (not a copy-paste from a doc)
- Variety: team updates, technical opinions, meeting follow-ups,
  announcements, pushback/disagreement

**Present Slack samples for selection** — don't auto-include everything. Show
the user 5–10 candidate messages and let them pick which represent how they
actually want to sound on Slack.

### What makes a good sample (any medium)

Explain to the user that the best samples are:

- **Authored by them** (not collaborative / heavily edited by others)
- **Representative of that medium** — a Slack message should be a typical
  Slack message, not a doc they pasted into Slack
- **At least a few sentences long** — single sentences don't reveal patterns
- **Varied in purpose within the medium** — for docs: specs, memos, analyses.
  For Slack: updates, opinions, questions, announcements.

If the user provides fewer than 2 samples for any medium, note that the
guide for that medium will be less reliable and suggest adding more later.

---

## Step 2 — Analyze writing patterns

Read every sample carefully. For each, take notes across the dimensions listed
in `references/style-dimensions.md`. Don't rush this step — thoroughness here
is what separates a useful style guide from a generic one.

### Single-medium vs multi-medium analysis

**Single-medium:** Analyze all samples together as one pool. Look for
patterns that repeat across samples.

**Multi-medium:** Analyze each medium separately first, then look for what's
shared across all media (the "core voice"). The analysis has two layers:

1. **Core voice** — Patterns that appear regardless of medium. These are the
   writer's deep stylistic identity: vocabulary preferences, confidence level,
   humor style, contraction usage. If someone uses contractions in both their
   PRDs and their Slack messages, that's core voice.
2. **Per-medium patterns** — Patterns specific to a context. Sentence length
   may be 20 words in docs and 8 words on Slack. Emoji may appear on Slack
   but never in docs. Headings and lists appear in docs but not messages.
   These are medium-specific and should be documented separately.

The goal is to avoid flattening everything into one generic style that doesn't
match any specific context. A blended average of "formal doc" and "casual
Slack" sounds like neither — it sounds like nobody.

### Analysis method

For each sample, identify:

1. **Sentence-level patterns** — Length distribution, structure variety,
   fragment usage, rhetorical questions
2. **Paragraph-level patterns** — Length, transition style, topic-sentence
   habits
3. **Vocabulary fingerprint** — Favorite words/phrases, jargon comfort,
   formality level, contractions
4. **Punctuation inventory** — Do a concrete audit of every punctuation mark
   across all samples. For each mark (em-dash, colon, semicolon, parentheses,
   exclamation point, ellipsis, Oxford comma, quotation marks), record: does
   the user use it at all? How often? In what context? Also record marks that
   are conspicuously absent — if someone writes 10 samples and never uses a
   semicolon, that's a signal. The punctuation section of the guide should be
   a factual inventory of what the user does and doesn't use, not a list of
   generic rules to fill in. Also note bold/italic usage and heading style.
5. **Tone markers** — Humor frequency, directness, hedging language,
   enthusiasm level
6. **Structural habits** — How they open and close pieces, list usage,
   example frequency

For multi-medium guides, tag each finding with which medium it came from.
After analyzing all samples, synthesize in two passes:

- **Within each medium:** What patterns repeat across samples of the same
  type? Those are the style signals for that medium.
- **Across media:** What patterns appear in every medium? Those go in the
  core voice section. What differs? Those go in per-medium sections.

### Positive and negative examples

For every pattern you identify, capture both:

- **Positive example** — A real excerpt from their writing that demonstrates
  the pattern ("sounds like them")
- **Negative example** — A rewritten version of the same excerpt in a style
  that contradicts the pattern ("does NOT sound like them")

These paired examples are the most valuable part of the style guide. They make
abstract rules concrete and give anyone (human or AI) a clear target to aim for
and a clear anti-pattern to avoid.

**Example pair:**

|                 | Example                                                                                                                                                                                                                         |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Positive** ✅ | "Look — this isn't complicated. Ship it, get feedback, iterate."                                                                                                                                                                |
| **Negative** ❌ | "Upon careful consideration, it would appear that the matter at hand is not of significant complexity. It is recommended that the deliverable be deployed, stakeholder input solicited, and subsequent refinements undertaken." |
| **Why**         | The writer favors short declarative sentences, em-dashes for interjections, and direct imperatives. The negative version buries the point in passive hedging.                                                                   |

---

## Step 3 — Collect explicit rules

After you've analyzed the samples, ask the user if there are explicit rules or
preferences they want to enforce — things that may or may not show up in the
samples.

Frame the question with concrete examples so they know what kind of thing you
mean:

> "Before I put the guide together — are there any hard rules you'd like to
> set? For example:
>
> - Punctuation: no em-dashes, always use Oxford comma, etc.
> - Formatting: never use all-caps for emphasis, prefer bullet lists over
>   numbered lists
> - Vocabulary: avoid 'utilize' (just say 'use'), no corporate jargon
> - Tone: never be sarcastic, always address the reader directly
> - Structure: always start with a summary, keep paragraphs under 4 sentences"

Record every explicit rule. These take precedence over patterns found in the
samples — if the user says "no em-dashes" but their samples use em-dashes,
the rule wins.

---

## Step 4 — Draft the style guide

Use `templates/styleguide-template.md` as the structural scaffold. Fill it in
with findings from Steps 2 and 3.

### Multi-medium guide structure

For multi-medium guides, organize the guide with a shared core section followed
by per-medium sections:

```text
1. Quick Reference (all media summary)
2. Core Voice (shared patterns across all media)
3. Doc Style (PRDs, specs, memos, RFCs)
4. Slack Style (messages, threads, announcements)
5. Code Review Style (PR comments, review feedback)
6. [Other media as needed]
7. Explicit Rules
8. Confidence Notes
```

Each per-medium section should have its own:

- Tone description with positive/negative examples from that medium
- Sentence and paragraph patterns specific to that medium
- Vocabulary notes (e.g., emoji and abbreviations for Slack, jargon for docs)
- Punctuation rules that differ from the core

The core voice section captures what's constant: the writer's fundamental
directness, confidence level, humor, and vocabulary preferences. Per-medium
sections capture what shifts: formality, sentence length, structure, and
formatting.

### Drafting principles

- **Concrete over abstract.** Don't say "the writer is informal." Say "the
  writer uses contractions ('don't', 'isn't'), starts sentences with 'So' or
  'Look', and favors 2–3 sentence paragraphs."
- **Always pair rules with examples.** Every guideline gets a positive example
  (✅ "sounds like them") and a negative example (❌ "does NOT sound like
  them"), drawn from or inspired by the actual samples.
- **Quantify when possible.** "Average sentence length: 12 words" is more
  useful than "tends toward shorter sentences."
- **Organize by decision point.** Group rules by the decisions a writer
  actually faces: "How do I start a paragraph?", "Should I use a list here?",
  "How formal should this be?"
- **Note confidence levels.** If a pattern appeared in all 8 samples, say so.
  If it appeared in only 2 of 8, flag it as tentative.

### Handling conflicts

Sometimes samples contradict each other (formal in one doc, casual in another).
When this happens:

1. Note the variation explicitly in the guide
2. Try to explain it (context-dependent? audience-dependent?)
3. Ask the user which version they prefer as the default
4. Record both as valid registers if the user wants range

---

## Step 5 — Review with the user

Present the draft guide and walk through it section by section. Don't just dump
it — highlight the most interesting or surprising findings:

> "One thing I noticed: you almost never use passive voice. In 7 samples, I
> found only 2 passive constructions. That's unusually consistent — worth
> making it an explicit rule."

Ask for feedback:

- "Does this feel accurate?"
- "Anything here that surprises you or feels wrong?"
- "Any rules you'd add, remove, or change?"

Incorporate their feedback and update the guide.

---

## Step 6 — Run round-trip self-evaluation

After the user approves the draft, run the round-trip eval to verify the guide
actually produces writing that sounds like the user. This is the critical step
that separates a "nice document about someone's style" from a "tool that makes
AI write like them."

The core question the eval answers: **If I hand this guide to a cold reader
(human or AI) who has never seen the original samples, can they produce writing
the user would recognize as their own?**

### Round-trip eval process

#### Phase 1 — Set up test prompts

Choose 2–3 short writing prompts that match the user's context. These should be
tasks the user would actually do — not abstract exercises.

Good test prompts by context:

| Writer type      | Test prompt examples                                              |
| ---------------- | ----------------------------------------------------------------- |
| Eng leader       | "Write a Slack message asking the team to review a PR before EOD" |
| Product manager  | "Write the opening paragraph of a feature spec for dark mode"     |
| Technical writer | "Write a troubleshooting section for a 502 gateway error"         |
| Blogger          | "Write an intro paragraph for a post about productivity myths"    |
| Executive        | "Write a 3-sentence update on Q2 pipeline for the board deck"     |

**For multi-medium guides:** Choose at least one test prompt per medium. The
guide should produce noticeably different outputs for "Write a Slack message
about X" vs "Write a doc section about X" — both should sound like the user,
but in the appropriate register for that medium.

#### Phase 2 — Generate paired outputs

For each test prompt, generate **three versions**:

1. **With guide** — Write the response while strictly following every rule in
   the style guide. This is the version you're testing.
2. **Without guide** — Write the same response in a generic professional tone,
   deliberately ignoring the guide. This is the control.
3. **Holdout sample** — Pick a real excerpt from the user's writing samples
   that's closest in topic/format to the test prompt. This is the ground truth.

The holdout sample is essential — it gives you an anchor. Writing produced with
the guide should be closer in style to the holdout than writing produced without
it.

#### Phase 3 — Score the generated writing

Score each generated version (with-guide and without-guide) by checking the
actual text against specific, verifiable criteria derived from the guide. Don't
score impressionistically — check concrete things.

**Eval rubric:**

| Dimension            | Weight | How to check (not vibes — actual verification)                                                                           |
| -------------------- | ------ | ------------------------------------------------------------------------------------------------------------------------ |
| Rule compliance      | 30%    | For each explicit rule: does the output comply? Binary per rule, averaged.                                               |
| Vocabulary match     | 20%    | Count preferred words used vs avoided words used. Check contraction usage. Compare against the vocabulary fingerprint.   |
| Sentence structure   | 20%    | Measure average sentence length. Check fragment usage. Compare opening patterns against the guide's documented patterns. |
| Punctuation fidelity | 15%    | Check em-dash usage, Oxford comma, exclamation points, etc. against documented rules. Each mark is binary pass/fail.     |
| Tone alignment       | 15%    | Compare directness, formality register, and hedge-word frequency against the guide's tone section.                       |

Every check should be answerable by examining the text — not by gut feeling.

#### Phase 4 — Validate that the guide makes a difference

The with-guide version must score meaningfully higher than the without-guide
version. If it doesn't, the guide is too vague or targeting the wrong patterns.

**Scoring:**

- Each dimension is scored 1–10 based on the concrete checks above.
- Weighted total = sum of (score × weight) across all dimensions.
- **Delta** = with-guide weighted total minus without-guide weighted total.

**Interpreting the delta:**

- **Delta > 3** — The guide is working. Generated writing is measurably
  closer to the user's voice.
- **Delta 1–3** — Partial success. Identify which dimensions scored lowest
  and strengthen those sections in the guide.
- **Delta < 1** — The guide isn't adding value. The rules are probably too
  generic. Go back to Step 2 and find sharper patterns.

#### Phase 5 — Style-match test against holdout

This is the highest-signal check. Take the with-guide output and the holdout
sample and ask: **could the same person have written both?**

Check for:

- Same sentence length range (within ±3 words of the holdout's average)
- Same punctuation marks present (em-dashes, semicolons, etc.)
- Same formality register (contractions, jargon, hedging)
- Same structural patterns (list usage, paragraph length, opening style)
- No violations of explicit rules

If the with-guide output would be identifiable as "written by someone else"
next to the holdout, the guide needs more work.

#### Phase 6 — User blind test

Present the with-guide and without-guide versions side by side (labeled A and
B, not "with guide" and "without guide") and ask the user:

> "Which one sounds more like you wrote it? And is there anything in either
> version that feels off?"

Their gut reaction is the ultimate eval. If they consistently pick the
with-guide version, the guide is working. If they can't tell, or they pick the
wrong one, the guide is failing at its primary job.

### Eval output format

Save results to `evals/` in the skill workspace:

```json
{
  "eval_id": 1,
  "prompt": "Write a short email declining a meeting invitation",
  "holdout_sample": "The excerpt from the user's writing used as ground truth",
  "with_guide": {
    "output": "The generated text using the style guide",
    "scores": {
      "rule_compliance": 9,
      "vocabulary_match": 8,
      "sentence_structure": 7,
      "punctuation_fidelity": 9,
      "tone_alignment": 8
    },
    "score_evidence": {
      "rule_compliance": "4/4 explicit rules followed: no exclamation points ✓, Oxford comma ✓, no contractions ✓, data-as-plural ✓",
      "vocabulary_match": "Used 3/5 preferred phrases, 0 avoided words. Contraction-free as required.",
      "sentence_structure": "Avg 14 words/sentence (target: 12–16). No fragments (matches formal register).",
      "punctuation_fidelity": "Em-dash used for aside ✓, Oxford comma present ✓, no exclamation points ✓",
      "tone_alignment": "Formal register maintained. 1 hedge phrase used ('it would be advisable'). Matches measured tone."
    },
    "weighted_score": 8.3
  },
  "without_guide": {
    "output": "The generated text without the style guide",
    "scores": {
      "rule_compliance": 3,
      "vocabulary_match": 4,
      "sentence_structure": 5,
      "punctuation_fidelity": 5,
      "tone_alignment": 4
    },
    "score_evidence": {
      "rule_compliance": "1/4 rules followed. Used exclamation point, used contraction 'don't', used 'data shows'.",
      "vocabulary_match": "Used 0/5 preferred phrases, 2 avoided words ('utilize', 'leverage').",
      "sentence_structure": "Avg 22 words/sentence (target: 12–16). Overlong compound sentences.",
      "punctuation_fidelity": "No em-dashes (writer uses them). Exclamation point present (explicit rule violation).",
      "tone_alignment": "Casual register. 0 hedge phrases (writer uses measured hedging). Too direct for this writer."
    },
    "weighted_score": 4.0
  },
  "holdout_comparison": {
    "avg_sentence_length_delta": 2,
    "shared_punctuation_marks": ["em-dash", "Oxford comma"],
    "formality_register_match": true,
    "explicit_rule_violations": 0,
    "could_same_author": true
  },
  "delta": 4.3,
  "user_preference": null
}
```

### What to do when evals fail

When a dimension scores low on the with-guide version, the fix is always in the
guide — not in the eval:

| Low-scoring dimension | What's wrong with the guide                             | Fix                                                                                                                           |
| --------------------- | ------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| Rule compliance       | Rules are buried or ambiguous                           | Move to a dedicated "Hard Rules" section at the top. Number them.                                                             |
| Vocabulary match      | Fingerprint section is too thin                         | Add more preferred/avoided word pairs. Include full phrases, not just single words.                                           |
| Sentence structure    | Length and pattern descriptions are vague               | Add exact numbers: "avg 12 words, range 5–20, fragments OK for emphasis."                                                     |
| Punctuation fidelity  | Punctuation section is a paragraph instead of a table   | Reformat as a lookup table: one row per mark, with rule + example.                                                            |
| Tone alignment        | Tone section uses subjective labels without calibration | Replace "informal" with specific markers: "starts sentences with 'So', uses 'honestly' as filler, addresses reader as 'you'." |

---

## Step 7 — Iterate and refine

Based on round-trip eval results and user feedback, improve the guide. The key
insight: if the generated writing doesn't match the user's style, the problem is
always in the guide — the eval is just revealing where the guide is weak.

Use the "What to do when evals fail" table in Step 6 to map low-scoring
dimensions back to specific guide sections. Then:

1. Tighten the relevant guide section with more specific rules or examples
2. Re-run the round-trip eval on the same test prompts
3. Compare the new scores to the previous iteration
4. Show the user the new with-guide output next to the previous iteration

Repeat Steps 5–6 until:

- The user says they're happy
- Eval delta is consistently > 3
- The user picks the with-guide version in blind tests
- The with-guide output passes the holdout comparison (same sentence length
  range, same punctuation marks, same register, zero explicit rule violations)

---

## Positive and negative examples of complete style guides

### ✅ Good style guide excerpt (concrete, actionable, paired examples)

> **Sentence length:** Average 11 words. Never exceed 25 words. Favor
> declarative structures.
>
> ✅ "We shipped the fix. Users stopped complaining. Done."
> ❌ "The fix was subsequently deployed to production, after which a notable
> decrease in user complaints was observed."
>
> **Contractions:** Always use contractions in body text. "Don't", "isn't",
> "we'll" — not "do not", "is not", "we will."
>
> ✅ "This won't work if the API isn't responding."
> ❌ "This will not work if the API is not responding."
>
> **Opening lines:** Start with the point. No throat-clearing ("In this
> document, we will explore...").
>
> ✅ "The search index is broken. Here's how to fix it."
> ❌ "As many of you may be aware, there have been recent issues with the
> search functionality that have come to our attention."

### ❌ Bad style guide excerpt (vague, no examples, not actionable)

> **Tone:** Keep it professional but approachable.
>
> **Sentences:** Use a mix of short and long sentences for variety.
>
> **Word choice:** Avoid overly complex vocabulary.

The bad example tells you nothing specific. "Professional but approachable"
could describe a million different writing styles. The good example gives you
a target you can actually hit.

---

## Reference files

- `references/style-dimensions.md` — Complete list of dimensions to analyze,
  with sub-categories and example questions for each
- `templates/styleguide-template.md` — Structural template for the output
  style guide document
