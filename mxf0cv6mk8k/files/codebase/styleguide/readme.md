# Faire Style Guide

The goal for this document is to be a guide for new users and a reference for existing
users. To that goal it should be concise and up-to-date.

## Use

The most common form of usage for this repo will be as a point of reference when
reviewing code, generally in the form of links to the relevant section.

The second most common use should be to surface and settle debates on coding patterns.

## Discuss

The general iterative approach to fleshing out the styleguide is as follows.

![Styleguide flow diagram showing the iterative process of creating and updating style rules](static/styleguide-flow.png)

One possible approach:

- Starts with a disagreement (in PR or IRL)
- If the conversation is good create PR with link to conversation
  - suggested to use GitHub GUI for editing as low weight PR creation tool

feels lighter-weight to start with but ends up having more steps

Another:

- Starts with a disagreement (in PR or IRL)
- Make one line PR
- Flesh out PR based on discussion

Everything contained in a single PR

## What makes a good rule

### Examples of good styleguides

- [Google Style Guides](https://github.com/Google/styleguide)
- [Google Lisp Style Guide](https://google.github.io/styleguide/lispguide.xml#Meta-Guide)

What we want:

- Optimized for the reader
- Each rule needs to pull its own weight
  - addressing areas that cause confusion, are ambiguous, or questionable
- enforceable (can be summarized as a rule)
- Rules where we've reached consensus

What we don't want:

- rules that can be automated (detekt, ktlint, etc)
- common language or framework knowledge or best practices outlined in their
  documentation

What makes a good rule:

- Framed in the positive (more Do's than Don't)
- The why of a rule is important
- opposing views and their pros and cons
- examples and code snippets (good, bad)

## Enforcement

Where automatable, the styleguide should be enforced by detekt rules.
This ensures that reviewer time isn't wasted on reviewing styles a script can spot, and
instead spent on reviewing logic.
When a rule is automated remove it from this styleguide to reduce reading time and the
cognitive load of reviewers.
