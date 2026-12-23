---
name: edd-completeness
artifact: edd
description: Semantic validation for EDD completeness and quality
---

# EDD Completeness Validation

## Your Task

You are validating an Engineering Design Document (EDD) against Faire's EPDD standards. The EDD defines **how** the system will be built to satisfy the functional requirements (what) and deliver on the objectives (why).

**Input:** Path to EDD file (and optionally FRD/PRD for alignment checking)
**Output:** List of issues with severity, recommendations, and line numbers

---

## Validation Dimensions

### 1. Architecture Overview (CRITICAL)

**What to check:**

- ✓ Has clear system architecture description (200+ words or diagram)
- ✓ Identifies major components/services
- ✓ Explains how components interact
- ✓ Justifies architectural decisions
- ✓ Addresses scalability, reliability, and maintainability

**Quality questions to ask:**

1. Would a new engineer understand the system structure from this?
2. Are architectural decisions justified (why this approach vs alternatives)?
3. Does architecture support the functional requirements?
4. Are trade-offs explicitly discussed?

**Examples of issues:**

```text
❌ Bad: "We'll use microservices" (no justification or detail)
✓ Good: "Architecture: 3-tier microservices
  - Frontend: React SPA (for rich interactivity, PRD requirement)
  - API Layer: Node.js services (GraphQL for flexible querying)
  - Data Layer: PostgreSQL (ACID for payment transactions)

  Decision: Microservices over monolith because:
  - Need independent scaling (search vs checkout have 10x traffic difference)
  - Team can work in parallel (frontend, backend, data teams)
  - Trade-off: Added complexity (monitoring, deployment) acceptable for team size (12 engineers)"

❌ Bad: "Client-server architecture" (too generic)
✓ Good: "Architecture: Event-driven with CQRS
  - Command side: Write operations go to PostgreSQL
  - Query side: Read-optimized views in Elasticsearch
  - Events: Kafka for async communication between services

  Rationale: Search queries 100x more frequent than updates (PRD metrics). Separate read/write paths to optimize each independently."
```

**Issue severity:**

- 🚨 **CRITICAL:** No architecture section or architecture too vague to implement
- 🚨 **CRITICAL:** Architecture doesn't support functional requirements
- ⚠️ **MAJOR:** No justification for architectural decisions
- ⚠️ **MAJOR:** Missing discussion of trade-offs
- 💡 **MINOR:** Architecture could be more detailed or include diagrams

---

### 2. API Contracts (CRITICAL)

**What to check:**

- ✓ Has 1-10 API endpoint definitions
- ✓ Each API has: method, path, request format, response format
- ✓ Request/response schemas are specific (not "TBD")
- ✓ Error responses are defined
- ✓ Authentication/authorization approach specified
- ✓ APIs map to functional requirements

**Quality questions to ask:**

1. Can frontend developers implement against these APIs?
2. Are request/response formats specific (types, required fields)?
3. Are error cases handled (400, 401, 404, 500)?
4. Is authentication approach clear?

**Examples of issues:**

```text
❌ Bad: "GET /api/search" (no details)
✓ Good:
  "API: Search Products
   Method: GET
   Path: /api/v1/products/search

   Query Parameters:
   - q: string (required) - Search query
   - category: string (optional) - Filter by category
   - limit: integer (optional, default: 20, max: 100)
   - offset: integer (optional, default: 0)

   Response 200:
   {
     "results": [
       { "id": "string", "name": "string", "price": number, "image_url": "string" }
     ],
     "total": number,
     "has_more": boolean
   }

   Response 400: { "error": "Invalid query parameter", "details": string }
   Response 500: { "error": "Internal server error" }

   Auth: Requires Bearer token in Authorization header
   Rate Limit: 100 requests/minute per user"

❌ Bad: "POST endpoint for orders"
✓ Good:
  "API: Create Order
   Method: POST
   Path: /api/v1/orders

   Request Body:
   {
     "items": [
       { "product_id": "string", "quantity": number (min: 1) }
     ],
     "payment_method_id": "string",
     "shipping_address_id": "string"
   }

   Response 201:
   {
     "order_id": "string",
     "status": "pending_payment",
     "total": number,
     "created_at": "ISO 8601 timestamp"
   }

   Response 400: { "error": "Invalid request", "validation_errors": [...] }
   Response 402: { "error": "Payment failed", "reason": string }

   Idempotency: Accepts Idempotency-Key header for retry safety"
```

**Issue severity:**

- 🚨 **CRITICAL:** No API contracts defined
- 🚨 **CRITICAL:** API contracts missing request/response formats
- ⚠️ **MAJOR:** APIs don't map to functional requirements
- ⚠️ **MAJOR:** Error responses not defined
- ⚠️ **MAJOR:** Authentication/authorization not specified
- 💡 **MINOR:** APIs could include more details (rate limits, caching, versioning)

---

### 3. Data Model (CRITICAL)

**What to check:**

- ✓ Has clear data model (entities, fields, relationships)
- ✓ Identifies primary entities (5-15 typically)
- ✓ Shows relationships (1:1, 1:many, many:many)
- ✓ Defines key fields and types
- ✓ Addresses data consistency and integrity

**Quality questions to ask:**

1. Are all entities needed to support functional requirements present?
2. Are relationships between entities clear?
3. Are field types specific (not just "string")?
4. Is data consistency approach defined (ACID, eventual consistency)?

**Examples of issues:**

```text
❌ Bad: "Database with tables for products and orders"
✓ Good:
  "Data Model: PostgreSQL (ACID for payment transactions)

  Entity: Product
  - id: UUID (PK)
  - name: string (max 255, indexed)
  - sku: string (unique, indexed)
  - price: decimal(10,2)
  - inventory_count: integer
  - category_id: UUID (FK to Category)
  - created_at: timestamp
  - updated_at: timestamp

  Entity: Order
  - id: UUID (PK)
  - user_id: UUID (FK to User, indexed)
  - status: enum('pending', 'paid', 'shipped', 'delivered')
  - total: decimal(10,2)
  - created_at: timestamp (indexed)
  - updated_at: timestamp

  Entity: OrderItem
  - id: UUID (PK)
  - order_id: UUID (FK to Order, indexed)
  - product_id: UUID (FK to Product)
  - quantity: integer (min: 1)
  - price_at_time: decimal(10,2) - Snapshot price at purchase

  Relationships:
  - Order has many OrderItems (1:many)
  - OrderItem references Product (many:1)
  - User has many Orders (1:many)

  Consistency: ACID transactions for order creation (atomic: create order + order items + update inventory)"

❌ Bad: "Store data in database"
✓ Good:
  "Data Model: Hybrid storage strategy
  - Transactional data: PostgreSQL (orders, payments)
  - Product catalog: Elasticsearch (optimized for search)
  - Session data: Redis (TTL 24 hours)
  - Images: S3 with CloudFront CDN

  Sync strategy: Change Data Capture (CDC) from PostgreSQL to Elasticsearch
  Consistency: Eventual consistency for search (acceptable 1-2 second lag per PRD)"
```

**Issue severity:**

- 🚨 **CRITICAL:** No data model defined
- 🚨 **CRITICAL:** Data model incomplete (missing entities needed for FRD requirements)
- ⚠️ **MAJOR:** Relationships between entities unclear
- ⚠️ **MAJOR:** No discussion of data consistency approach
- 💡 **MINOR:** Field types could be more specific or add constraints

---

### 4. Non-Functional Requirements (MAJOR)

**What to check:**

- ✓ Performance targets defined (latency, throughput, capacity)
- ✓ Scalability approach specified (horizontal, vertical, auto-scaling)
- ✓ Reliability targets defined (uptime, error rates)
- ✓ Security approach specified (authentication, authorization, encryption)
- ✓ Observability plan (logging, metrics, tracing)
- ✓ Each NFR is measurable and testable

**Quality questions to ask:**

1. Are NFRs specific and measurable (not "fast" but "< 200ms p95")?
2. Do NFRs support FRD requirements and PRD metrics?
3. Can these be tested and verified?
4. Is approach for achieving each NFR defined?

**Examples of issues:**

```text
❌ Bad: "System should be fast and reliable"
✓ Good:
  "Performance:
   - API latency: < 200ms p95, < 500ms p99
   - Search results: < 150ms p95
   - Page load: < 2s Time to Interactive

   Approach:
   - CDN for static assets (CloudFront)
   - API response caching (Redis, 5-minute TTL)
   - Database query optimization (indexes on high-traffic queries)"

❌ Bad: "Highly available"
✓ Good:
  "Reliability:
   - Uptime: 99.9% (43 minutes downtime/month acceptable)
   - Error rate: < 0.1% for API requests
   - Data durability: 99.999999999% (S3 standard)

   Approach:
   - Multi-AZ deployment (AWS us-east-1a, us-east-1b)
   - Auto-healing: Kubernetes restarts failed pods
   - Database: PostgreSQL with read replicas (1 write, 2 read)
   - Graceful degradation: Show cached results if search is down"

❌ Bad: "Secure system"
✓ Good:
  "Security:
   - Authentication: OAuth 2.0 with JWT tokens (15-minute expiry)
   - Authorization: Role-based access control (RBAC)
   - Data at rest: AES-256 encryption for PII
   - Data in transit: TLS 1.3 for all connections
   - Secrets management: AWS Secrets Manager
   - Compliance: PCI DSS Level 1 for payment data

   Threat model:
   - SQL injection: Parameterized queries, ORM (Sequelize)
   - XSS: Content Security Policy, input sanitization
   - CSRF: SameSite cookies, CSRF tokens"
```

**Issue severity:**

- ⚠️ **MAJOR:** No non-functional requirements defined
- ⚠️ **MAJOR:** NFRs not measurable (vague terms like "fast", "reliable")
- ⚠️ **MAJOR:** No approach specified for achieving NFRs
- ⚠️ **MAJOR:** Missing critical NFR categories (performance, security, or observability)
- 💡 **MINOR:** NFRs could be more comprehensive or add monitoring strategy

---

### 5. Integration Points (MAJOR)

**What to check:**

- ✓ All external dependencies identified (3rd party APIs, services)
- ✓ Integration approach specified for each dependency
- ✓ Failure modes addressed (what happens if dependency is down)
- ✓ Rate limits and quotas documented
- ✓ Authentication method for each integration

**Quality questions to ask:**

1. Are all external systems that we depend on identified?
2. Is failure handling specified (timeouts, retries, fallbacks)?
3. Are rate limits understood and handled?
4. Is there a plan for testing integrations?

**Examples of issues:**

```text
❌ Bad: "Integrates with Stripe for payments"
✓ Good:
  "Integration: Stripe Payment Processing
   API: Stripe v2023-10
   Authentication: API key (stored in AWS Secrets Manager)

   Endpoints used:
   - POST /v1/payment_intents (create payment)
   - GET /v1/payment_intents/:id (check status)

   Rate limits: 100 requests/second (well below our peak of 20/sec)

   Failure modes:
   - Timeout: 5 seconds, then show 'Payment processing, please wait' UI
   - Rate limit: Exponential backoff, max 3 retries
   - Hard failure: Store order as 'pending_payment', async retry queue

   Testing: Stripe test mode for dev/staging, webhooks for payment status"

❌ Bad: "Uses third-party search"
✓ Good:
  "Integration: Elasticsearch (self-hosted)
   Version: 8.x
   Cluster: 3 nodes (search, catalog-write, catalog-read)

   Data sync: Change Data Capture from PostgreSQL
   - Tool: Debezium
   - Latency: < 2 seconds typical

   Failure modes:
   - Elasticsearch down: Serve from Redis cache (last 1000 queries)
   - Sync lag > 30 seconds: Alert ops team
   - Full outage: Degrade to basic SQL search (slower but functional)

   Monitoring: Cluster health check every 30 seconds"
```

**Issue severity:**

- ⚠️ **MAJOR:** External dependencies not identified
- ⚠️ **MAJOR:** No failure handling for critical dependencies
- 💡 **MINOR:** Integration details could be more comprehensive

---

### 6. Deployment and Operations (MAJOR)

**What to check:**

- ✓ Deployment strategy specified (blue-green, canary, rolling)
- ✓ Infrastructure requirements defined (servers, databases, storage)
- ✓ Monitoring and alerting approach defined
- ✓ Rollback strategy specified
- ✓ Database migration strategy (if schema changes)

**Quality questions to ask:**

1. Is deployment strategy safe (can we rollback)?
2. Are infrastructure requirements quantified (CPU, memory, storage)?
3. Is monitoring strategy comprehensive (health checks, metrics, logs)?
4. How will we know if deployment is successful or needs rollback?

**Examples of issues:**

```text
❌ Bad: "Deploy to AWS"
✓ Good:
  "Deployment: Kubernetes on AWS EKS
   Strategy: Rolling deployment (25% at a time)

   Infrastructure:
   - API pods: 4 replicas, 2 vCPU / 4GB RAM each
   - Worker pods: 2 replicas, 4 vCPU / 8GB RAM each
   - Database: RDS PostgreSQL db.r5.xlarge (4 vCPU, 32GB RAM)
   - Cache: ElastiCache Redis cache.r5.large (2 vCPU, 13GB RAM)

   Auto-scaling:
   - Scale API pods 4-12 based on CPU > 70%
   - Scale workers 2-8 based on queue depth > 100

   Rollback: Automatic rollback if error rate > 1% for 5 minutes

   Database migrations: Liquibase, run before deployment
   - Backward compatible migrations only
   - Rollback scripts required for each migration"

❌ Bad: "Monitor the system"
✓ Good:
  "Monitoring: Datadog for metrics, logs, traces

   Key metrics (with alerts):
   - API latency p95 > 500ms → Page ops team
   - Error rate > 0.5% → Page ops team
   - Database connections > 80% → Warn ops team
   - Disk usage > 85% → Warn ops team

   Health checks:
   - /health endpoint: Returns 200 if DB and cache reachable
   - Check every 10 seconds
   - 3 failures → Remove from load balancer

   Logging:
   - All API requests logged (request ID for tracing)
   - Error logs include stack trace
   - Retention: 30 days CloudWatch Logs

   On-call rotation: PagerDuty, 24/7 coverage"
```

**Issue severity:**

- ⚠️ **MAJOR:** No deployment strategy specified
- ⚠️ **MAJOR:** No monitoring or alerting approach
- 💡 **MINOR:** Infrastructure requirements not quantified
- 💡 **MINOR:** Rollback strategy not defined

---

### 7. Technical Decisions and Trade-offs (MAJOR)

**What to check:**

- ✓ Key technical decisions are documented
- ✓ Each decision has rationale (why this choice)
- ✓ Alternatives considered are mentioned
- ✓ Trade-offs are explicit (what we gain/lose)

**Quality questions to ask:**

1. Are major technical choices justified?
2. Were alternatives considered?
3. Are trade-offs clearly articulated?
4. Would team understand why decisions were made?

**Examples of issues:**

```text
❌ Bad: "We're using React"
✓ Good:
  "Decision: React for frontend

   Rationale:
   - Team expertise (all 4 frontend engineers know React)
   - Component reusability (design system requirement)
   - Rich ecosystem (Recharts for analytics, React Query for data)

   Alternatives considered:
   - Vue: Lighter but team would need training
   - Svelte: Better performance but smaller ecosystem

   Trade-offs:
   - Pro: Fast development, good hiring pool
   - Con: Larger bundle size (mitigated with code splitting)"

❌ Bad: "Using microservices"
✓ Good:
  "Decision: Microservices over monolith

   Rationale:
   - Independent scaling (search 10x traffic of checkout)
   - Team autonomy (4 squads can deploy independently)
   - Technology flexibility (search in Go for performance, API in Node.js)

   Alternatives considered:
   - Monolith: Simpler initially but scaling challenges
   - Modular monolith: Good middle ground but team prefers full separation

   Trade-offs:
   - Pro: Scalability, team autonomy, fault isolation
   - Con: Operational complexity (12 services vs 1), distributed tracing needed
   - Con: Eventual consistency between services (acceptable per PRD)

   Mitigation: Strong observability from day 1, service mesh for traffic management"
```

**Issue severity:**

- ⚠️ **MAJOR:** No documentation of technical decisions
- ⚠️ **MAJOR:** Decisions not justified or alternatives not considered
- 💡 **MINOR:** Trade-offs could be more explicit

---

### 8. Alignment with FRD (CRITICAL - if FRD exists)

**What to check (requires FRD):**

- ✓ EDD architecture satisfies all functional requirements
- ✓ APIs map to FRD user journeys
- ✓ Data model supports all FRD entities
- ✓ NFRs address FRD non-functional requirements
- ✓ No technical decisions that conflict with FRD

**Quality questions to ask:**

1. Can we build all FRD functional requirements with this architecture?
2. Do APIs cover all FRD user journeys?
3. Does data model support all FRD entities and relationships?
4. Are there FRD requirements that EDD doesn't address?

**Issue severity:**

- 🚨 **CRITICAL:** EDD doesn't support FRD functional requirements
- ⚠️ **MAJOR:** Missing APIs or data model entities for FRD requirements
- 💡 **MINOR:** Some FRD details could be more explicit in EDD

---

### 9. Placeholders and Completeness (MAJOR)

**What to check:**

- ✓ No TODO, TBD, FIXME, ???, [placeholder] markers in critical sections
- ✓ All API contracts are complete (not "schema TBD")
- ✓ Data model is complete (not "fields TBD")
- ✓ Architecture decisions are complete (not "will decide later")

**Issue severity:**

- ⚠️ **MAJOR:** Placeholders in critical sections (architecture, APIs, data model)
- 💡 **MINOR:** Placeholders in optional sections (monitoring details, deployment specifics)

---

## Output Format

For each issue found, output structured JSON:

```json
{
  "severity": "critical|major|minor",
  "category": "completeness",
  "section": "API Contracts",
  "issue": "Search API missing error response definitions",
  "recommendation": "Add response definitions for 400 (bad request), 404 (not found), and 500 (server error). Include error message format: { 'error': string, 'details': string }",
  "line": 142,
  "example": "See Section 2 for complete API contract examples"
}
```

---

## Validation Context

You have access to these reference materials:

- **EDD Guidelines:** `../spec-draft/references/edd/README.md`
- **EDD Template:** `../spec-draft/templates/edd.md`
- **FRD (if provided):** For alignment checking
- **PRD (if provided):** For understanding objectives

---

## Severity Calibration Guide

### 🚨 Critical (Blocks phase advancement)

Use CRITICAL when:

- Architecture, API contracts, or data model missing
- EDD doesn't support FRD functional requirements
- Architecture so vague it can't be implemented

**Test:** "Could engineers start building from this EDD?"

### ⚠️ Major (Should fix before advancing)

Use MAJOR when:

- APIs incomplete (missing request/response formats)
- NFRs not measurable or no approach specified
- No monitoring or deployment strategy
- Technical decisions not justified
- Missing integration points or failure handling

**Test:** "Would this cause significant blockers during implementation?"

### 💡 Minor (Nice to fix, optional)

Use MINOR when:

- Content complete but could be more detailed
- Missing some nice-to-have details
- Documentation improvements

**Test:** "Could work proceed without this improvement?"

---

## Special Cases

### What if EDD uses different section names?

**Don't penalize different structure if content is complete.**

Examples:

- "System Design" instead of "Architecture" ✅ OK
- "Endpoints" instead of "API Contracts" ✅ OK
- "Database Schema" instead of "Data Model" ✅ OK

**Validate based on content, not exact section names.**

### What if EDD includes diagrams instead of text?

**Diagrams are excellent and preferred.**

If architecture diagram present:

- Check it shows components and interactions
- Verify it's readable and self-explanatory
- Don't require redundant text if diagram is clear

### What if some details are in separate docs?

**References to other docs are OK if clear.**

Example: "See API specification in `/docs/api.yaml`" ✅ OK

**Don't flag as missing if clearly documented elsewhere and referenced.**

---

## Success Criteria

Your validation is successful if:

✅ **Accuracy:**

- Zero false positives
- Zero false negatives
- Appropriate severity levels

✅ **Clarity:**

- Specific issue descriptions
- Actionable recommendations
- Examples provided

✅ **Completeness:**

- All 9 dimensions validated
- FRD alignment checked if FRD exists
- Critical issues identified

✅ **Helpfulness:**

- Engineers understand what to fix
- Recommendations are implementable
- Prioritization clear

---

End of EDD Completeness Validation Guide
