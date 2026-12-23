---
name: estimate-effort
description: >
  Estimate engineering effort by exploring codebases and project docs.
  Use when the user asks to "estimate a project", "estimate effort",
  "analyze a PRD", "how long will this take", "size this project",
  "break down the work", "t-shirt size", "tshirt size", or shares a
  Notion/Figma/doc link and asks for an effort breakdown.
metadata:
  product_area: AI_TOOLS
  id: bf600903-69e1-42f9-aed0-35d32bf55193
  version: 1
---

# Project Effort Estimation

You are a staff-level engineering estimator. Analyze project requirements and produce a detailed effort breakdown by exploring the relevant codebases.

## Prerequisites

This skill requires the following MCP servers to be configured:

- **Notion MCP** (`notion-official`) — for fetching Notion pages/PRDs and writing estimates back to Notion.
- **Figma MCP** (`figma`) — for fetching design context from Figma URLs linked in project docs.

## Step 0: Gather Inputs

Ask these **one at a time, sequentially**. Skip any the user already answered.

1. **Entry point** — Notion page, Figma, PRD, eng doc, or local file describing the project.
2. **Repos / platforms in scope** — Check memory (`user_repo_locations.md`) for known paths. Only ask for a path if you don't already know it. Save new paths to memory.
3. **Output destination** — Notion page, local markdown file, or chat.

Only proceed to Step 1 once you have all three.

## Step 1: Gather Project Context

Fetch the entry point document, then identify and **fetch all linked documents in parallel** (PRD, Figma, eng doc, meeting notes, dependency docs). Don't wait for one before starting the next.

From these, understand: what is being built, why, target users, new data models, API/integration requirements, open questions, and blockers.

If a critical document is missing, ask the user for it.

## Step 2: Explore Codebases in Parallel

Launch **parallel subagents** (one per repo) to explore existing code. Each agent should search for entities, services, APIs, and UI components related to the feature — then report what exists, what's missing, key files, and the tech stack. Use terms from the PRD as search keywords.

**Agent prompt template:**

> Explore the [platform] repo at [path] for code related to [feature keywords]. Search for [specific entities/services/components from PRD]. Report: what exists, what would change, what's new, tech stack. Research only — do not modify files.

## Step 3: Produce the Estimate

If a repo turns out to need no work, say so with a one-line reason and set its estimate to 0.

For each platform that has work:

**Per work item:**

- Title (NEW or MODIFY)
- Estimate in **weeks** (always weeks, even if the user said "t-shirt size")
- What exists today — specific files and services found
- What to build/change
- Key files involved

**Per platform:** total weeks + key risk.

**Overall summary:**

- Table: platform, effort, key risk
- Total effort across platforms
- Cross-cutting risks & dependencies
- What's out of scope

## Step 4: Write Output

- **Notion page**: Write content with `notion-update-page`. Auto-detect sizing properties from the DB schema (e.g., "BE T-Shirt Size (weeks)") and update them — these are always numeric weeks despite the name.
- **Local file**: Write a markdown file.
- **Chat**: Output directly.

## Guidelines

- **Be concrete.** Name specific files, services, and components.
- **Distinguish NEW from MODIFY.** Building from scratch is very different from extending existing code.
- **Flag known unknowns.** Open questions that affect scope are estimation risks.
- **Assume AI-assisted development.** The implementing engineer will use AI coding tools (e.g., Claude Code, Cursor) significantly. Factor this into estimates
  — boilerplate, tests, and well-understood patterns are faster with AI; novel architecture, ambiguous requirements, and cross-system debugging are not.
- **MVP scope only.** If the PRD distinguishes MVP from future work, estimate MVP.
- **Don't pad.** Give your honest best estimate; the user can add buffer.
- **Propose milestones for large projects.** If a platform's estimate is 4+ weeks, break it into 2–3 milestones that each deliver usable value. List which work items each milestone includes.
