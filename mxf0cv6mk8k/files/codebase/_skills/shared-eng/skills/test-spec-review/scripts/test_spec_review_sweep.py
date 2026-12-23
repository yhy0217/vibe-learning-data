#!/usr/bin/env python3
"""
test_spec_review_sweep.py

Entrypoint for running a batch sweep of "Waiting on review" test specs.

Usage (from Claude Code / Cowork):
    python scripts/test_spec_review_sweep.py [--dry-run] [--spec-url URL]

Options:
    --dry-run      Print reviews to stdout instead of posting to Slack
    --spec-url URL Review a single specific spec by Notion URL

This script is a thin driver. The actual review logic lives in the skill
(SKILL.md + references/). Claude reads this script to understand what a
batch sweep looks like mechanically.

In an agentic context, Claude does not run this script directly — it uses
the MCP tools described in SKILL.md to perform the same steps.
"""

NOTION_DB_VIEW = (
    "https://app.notion.com/p/faire/"
    "0117848f4b8249de99c1ad729d79f344"
    "?v=c400de6fe6a446908f4dcb3820d68d60"
)

SLACK_CHANNEL_ID = "C01JA7CNEFR"  # #test-spec-reviews

REVIEWER_SLACK_IDS = {
    "reviewer_1": "UPBL107HU",  # Brand/Platform reviewer
    "reviewer_2": "U02J35XLMKL",  # Retailer Growth / FD reviewer
    "reviewer_3": "U03GHB7JY5U",  # Brand reviewer
}

# Steps executed by Claude (not runnable Python — pseudocode for the agent):
#
# 1. notion-query-database-view(NOTION_DB_VIEW) → parse JSON, filter status="Waiting on review"
# 2. For each spec:
#    a. web_fetch(spec.url) → read spec content
#    b. web_fetch(spec.eng_spec) → read eng spec
#    c. web_fetch(spec.prd_link) → read PRD (if present)
#    d. web_fetch(spec.designs) → read Figma (if present)
#    e. web_fetch(spec.epic_link) → read JIRA/Linear (if present)
#    f. run_review(spec_content, eng_spec, prd, designs, jira) → findings
#    g. format_review(findings) → review_markdown
#    h. if --dry-run: print(review_markdown)
#       else: slack_send_message_draft(channel=SLACK_CHANNEL_ID, message=review_markdown)
# 3. Print summary: N specs reviewed, M with follow-ups, K LGTM

# Notion DB field mappings (from observed data structure)
FIELD_MAP = {
    "name": "Name",
    "url": "url",
    "status": "Status",
    "eng_spec": "Eng Spec",
    "prd_link": "PRD link",
    "designs": "Designs",
    "epic_link": "Epic link",
    "dre": "DRE",
    "ai_coauthored": "AI Co-authored",
    "created": "Created",
    "testing_party_date": "date:Testing party date:start",
    "launch_date": "date:Launch date:start",
}

STATUS_WAITING = "Waiting on review"
STATUS_COMPLETED = "Review completed"
STATUS_IN_PROGRESS = "In progress"
