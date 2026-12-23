---
references:
  - prd.md
  - frd.md
last_modified_at: { last modified date time }
---

# EDD: {FEATURE_NAME}

**Team:** {TEAM}

---

## Background

{Write 5-20 sentences describing:

1. The status quo that preceded this design
2. Why it is insufficient or problematic
3. Quantified claims that this design improves things

Guidelines:

- Make it accessible to non-experts
- Include concrete metrics (P95 latency, error rates, user counts, GMV impact)
- Cite data sources (analytics, dashboards, support tickets)
- Show business impact, not just technical problems

Good example:
"Currently, brand search uses a basic SQL query with LIKE pattern matching. This results in P95 latency of 800ms, well above our 200ms target. The slow search affects 40% of our daily active retailers (50K users/day), with 30% abandoning search after the first query (15K lost searches/day per analytics). Additionally, the current implementation doesn't support fuzzy matching, causing 20% of searches to return zero results even when similar products exist (10K failed searches/day per support ticket analysis). This design proposes moving to Elasticsearch with fuzzy matching to reduce latency to <200ms and improve result quality, estimated to recover 5K searches/day ($500K GMV/year based on $100 average order value)."

Bad example:
"Search is slow and users don't like it. We should make it faster."}

---

## Codebase Context

{⚠️ CONDITIONAL: Include this section if `.local/EXPLORATION.md` was used during EDD creation.
Delete this section if no exploration was done.

Summarize what exploration found that shapes this design:}

### Existing Patterns Used

{List patterns from EXPLORATION.md that this design follows, with file references.}

- **{PatternName}:** `{file:line_range}` — {how this design follows/extends it}

### Key Constraints from Codebase

{List constraints discovered during exploration that shaped architectural decisions.}

- {Constraint and how it influenced the design}

### Gaps This Feature Fills

{List gaps from EXPLORATION.md that this feature addresses.}

- {Gap description}

---

## Related Docs

- **PRD:** [Link to Product Requirements Document]
- **FRD:** [Link to Functional Requirements Doc]
- **Test Spec:** [Link to Test Specification]
- **Slack Discussion:** [Link to key Slack thread]
- **Research:** [Link to relevant research or analysis]
- **Other:** [Link to related docs]

---

## Impact

### Why are we doing this work?

{Explain the core motivation - what customer problem or business need drives this?}

### What do we expect to gain?

**Customer Perspective:**
{How does this improve the customer experience? Be specific about user value.}

**Engineering Perspective:**
{How does this improve our technical capabilities, maintainability, or efficiency?}

**Culture Perspective:**
{How does this align with Faire's values or improve how we work?}

### What future work does this enable?

{What becomes possible after this? What doors does this open? What follow-on projects depend on this?}

---

## Goals

{List measurable objectives with links to metrics/dashboards where possible.

Each goal should:

- Be specific and measurable
- Include current baseline and target
- Link to dashboard or metric
- Have a timeframe (implicit or explicit)

Examples:

- Reduce P95 search latency from 800ms to <200ms (Link to Datadog metric)
- Improve search result quality: reduce zero-result rate from 20% to <5% (Link to analytics)
- Enable fuzzy matching for 95% of common misspellings (Measured via test suite)
  }

- {Goal 1 with measurement}
- {Goal 2 with measurement}
- {Goal 3 with measurement}

---

## Non-Goals

{Document what you're explicitly NOT doing and why.

This shows:

- You've thought about scope
- You're making intentional trade-offs
- You're preventing scope creep

Each non-goal should have specific rationale explaining why it's out of scope.

Examples:

- Admin tooling for non-engineers to modify search rankings
  → Rationale: Engineering cost ($40K, 4 weeks) exceeds value (only used 1x/month, can be done manually)

- Migration of existing saved searches to new format
  → Rationale: Affects <1% of users (500 total), will address in separate migration doc after validating new system

- Multi-language search support
  → Rationale: Only 2% of traffic is non-English, deferring until we have product clarity on international expansion
  }

- {Non-goal 1 with rationale}
- {Non-goal 2 with rationale}
- {Non-goal 3 with rationale}

---

## Proposed Solution

⚠️ **Architecture Focus:** This section explains WHY/HOW the architecture enables the requirements, NOT the step-by-step workflows.

**Before writing:**

1. Check if FRD already documents this workflow → If yes, DON'T duplicate
2. Focus on technical decisions, not operational steps
3. Explain alternatives considered and rejection rationale

{Provide a high-level description of your approach. Start with the big picture, then break down into components.

Structure:

1. Overview paragraph (1-3 sentences summarizing the approach)
2. Architecture diagram (ASCII art or image link)
3. Component breakdown with details
4. Key technical decisions and rationale

Make it understandable to engineers who aren't domain experts.}

### Overview

{1-3 sentence summary of the technical approach}

### Architecture Diagram

```text
{Provide ASCII art or link to diagram showing:
- Major components
- Data flow
- External integrations
- Key interfaces

Example:
Client App
    ↓
API Gateway (authentication, rate limiting)
    ↓
Search Service
    ↓         ↘
Elasticsearch   PostgreSQL
(search index)  (source data)
}
```

### Design Decisions

{For each major architectural choice, use this template}

⚠️ **Focus on One-Way Doors:** Document decisions that are expensive to reverse (API contracts, DB schemas, service boundaries). See README.md → "One-Way Doors" for guidance.

For each design decision, ask:

- **Is this hard to change after launch?** (multi-repo coordination needed?)
- **Who/what depends on this contract?** (consumers, downstream systems)
- **What's the rollback plan?** (can we safely revert?)

If yes to "hard to change," document:

- Consumer impact analysis
- Backwards compatibility strategy
- Deprecation/versioning plan

---

#### Design Decision: {Component/Technology/Pattern Name}

**Context:** {What problem does this solve? What constraint drove this decision?}

**Decision:** {What approach did we choose?}

**Rationale:** {WHY this approach? What trade-offs did we accept?}

**Alternatives Considered:**

1. **{Alternative 1}**
   - Would have provided: {benefit}
   - Rejected because: {concrete reason with data if available}
2. **{Alternative 2}**
   - Would have provided: {benefit}
   - Rejected because: {concrete reason with data if available}

**Implementation Constraints:**

- {Technical limitation that shapes implementation}
- {Performance/security/operational constraint}

**Integration Points:** {HOW this component connects to others - protocols, data formats}

---

**Categories to consider for design decisions:**

- Component organization (why this service/module structure?)
- Technology choices (why Node.js vs Python? Redis vs Memcached?)
- Data flow patterns (why this protocol/format?)
- State management (why filesystem vs database?)
- Error handling strategy (why this recovery approach?)

**Anti-Pattern:** Don't list components with "Responsibility: Does X" - that duplicates FRD.
**Do:** Explain WHY each component exists and HOW it solves technical constraints.

---

## Domain-Specific Considerations

{⚠️ IMPORTANT: Only include sections relevant to your project. Delete sections that don't apply.

Each section below is conditional - include it only if it's relevant to your design. Don't feel obligated to fill in every section just because it's here.}

---

### Experiment Design

{Include this section if: Your feature can be A/B tested or requires gradual rollout.

Delete this section if: No experimentation needed, instant rollout, or not measurable.}

**A/B Test Design:**

- **Control:** {What's the current experience?}
- **Treatment:** {What's the new experience?}
- **Hypothesis:** {What do we expect to happen and why?}
- **Success Metrics:** {What metrics determine success? Include thresholds.}
- **Rollout Plan:** {How will we gradually roll out? (e.g., 10% → 25% → 50% → 100%)}
- **Duration:** {How long will each stage run before evaluating?}
- **Rollback Triggers:** {What metrics or conditions trigger an automatic rollback?}

**Business Risk Analysis:**

{If NOT A/B testable, explain:

- Why can't we A/B test?
- What's the business risk of full rollout?
- How will we validate success without A/B test?}

---

### Schema/Model Changes

{Include this section if: You're adding/modifying database tables, columns, indexes, or data models.

⚠️ **One-Way Door:** DB schemas are expensive to change. Document migration strategy and rollback plan carefully.

Delete this section if: No database changes, only application logic.}

**Table Changes:**

#### Table: {table_name}

**Change Type:** New Table | Add Columns | Modify Columns | Add Index | Delete

**🔴 Hard-to-Change Elements:**

| Element     | Current   | Proposed              | Why Hard to Change                                          |
| ----------- | --------- | --------------------- | ----------------------------------------------------------- |
| Table name  | N/A (new) | `search_logs`         | Queries hardcode table name across services                 |
| Column type | N/A       | `query TEXT`          | Changing string → enum later requires backfill + validation |
| Foreign key | N/A       | `user_id → users(id)` | Constraint enforces relationship, hard to remove            |
| Index       | N/A       | `idx_user_created`    | Queries depend on index for performance SLA                 |

**Schema:**

```sql
{Exact DDL or schema definition}

Example:
CREATE TABLE search_logs (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES users(id),  -- FK constraint: hard to change
  query TEXT NOT NULL,                         -- Column type: consider extensibility
  results_count INT,
  latency_ms INT,
  created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_user_created ON search_logs(user_id, created_at);  -- Queries depend on this
```

**Rationale:** {Why this structure? Why these indexes?}

**Consumer Analysis:**

- **Which services write to this table?** {List services}
- **Which services read from this table?** {List services}
- **What queries depend on this schema?** {List critical queries}

**Migration Strategy:**

- **Migration Type:** Online (non-blocking) | Offline (downtime required)
- **Backfill Plan:** {How will existing data be populated? Or N/A if new data only}
- **Estimated Duration:** {How long will migration take?}

**🔴 Rollback Strategy:**

- **Can we safely revert?** {yes/no}
- **Rollback procedure:** {e.g., "DROP TABLE search_logs" - safe if no dependencies}
- **What breaks if we rollback?** {List dependencies}
- **Data loss risk:** {Is data recoverable after rollback?}

**What makes this hard to change later?**

{Example:

- Changing `query TEXT` to `query JSONB` later requires:
  1. Add new column `query_json JSONB`
  2. Backfill existing TEXT → JSONB (parse all queries, could fail)
  3. Update all writers to use new column
  4. Update all readers to use new column
  5. Drop old column after validation
     → Timeline: 2-3 weeks, risk of data loss if parsing fails

Better to get column type right now, even if it costs 1 extra day of design.}

**Extensibility Analysis:**

{Consider: Will we need to extend this schema soon? Can we make it more flexible now?}

**Example:**

- Current: `status TEXT` with values "active", "inactive"
- Future-proof: `status TEXT` allowing arbitrary values OR `status ENUM` if set is truly fixed
- Trade-off: Flexibility (TEXT) vs. validation (ENUM) - document the choice

**Downstream Impacts:**

- **Analytics:** {Does this affect data pipelines, ETL, or analytics?}
- **Other Services:** {What other services read/write this data?}
- **Backup/Archival:** {Does this affect backup strategy or retention policies?}

---

### Storage and Caching

{Include this section if: You're introducing caching, changing query patterns, or affecting storage access patterns.

Delete this section if: No caching changes, no storage pattern changes.}

**RDBMS Query Patterns:**

{Describe:

- What queries will be run?
- How often?
- What indexes support them?
- Expected latency}

**Caching Strategy:**

- **What to cache:** {Which data/queries?}
- **Cache type:** {Redis, Memcached, in-memory, CDN?}
- **TTL:** {How long is data cached?}
- **Invalidation:** {How/when is cache invalidated?}
- **Cache miss handling:** {What happens on cache miss?}

**Performance Impact:**

- **Current latency:** {Before caching}
- **Target latency:** {After caching}
- **Expected cache hit rate:** {Percentage}

---

### Backend: Service Location

{⚠️ ALWAYS INCLUDE THIS SECTION per Faire's service extraction strategy.

You must justify which service hosts this feature and why.}

**Service:** {service-name}

**Rationale:**

{Explain:

- Why this service? (use Service Boundaries doc as reference)
- How does this align with service responsibilities?
- Why not the monolith?
- Why not a different service?
- Multi-region considerations if applicable}

**🔴 One-Way Door Analysis:**

**Why this service choice matters:**

- Service ownership is expensive to change (requires extracting code to new service)
- Service boundaries define API contracts (changing boundaries = breaking changes)
- Monolith exceptions accumulate tech debt (harder to extract over time)

**What makes this hard to change later?**

- If we build in monolith: Extracting to service later requires defining new API boundaries, migrating data, coordinating deployments (2-3 month project)
- If we choose wrong service: Moving features between services requires consumer updates across all clients

**Did we consider extensibility?**

- What related features might be built in next 6 months? {List}
- Do they belong in the same service? {yes/no and why}
- Is service boundary clear enough to prevent scope creep? {yes/no}

{If monolith (exceptional case):
**Service:** monolith

**Justification for Monolith:**

- **Status:** Temporary exception
- **Future Service:** {Will be extracted to X service in Q{Y}}
- **Reason for delay:** {Specific blocking dependency}
- **Extraction plan:** {Link to separate doc}
- **Timeline:** {Expected extraction date}
  }

**Service Extraction Alignment:**

{How does this align with Faire's Service Extraction Strategy 2026?}

---

### Search

{Include this section if: You're modifying search indexing, queries, or search infrastructure.

Delete this section if: No search impact.}

**Indexing Impact:**

- **What data is indexed:** {Specify entities/fields}
- **Indexing frequency:** {Real-time, batch, on-demand?}
- **Index size:** {Estimated size and growth}
- **Indexing load:** {CPU/memory impact on indexing service}

**Query Changes:**

- **Query patterns:** {What types of searches are supported?}
- **Query complexity:** {Simple keyword, boolean, fuzzy, etc.}
- **Expected query load:** {Queries per second}
- **Query latency target:** {P50, P95, P99}

**Multi-Region Support:**

{Does search work across regions? Any region-specific considerations?}

---

### APIs

{Include this section if: You're creating new endpoints, modifying existing ones, or changing API contracts.

⚠️ **One-Way Door:** API contracts are hard to change. Document who consumes this API and backwards compatibility strategy.

Delete this section if: No API changes, internal-only changes.}

#### Endpoint: {HTTP Method} {Path}

**Purpose:** {What does this endpoint do?}

**🔴 Consumer Impact Analysis:**

- **Web app:** {How is this endpoint used? What breaks if we change it?}
- **Mobile apps:** {iOS/Android dependency? Release timeline?}
- **Internal services:** {Which services call this? Can they handle changes?}
- **External APIs:** {Any external partners? SLA commitments?}

**Request Schema:**

```json
{
  "field1": "string",
  "field2": 123,
  "field3": {
    "nested": "value"
  }
}
```

**Response Schema (Success - 200):**

```json
{
  "id": "abc-123",
  "data": {
    "field1": "value"
  }
}
```

**Response Schema (Error - 4xx/5xx):**

```json
{
  "error": "ERROR_CODE",
  "message": "Human-readable message",
  "details": {}
}
```

**Authentication:** {Required? What type? JWT, API key, OAuth?}

**Rate Limiting:** {Requests per minute/hour per user/service}

**Breaking Change Prevention:**

{If modifying existing endpoint - this is critical for one-way door analysis:

**Current contract (before):**

```json
{ "status": "active" }
```

**Proposed contract (after):**

```json
{ "status": "active", "status_reason": "approved" } // New optional field - backwards compatible ✅
```

**Migration Plan:**

1. Add new optional field (week 1) - old clients ignore it
2. Clients update to use new field (week 2-4, gradual rollout)
3. Optional: Deprecate old behavior after 95% adoption (week 8+)

**What if we need to remove a field?**

- Mark field as deprecated with comment
- Clients must migrate before removal
- Coordinate timeline: Web (2 days) + Mobile (2 weeks for app store) + Internal services (varies)
  }

**Multi-Region Considerations:**

{Does this API work across regions? Any region-specific behavior?}

**Rollback Strategy:**

- Can we revert to old contract? {yes/no and why}
- What breaks if we rollback? {List dependencies}

---

### Performance

{Include this section if: Your changes affect critical user journeys, P99 latency, or throughput.

Delete this section if: No performance-sensitive changes.}

**Critical Path Analysis:**

- **Journey affected:** {e.g., "Performing a search"}
- **Current performance:** {Baseline metrics}
- **Target performance:** {Goal metrics}
- **Expected performance:** {Estimated after changes}

**Latency Targets:**

- **Current P95:** {X ms}
- **Target P95:** {Y ms}
- **Expected P95:** {Z ms} (based on {benchmarks/estimates})

**Load Testing Plan:**

```text
Scenario: {Describe test scenario}
- Concurrent users: {X}
- Duration: {Y minutes/hours}
- Query mix: {Distribution of request types}
- Success criteria: {P95 < Xms, error rate < Y%}
```

**Scaling Analysis:**

| Growth  | Load        | Infrastructure   | Notes            |
| ------- | ----------- | ---------------- | ---------------- |
| Current | {X req/day} | {Current setup}  | Baseline         |
| 5x      | {Y req/day} | {Required setup} | {Changes needed} |
| 10x     | {Z req/day} | {Required setup} | {Changes needed} |

---

### Monitoring & Maintainability

{Include this section if: You're introducing new services, changing critical paths, or affecting large-scale systems.

Delete this section if: Minimal operational impact.}

**Key Metrics to Track:**

- **Availability:** {Uptime target, how measured}
- **Latency:** {P50, P95, P99 for critical operations}
- **Error Rate:** {Total errors, errors by type}
- **Throughput:** {Requests/second, capacity}
- **Business Metrics:** {Feature-specific metrics}

**Alerting Strategy:**

**Critical Alerts** (Page on-call):

- {Condition 1} → {Alert name}
- {Condition 2} → {Alert name}

**Warning Alerts** (Slack notification):

- {Condition 1} → {Alert name}
- {Condition 2} → {Alert name}

**Logging:**

- **Log level:** {DEBUG, INFO, WARN, ERROR}
- **Structured format:** {JSON with standard fields}
- **Key events to log:** {List important events}
- **PII handling:** {How is sensitive data redacted?}

**Maintainability Considerations:**

{If large-scale project:

- How will this be maintained long-term?
- What documentation is needed?
- What runbooks are needed?
- Knowledge transfer plan?}

---

### Cost

{Include this section if: Your changes have infrastructure cost implications.

Delete this section if: Negligible cost impact.}

**Build Time Costs:**

{If affecting CI/CD:

- Impact on build times
- Cost per build
- Build frequency}

**Infrastructure Costs:**

{If affecting AWS/cloud resources:

- Which services are impacted?
- Cost per service
- Monthly/annual estimates}

**Example:**

```text
Elasticsearch cluster:
- 3 nodes: r5.large instances
- 100GB storage per node
- Estimated: $2K/month = $24K/year

Cost increase: +$24K/year
```

**Cost Justification:**

{Explain ROI:

- What value does this provide?
- GMV increase, efficiency gain, or other benefit?
- Is the cost justified?}

---

### Logging & Analytics

{Include this section if: You're adding analytics events, changing logging, or affecting downstream data systems.

Delete this section if: No analytics/logging impact.}

**Analytics Events:**

#### Event: {event_name}

**When fired:** {What triggers this event?}

**Payload:**

```json
{
  "user_id": "uuid",
  "event_property_1": "value",
  "event_property_2": 123
}
```

**Purpose:** {What is this event used for? What analysis does it enable?}

**Downstream Impact:**

- **S&A Team:** {Does this require S&A sign-off? What reports depend on this?}
- **Data Pipeline:** {Does this affect ETL, data warehouse, or BI tools?}
- **Retention:** {How long is this data retained?}

**Logging Plan:**

- **What to log:** {Key operations, errors, decisions}
- **Log frequency:** {Per request, per batch, etc.}
- **Log volume estimate:** {GB per day}
- **PII handling:** {How is sensitive data handled?}

---

## Alternatives

{Document the alternatives you considered. Include at least 2 alternatives (including the proposed solution).

Each alternative should:

- Describe the approach
- List specific pros (3-5)
- List specific cons (3-5)
- Explain why it was chosen or rejected

⚠️ Avoid strawmen - each alternative should be genuinely plausible.}

---

### Alternative 1: {Title of Approach}

{Description similar to Proposed Solution - what is this approach and how does it work?}

**Pros:**

- {Specific benefit 1}
- {Specific benefit 2}
- {Specific benefit 3}

**Cons:**

- {Specific drawback 1}
- {Specific drawback 2}
- {Specific drawback 3}

**Why chosen/rejected:**

{If this is the proposed solution, explain why it's the best choice.
If rejected, explain the specific reasons and trade-offs that led to rejection.}

---

### Alternative 2: {Title of Approach}

{Description of the alternative approach}

**Pros:**

- {Specific benefit 1}
- {Specific benefit 2}
- {Specific benefit 3}

**Cons:**

- {Specific drawback 1}
- {Specific drawback 2}
- {Specific drawback 3}

**Why rejected:**

{Specific rationale for rejection. Show trade-off analysis.}

---

### Alternative 3: {Title of Approach}

{Optional third alternative if relevant}

**Pros:**

- {Benefit 1}
- {Benefit 2}

**Cons:**

- {Drawback 1}
- {Drawback 2}

**Why rejected:**

{Rationale}

---

## Risks

{Document the biggest technical unknowns and downsides.

For each risk:

- State the risk clearly
- Assess likelihood (High/Medium/Low)
- Assess impact (High/Medium/Low)
- Provide mitigation plan (how to reduce likelihood)
- Provide contingency plan (what if it happens)
  }

### Risk 1: {Risk Name}

**Description:** {What could go wrong? Be specific.}

**Likelihood:** High | Medium | Low

**Impact:** High | Medium | Low

**Mitigation:**
{How will we prevent or reduce the likelihood of this risk?}

**Contingency:**
{If this risk materializes, what's our backup plan?}

---

### Risk 2: {Risk Name}

**Description:** {What could go wrong?}

**Likelihood:** High | Medium | Low

**Impact:** High | Medium | Low

**Mitigation:**
{Prevention strategy}

**Contingency:**
{Backup plan}

---

### Risk 3: {Risk Name}

**Description:** {What could go wrong?}

**Likelihood:** High | Medium | Low

**Impact:** High | Medium | Low

**Mitigation:**
{Prevention strategy}

**Contingency:**
{Backup plan}

---

## Security

{⚠️ REQUIRED: Answer all 4 security screening questions. If any answer is "Yes", submit a security review request.}

### Security Screening Questions

#### 1. Will your project involve net new handling of sensitive data or change data classification?

**Answer:** Yes | No

**Explanation:**

{If Yes, describe:

- What sensitive data? (financial info, PII, auth tokens)
- How will it be handled?
- What's the classification change?

If No, explain why (e.g., "Using existing user_id, already handled securely")}

---

#### 2. Will your project integrate with net new external APIs/third-parties or alter authentication with existing integrations?

**Answer:** Yes | No

**Explanation:**

{If Yes, describe:

- What external service?
- What data is exchanged?
- What authentication mechanism?

If No, explain why (e.g., "Internal service-to-service only")}

---

#### 3. Will your project implement or modify authentication or authorization mechanisms?

**Answer:** Yes | No

**Explanation:**

{If Yes, describe:

- What auth mechanism? (SSO, OAuth2, custom)
- What's changing?
- Who is affected?

If No, explain why (e.g., "Using existing auth, no permission changes")}

---

#### 4. Does your project involve significant changes to data flow, storage, cloud services, or core infrastructure?

**Answer:** Yes | No

**Explanation:**

{If Yes, describe:

- What infrastructure changes?
- What data flow changes?
- What's the scope?

If No, explain why (e.g., "Adding new table only, routine change")}

---

### Security Review Status

{⚠️ If any answer above is "Yes", you MUST request a security review:

- **Security Review Required:** Yes | No
- **Review Request:** [Link to security review request]
- **Expected SLA:** 2 business days
- **Reviewer:** {Assigned security engineer}
- **Status:** Pending | Approved | Changes Requested
  }

---

## Cost Analysis

{Analyze the cost implications of this design. Include AWS costs, LLM costs if applicable, build time costs, and ROI analysis if this is efficiency work.}

### AWS/Infrastructure Costs

{Break down by service:}

Service 1: {AWS Service Name}

- **Resource type:** {Instance type, storage type, etc.}
- **Quantity:** {How many instances, GB, etc.}
- **Cost:** ${X}/month = ${Y}/year

Service 2: {AWS Service Name}

- **Resource type:** {Instance type}
- **Quantity:** {How many}
- **Cost:** ${X}/month = ${Y}/year

**Total Infrastructure Cost:**

- **Current:** ${X}/year
- **Proposed:** ${Y}/year
- **Delta:** +${Z}/year

---

### LLM/AI Costs (if applicable)

{If using AI/LLM services:}

**Model:** {GPT-4, Claude, etc.}

- **Cost per request:** ${X}
- **Expected volume:** {Y requests/month}
- **Monthly cost:** ${Z}

**Token costs:**

- **Input tokens:** ${X}/1K tokens
- **Output tokens:** ${Y}/1K tokens
- **Average request:** {Z input + W output tokens}
- **Cost per request:** ${A}

**Total AI Cost:** ${B}/month = ${C}/year

---

### Build Time Costs (if applicable)

{If affecting CI/CD:}

- **Current build time:** {X minutes}
- **Proposed build time:** {Y minutes}
- **Delta:** +{Z minutes} per build
- **Build frequency:** {N builds/day}
- **Cost impact:** ${A}/month (based on CI/CD pricing)

---

### ROI Analysis

{If efficiency work, show ROI:}

**Time Savings:**

- **Current time spent:** {X hours/week}
- **Proposed time spent:** {Y hours/week}
- **Time saved:** {Z hours/week}

**Cost Savings:**

- **Loaded engineer cost:** ${A}/hour
- **Annual savings:** {Z hours/week} × ${A}/hour × 52 weeks = ${B}/year

**Investment:**

- **Build cost:** ${C} (one-time)
- **Maintenance cost:** ${D}/year (ongoing)
- **Total first-year cost:** ${E}

**ROI:**

- **Year 1 ROI:** ${B} / ${E} = {F}x
- **3-year ROI:** ({B} × 3) / ({C} + {D} × 3) = {G}x

---

### Cost Justification

{Explain why the cost is justified:

- GMV increase
- Efficiency gain
- User experience improvement
- Strategic importance
- Risk reduction
- Competitive advantage}

---

## Rollout Plan

{Define phases/milestones with dependencies and time estimates.

Structure:

1. Internal testing phase
2. Beta user phase (small %)
3. Gradual rollout (increasing %)
4. Full release (100%)

For each phase, specify:

- Scope/percentage
- Duration
- Success criteria
- Monitoring plan
- Rollback triggers}

### Phase 1: Internal Testing

**Scope:** 100% of internal users (eng, QA)

**Duration:** {X days}

**Goal:** {What are we validating in this phase?}

**Success Criteria:**

- {Measurable outcome 1}
- {Measurable outcome 2}

**Monitoring:**

- {What metrics to watch}
- {What dashboards to check}

---

### Phase 2: Beta Users

**Scope:** {X%} of external users

**Duration:** {Y days}

**Goal:** {What are we validating?}

**Selection Criteria:** {How are beta users chosen?}

**Success Criteria:**

- {Measurable outcome 1}
- {Measurable outcome 2}

**Monitoring:**

- {Key metrics to track}
- {Feedback collection plan}

---

### Phase 3: Gradual Rollout

**Scope:** {X%} → {Y%} → {Z%} → 100%

**Duration:** {Increment every X days if metrics OK}

**Increment Plan:**

- Day 1: {X%}
- Day 4: {Y%} (if metrics OK)
- Day 7: {Z%} (if metrics OK)
- Day 10: 100% (if metrics OK)

**Success Criteria:**

- {Metric 1} remains within {threshold}
- {Metric 2} shows improvement
- {Metric 3} is not degraded

**Monitoring:**

- {Real-time metrics}
- {Automated alerts}

---

### Phase 4: Full Release

**Scope:** 100% of users

**Duration:** Monitor for {X days} post-launch

**Success Declaration:** After {X days} of stable metrics

**Post-Launch Monitoring:**

- {Metric 1}
- {Metric 2}
- {Metric 3}

---

## Rollback Plan

{Define how to roll back if goals are not met or unexpected behavior occurs.

Specify:

- What triggers a rollback
- How to execute rollback
- How long it takes
- What cleanup is needed}

### Rollback Triggers

Automatic rollback if any of:

- {Metric 1} exceeds {threshold} for {duration}
- {Metric 2} exceeds {threshold} for {duration}
- {Condition 3}

Manual rollback if:

- {Condition 1}
- {Condition 2}

---

### Rollback Procedure

**Step 1:** {Disable feature flag / revert deployment}

- **Tool:** {Feature flag system, deployment tool}
- **Command:** {Specific command to run}
- **Time to execute:** {X minutes}

**Step 2:** {Verify metrics return to normal}

- **Metrics to check:** {List}
- **Expected recovery time:** {Y minutes}

**Step 3:** {Cleanup}

- **Actions:** {What needs to be cleaned up?}
- **Time required:** {Z minutes}

---

### Rollback Testing

{How will we validate that rollback works?}

- {Test plan for rollback procedure}
- {When will we test it? (before launch)}

---

### Post-Rollback Actions

**Immediate:**

- Post mortem meeting within 24 hours
- Document what went wrong
- Identify root cause

**Before Re-enabling:**

- Fix identified issues
- Test fixes in staging
- Update rollout plan if needed
- Get approval from {stakeholder}

---

## Future Work

{Document out-of-scope work that could be done in the future.

This shows:

- You've thought beyond the immediate project
- You understand the larger context
- You have a vision for evolution

Format:

- What is the future work?
- Why is it out of scope now?
- When might we do it?
- What dependencies or prerequisites?}

### Future Item 1: {Title}

**Description:** {What is this future work?}

**Why out of scope now:** {Rationale for deferring}

**Potential timeline:** {When might we tackle this?}

**Dependencies:** {What needs to happen first?}

**Estimated effort:** {Rough sizing}

---

### Future Item 2: {Title}

**Description:** {What is this future work?}

**Why out of scope now:** {Rationale}

**Potential timeline:** {When?}

**Dependencies:** {Prerequisites}

---

### Future Item 3: {Title}

**Description:** {What is this?}

**Why out of scope now:** {Rationale}

**Potential timeline:** {When?}

---

## Open Questions

{⚠️ Delete this section once all questions are resolved before implementation.

Use this to track unresolved technical questions during the design phase.}

- [ ] **Q1:** {Technical question that needs resolution}
  - **Impact:** {What's blocked by this?}
  - **Owner:** {Who will investigate?}
  - **Due Date:** {When do we need an answer?}
  - **Resolution:** {Answer once resolved}

- [ ] **Q2:** {Question}
  - **Impact:** {Impact}
  - **Owner:** {Owner}
  - **Due Date:** {Date}
  - **Resolution:** {TBD}

---

## Sign-off

{Optional: Track approval from key stakeholders}

- [ ] **Engineering:** {Name} - {Date}
- [ ] **Product:** {Name} - {Date}
- [ ] **Design:** {Name} - {Date}
- [ ] **Security:** {Name} - {Date} (if security review required)
- [ ] **Data/Analytics:** {Name} - {Date} (if analytics impact)
