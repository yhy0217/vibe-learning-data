# EDD Reference Guide

Comprehensive reference for creating Engineering Design Docs (EDDs) following Faire's engineering standards.

**Target:** Under 2000 words, visual (Mermaid diagrams), implementation-ready.

---

## Exploration Integration

Before drafting the EDD, check if codebase exploration has been done:

```bash
ls {spec_dir}/.local/EXPLORATION.md 2>/dev/null
```

**If `EXPLORATION.md` exists** — use it to populate EDD sections:

| EXPLORATION.md section | Maps to EDD section                              |
| ---------------------- | ------------------------------------------------ |
| Existing Patterns      | Design Decisions (precedents, rationale)         |
| Conventions            | Background, Design Decisions (constraints)       |
| Relevant Existing Code | Background (current state), Proposed Solution    |
| Database               | Schema/Model Changes (existing tables to extend) |
| External Services      | Domain-Specific Sections (APIs, integrations)    |
| Gaps                   | Background (what's missing), Proposed Solution   |
| Constraints & Risks    | Risks, Non-Goals (with rationale)                |
| Open Questions         | Open Questions section                           |

Pre-populate Q1 (Current Architecture) with findings from `EXPLORATION.md` rather than asking the user from scratch.

**If `EXPLORATION.md` is absent** — warn the user and proceed with open-ended questions:

```text
⚠️ No codebase exploration found (.local/EXPLORATION.md missing).

EDD will be based on your knowledge of the codebase. For higher accuracy,
consider running /spec-explore first, then /spec-draft edd.

Proceeding with open-ended questions...
```

---

## Core Principles

| Principle                 | Guideline                              | Why                                             |
| ------------------------- | -------------------------------------- | ----------------------------------------------- |
| **Brevity**               | <2000 words (max 3000 for complex)     | Engineers read many docs - concise gets read    |
| **Visual**                | Mermaid diagrams for architecture/flow | One diagram = 3 paragraphs of prose             |
| **Quantified**            | All claims backed by data              | "800ms P95" not "slow"                          |
| **Measurable Goals**      | Link to dashboards, specify targets    | "Reduce P95 from 800ms to <200ms (Datadog)"     |
| **Explicit Non-Goals**    | 2+ with rationale                      | Prevents scope creep, shows thoughtful scoping  |
| **Multiple Alternatives** | 2-3 genuine options, not strawmen      | Demonstrates exploration and trade-off analysis |
| **Conditional Detail**    | Delete irrelevant sections             | Not every project needs every section           |

---

## EDD vs FRD vs PRD

| Artifact | Focus                      | Example Content                                            |
| -------- | -------------------------- | ---------------------------------------------------------- |
| **PRD**  | Why + Goals + Outcomes     | "Increase retailer retention by 15%"                       |
| **FRD**  | What (observable behavior) | "System shall return search results within 500ms (P95)"    |
| **EDD**  | How + Why (architecture)   | "Use Elasticsearch because P95 latency requirement <200ms" |

**Anti-Pattern:** Don't duplicate FRD workflows in EDD. Focus on technical decisions and rationale, not step-by-step user flows.

---

## Background Section (5-20 sentences)

### Structure

1. Current state (what exists today)
2. Problems (what's wrong, quantified)
3. Impact (how many users, business cost)
4. Proposed change (what improves)

### Example

> "Brand search uses SQL LIKE queries, resulting in P95 latency of 800ms (target: <200ms). Affects 50K users/day, 30% abandon after first query (15K lost searches/day). Current approach lacks fuzzy matching, causing 20% zero-result rate (10K failed searches/day per support tickets). Migrate to Elasticsearch to achieve <200ms P95 and <5% zero-result rate, estimated to recover $500K GMV/year."

---

## Goals & Non-Goals

### Goals Format

Each goal must include:

- Specific metric
- Current baseline
- Target value
- Link to dashboard
- Measurement approach

#### Example: Goals

```markdown
- **Reduce search latency**
  - Current: P95 800ms
  - Target: P95 <200ms
  - Metric: [Datadog dashboard](link)
  - Measurement: P95 latency over 7-day rolling window
```

### Non-Goals Format

Each non-goal needs specific rationale:

#### Example: Non-Goals

```markdown
- **Admin tooling for search ranking modifications**
  - Rationale: Engineering cost ($40K, 4 weeks) exceeds value. Used 1x/month, can be handled manually (~15 min). ROI doesn't justify.
```

---

## Proposed Solution

### Structure: Solution

1. Overview (1-2 paragraphs)
2. Architecture diagram (Mermaid)
3. Design decisions (2-4 major choices)
4. Domain-specific sections (conditional)

### Architecture Diagrams

Use Mermaid for all architecture visualization:

```mermaid
graph TB
    Client[Client App] --> Gateway[API Gateway]
    Gateway --> Search[Search Service]
    Search --> ES[(Elasticsearch)]
    Search --> Redis[(Redis Cache)]
```

#### When to use

- Architecture: component diagrams
- Workflows: sequence diagrams
- State: state diagrams
- Timeline: Gantt charts

### Design Decisions Format

**Focus on one-way doors** (hard to change after launch):

- API contracts
- Database schemas
- Service boundaries
- Proto definitions

#### Template

```markdown
#### Design Decision: {Component/Technology Name}

**Context:** {Problem this solves}

**Decision:** {Chosen approach}

**Rationale:** {Why this approach? Trade-offs accepted?}

**Alternatives Considered:**

1. **{Alternative 1}**
   - Would have provided: {benefit}
   - Rejected because: {concrete reason with data}

**One-Way Door Analysis:**

- Who/what depends on this? {List consumers}
- Backwards compatibility plan? {Strategy}
- Rollback strategy? {Procedure}
```

---

## Domain-Specific Sections (Conditional)

Only include sections relevant to your project. Delete the rest.

### When to Include Each Section

| Section                       | Include If                              | Delete If                        |
| ----------------------------- | --------------------------------------- | -------------------------------- |
| **Experiment Design**         | Can be A/B tested or gradual rollout    | Instant rollout, not measurable  |
| **Schema/Model Changes**      | Adding/modifying DB tables/indexes      | No database changes              |
| **Backend: Service Location** | **ALWAYS** (per Faire policy)           | Never - always required          |
| **APIs**                      | Creating/modifying endpoints            | Internal-only changes            |
| **Performance**               | Affects critical journeys, latency SLAs | No performance-sensitive changes |
| **Monitoring**                | **ALWAYS**                              | Never - always required          |

### Schema Changes (One-Way Door)

#### Key Elements to Document

- Table/column names (hardcoded in queries)
- Column types (string→int requires backfill)
- Foreign keys (enforce relationships)
- Indexes (queries depend on them)

#### Template: Schema Changes

````markdown
**Table:** search_logs

**Schema:**

```sql
CREATE TABLE search_logs (
  id UUID PRIMARY KEY,
  user_id UUID REFERENCES users(id),  -- FK: hard to change
  query TEXT,                          -- Consider extensibility
  created_at TIMESTAMP
);
```
````

#### Consumer Analysis

- Writers: {List services}
- Readers: {List services}
- Critical queries: {List}

**Migration:** Online | Offline, {duration estimate}

**Rollback:** {Can we revert? What breaks?}

````markdown
### Backend: Service Location (Always Required)

Must justify which service hosts this feature:

```markdown
**Service:** search-service

**Rationale:**

- Feature is search-related (clear boundary per Service Boundaries doc)
- search-service owns search index and ranking
- No monolith dependencies
- Multi-region compatible

**Aligns with Service Extraction Strategy 2026**
```
````

#### If monolith (exceptional)

- Status: Temporary
- Future service: {Target service, timeline}
- Reason for delay: {Blocking dependency}
- Extraction plan: {Link}

### APIs (One-Way Door)

Critical for backwards compatibility:

```markdown
#### Endpoint: POST /search

#### Consumer Impact

- Web: {Usage, breaking changes impact}
- Mobile: {iOS/Android, release timeline}
- Services: {Which services, update coordination}

**Request/Response Schema:** {JSON}

#### Breaking Change Prevention

- Add fields as optional
- Deprecation timeline if removing
- Coordinate across all consumers
```

---

## Alternatives (2-3 Required)

Each alternative must:

- Be technically plausible (no strawmen)
- Have different trade-off profile
- Include specific pros/cons (3-5 each)
- Explain rejection rationale

### Example: Alternatives

```markdown
### Alternative 1: PostgreSQL Full-Text Search

**Description:** Use PostgreSQL tsvector/tsquery instead of Elasticsearch

**Pros:**

- No new infrastructure ($0 vs $2K/month)
- Simpler operations (one less service)
- ACID transactions

**Cons:**

- Slower (500ms P95 vs 150ms with ES)
- Limited fuzzy matching
- No horizontal scaling

**Rejected:** Speed critical for UX. 500ms doesn't meet <200ms target. Cost justified: $24K/year ES vs $1M/year GMV recovery (40x ROI).
```

---

## Risks

### Template: Risks

```markdown
**Risk:** {What could go wrong}

**Likelihood:** High | Medium | Low
**Impact:** High | Medium | Low

**Mitigation:** {How to reduce likelihood}

**Contingency:** {What if it happens anyway}
```

---

## Security Screening (4 Questions Required)

| Question                               | Answer | If Yes, Explain                 |
| -------------------------------------- | ------ | ------------------------------- |
| 1. Net new handling of sensitive data? | Yes/No | What data? How handled?         |
| 2. External APIs or auth changes?      | Yes/No | Which service? What data?       |
| 3. Auth/authz implementation changes?  | Yes/No | What mechanism? Who affected?   |
| 4. Infrastructure changes?             | Yes/No | What changes? Data flow impact? |

**If any "Yes" → Security review required** (2-day SLA)

---

## Cost Analysis

### AWS/Infrastructure

#### Per Service Breakdown

```markdown
**Elasticsearch Cluster:**

- 3× r5.large: $276/month
- 300GB EBS: $24/month
- Total: $300/month = $3,600/year

**Cost Increase:** +$3,600/year
**ROI:** $1M GMV recovery / $3.6K cost = 278x
```

### ROI for Efficiency Work

**Formula:** `(Time saved × hourly rate × 52 weeks) / Total cost`

```markdown
**Time Savings:** 1.75 hours/week
**Annual Value:** 1.75 × $100 × 52 = $9,100
**Build Cost:** $8,000 + $500/year maintenance
**ROI:** Year 1: 1.07x, Year 2+: 18x
```

---

## Rollout Plan

### Standard Pattern

| Phase                | Scope               | Duration        | Criteria                     |
| -------------------- | ------------------- | --------------- | ---------------------------- |
| **Internal Testing** | 100% internal users | 3-5 days        | Catch obvious bugs           |
| **Beta**             | 5-10% external      | 1 week          | Validate with real traffic   |
| **Gradual**          | 25% → 50% → 75%     | 2 weeks         | Increment if metrics healthy |
| **Full Release**     | 100%                | Monitor 30 days | Success declaration          |

### Rollback Triggers

#### Automatic

- Error rate >2% for 5 minutes
- P95 latency >500ms for 5 minutes

#### Manual

- Customer complaints spike
- Critical bug discovered

#### Procedure

1. Disable feature flag (<60 seconds)
2. Verify metrics return to baseline
3. Capture diagnostics
4. Schedule post-mortem

**Target:** <5 minutes from trigger to restoration

---

## Validation Checklist

See `validation.md` for complete checklist. Key items:

- [ ] Background quantified (5-20 sentences, data-backed)
- [ ] Goals measurable with dashboard links
- [ ] Non-goals (2+) with rationale
- [ ] Architecture diagram included
- [ ] Alternatives (2-3) with genuine trade-offs
- [ ] Security screening complete
- [ ] Cost analysis included
- [ ] Rollout plan defined
- [ ] Service location justified
- [ ] Word count <2000 (max 3000)

---

## Common Pitfalls

### Avoid

- ❌ >2000 words (verbose, poor reviewability)
- ❌ Duplicating FRD workflows
- ❌ Vague background ("search is slow")
- ❌ Unmeasurable goals ("improve UX")
- ❌ No non-goals (shows poor scoping)
- ❌ Strawman alternatives
- ❌ Including all domain sections (delete irrelevant)

### Do

- ✅ <2000 words (reviewable in 30-45 min)
- ✅ Mermaid diagrams for structure
- ✅ Quantify everything with data
- ✅ Explain architectural decisions (WHY/HOW)
- ✅ Focus on one-way doors
- ✅ Delete irrelevant sections

---

## Templates & Additional References

- **Template:** `template.md`
- **Questions:** `questions.md`
- **One-Way Doors:** `one-way-doors.md` (detailed guidance)
- **Validation:** `validation.md` (comprehensive checklist)
