# Which waiver level fits?

The folder-level relaxations (low risk for everyone, or for one team) apply only to PRs Faire Review approved and the risk assessment rated low. The opt-out holds against them, but PR-wide waivers can still drop it, because it is not `overridable: false`. The exceptions to the low-risk rule are any risk, the docs waiver that needs only AI approval, and the rubber stamps, which rely on a bot author or a check instead. Nothing relaxes SOX-scoped code. Walk the chart for the area you are configuring, then copy the example named in the leaf from the reference beside it.

```mermaid
flowchart TD
    Start([A rule for a code area]) --> Sox{Is the area SOX-scoped?}
    Sox -->|Yes| Lock[Locked approval<br/>required-approvals: nothing beneath it can override]
    Sox -->|No| Fit{Could a bad change go undetected,<br/>uncontained or unfixable by a revert?}
    Fit -->|Yes| Out[Opt out<br/>required-approvals: opt a folder out]
    Fit -->|No| Prod{Does the code ever reach production?}
    Prod -->|Never: prototypes, personal folders| Any[Any risk<br/>required-approvals: any risk]
    Prod -->|Yes| Scope{Is the case a kind of PR,<br/>not a folder?}
    Scope -->|No, a folder| Who{Who can merge low-risk,<br/>AI-approved PRs alone?}
    Who -->|Anyone in the repo review group| Everyone[Low risk, everyone<br/>required-approvals]
    Who -->|Only my team| Rest{Must my team approve<br/>outside changes?}
    Rest -->|Yes| TeamA[My team only, we review the rest<br/>required-approvals]
    Rest -->|No| TeamB[My team only, anyone reviews the rest<br/>required-approvals]
    Scope -->|Yes| Left{Who must still approve?}
    Left -->|The owner and one reviewer| Two[Waiver, two humans<br/>waivers: two humans left]
    Left -->|The owner only| One[Waiver, one human<br/>waivers: one human left]
    Left -->|No human| Who2{What vouches for the PR?}
    Who2 -->|A named bot wrote it| Stamp[Rubber stamp by author<br/>waivers]
    Who2 -->|A check from a named reporter| Gate[Rubber stamp gated on a check<br/>waivers]
```

How many humans each level leaves:

| Level        | Humans                                      | How                                                                                                        |
| ------------ | ------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| Default      | 2: the owner and one reviewer (`any-human`) | No waiver.                                                                                                 |
| One human    | 1: the owner only                           | `any-human: false` for a folder (add `false` for any team key to drop), or a waiver with `approvals: all`. |
| Rubber stamp | 0                                           | A waiver with `rubber_stamp: true`, which owns the PR as the bot.                                          |

The owner is the author, or on a bot or agent PR its human assignees, who must each approve. A bot is on no team, so a rule keyed on `authors` of a team never relaxes a bot PR. `approvals: all` and a folder entry with `any-human: false` drop `any-human` but not that assignee rule; only a rubber stamp does.
