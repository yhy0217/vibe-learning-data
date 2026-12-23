---
name: backend-authz-response-data
description: >
  Faire's pattern for response-level data exposure: which fields, including fields nested deep inside
  embedded proto messages, a given caller is allowed to receive. Use when planning, writing, or
  reviewing a `.proto` message or field that is returned to clients or other services, an endpoint
  (`*Api`, `*Action`, RPC) that returns protos, or a wire adapter / response builder that populates
  them — especially when the response embeds payment data (`InstrumentLink`, `Payment`, card or bank
  details, instrument tokens), PII, tax IDs, or a whole entity (`User`, `Order`, `BrandOrder`,
  `Retailer`) that another party owns. Maps each field to Faire's data classification tiers
  (Restricted / Confidential / Internal / Public) and to the audiences each tier may reach, walks the
  transitive closure of nested messages, and flags data sent to a brand, retailer, another brand,
  or a same-account team member who is not its owner or an authorized viewer.
paths:
  - protos/src/main/proto/**/*.proto
  - "**/src/main/**/*Api.kt"
  - "**/src/main/**/*ApiV*.kt"
  - "**/src/main/**/*Action.kt"
  - "**/src/main/**/*Wireable.kt"
  - "**/src/main/**/*WireAdapter.kt"
  - "**/src/main/**/*ResponseAdapter.kt"
  - "**/src/main/**/*ResponseBuilder.kt"
metadata:
  id: 050989f2-a12b-4fed-9588-08df39307800
  version: 2
  product_area: SECURITY
file_review_triggers:
  - "**/*.proto"
  - "**/src/main/**/*Api.kt"
  - "**/src/main/**/*ApiV*.kt"
  - "**/src/main/**/*Action.kt"
  - "**/src/main/**/*Wireable.kt"
  - "**/src/main/**/*WireAdapter.kt"
  - "**/src/main/**/*ResponseAdapter.kt"
  - "**/src/main/**/*ResponseBuilder.kt"
content_review_triggers:
  - "\\b(InstrumentLink|InstrumentLinkInfo|InstrumentLinkDisplayInfo|BankAccount|instrumentLink|paymentInstrument|defaultInstrument|plaidInstrumentLink)\\w*"
  - "\\b(incomingPayment|outgoingPayment|clawbackPayment|refundPayments|currentPeriodPayment)\\b"
  - "\\b(lastFour|cardLastFour|creditCardLast4|cardBrand|accountHolderName|issuerName)\\b"
  - "\\b(ssn\\w*|taxId\\w*|taxIdentificationNumber\\w*|dateOfBirth|driversLicense\\w*|ein|ipAddress)\\b|\\w+(Ein|DateOfBirth|IpAddress|TaxId\\w*|Ssn\\w*)\\b"
  - "\\(indigofair\\.data\\.(redacted|sensitive)\\)"
  - "WireMessageFilter|hasAccessToInstrument|InstrumentVisibility"
---

# Response data exposure (nested proto fields × audience)

**Every field in a response is sent to the caller, whether or not a UI shows it.** Anyone can open
browser dev tools or proxy the app and read the full JSON or proto. "The frontend doesn't render it"
is not a control. A response is a disclosure of every leaf field in its transitive closure to
whoever can call the endpoint.

This class of bug almost never shows up as a new `cardNumber` field. It shows up as a convenient
embed: a response gains a `BrandOrder`, `Order`, `User`, `Retailer` or `Payment`. Three levels down,
that message carries another party's `InstrumentLink`, with its card brand, last four, expiry,
issuer and billing ZIP, or its bank institution, account suffix and holder name, plus its token.
The reviewer has to expand the tree. Reading the top-level fields is not enough.

This skill is the third sibling of the authorization family:

- `backend-authz-object-access` — the caller may touch **this object** (IDOR / BOLA).
- `backend-authz-capabilities` — the caller holds **this privilege**.
- **this skill** — the object is the right one, but **the fields returned with it** (directly or
  nested) belong to someone this caller may not see.

Flag each concern under exactly one skill.

## Data classification → where it may be sent

Faire classifies all data into four tiers. Unclassified data counts as Internal. A message that mixes
tiers is handled at the **highest** tier present. Fields that are Confidential on their own can
**combine** into a higher risk (for example, an instrument token plus an endpoint that accepts
instrument tokens adds up to a capability).

The tier says how sensitive a field is. Whether a caller may receive it also depends on **business
need**. Faire is a marketplace, so the brand and retailer on an order have to exchange some data to
complete it. A disclosure is allowed when all three of these hold:

1. **The caller is involved.** The brand and retailer on the order, return or issue report, or the
   two sides of an existing brand–retailer relationship (CRM customer, messages). A different brand
   on the same multi-brand order is **not** involved in this brand's part of it.
2. **The field serves that relationship.** For example, a shipping address is needed to ship.
3. **The field is scoped to it.** Return the address on this order, not every address on the
   retailer's account.

Payment instrument data never meets the business-need test. Faire charges the retailer and pays the
brand, so neither side needs the other's card or bank details or their instrument tokens.

| Tier                                | Examples in backend protos                                                                                                                                                                                                                                                                           | May be sent to                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| ----------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Restricted**                      | Full card number, bank account / routing / sort code, balances, processor ids and secrets (`stripe*`, `adyen*`, `plaid*` ids), SSN **including last 4**, `taxId` / `taxIdentificationNumber` / EIN, government ID, driver's licence, date of birth, credentials, background / credit-check decisions | Never in a customer client response. Faire workers receive it only through an endpoint gated by a **team-scoped capability** (`@RequiredCapabilities`), and only for a specific business purpose approved by Legal + InfoSec. Otherwise only the service that must act on it, over S2S. Proto field must carry `(indigofair.data.redacted) = true`. Never logged unmasked. Never to third parties or AI tools without Legal + InfoSec approval.                                                            |
| **Confidential: payment**           | **Truncated payment data**: card brand, last four, expiry, issuer, issuer country, card or billing ZIP, cardholder name; bank institution, account suffix, account-holder name. Another party's **instrument tokens**                                                                                | Only the **owning principal**, a same-account user the owner has **explicitly authorized** (for retailer instruments: `RetailerSharedInstrumentAccessChecker.hasAccessToInstrument`), or Faire workers with a capability that covers it. **Never to another business**, involved or not.                                                                                                                                                                                                                   |
| **Confidential: PII**               | Basic PII: names, email, phone, addresses, IP address                                                                                                                                                                                                                                                | The person's own account and Faire workers. **Also an involved counterparty, for the fields the relationship needs.** A brand may receive the retailer's shipping address, store name, and contact name, phone and email for an order it is fulfilling. A retailer may receive the brand's business name, contact details and return address or other data required for order completion. Never: IP addresses, billing addresses, other addresses on the account, or PII of team members not on the order. |
| **Confidential: Faire financials**  | Commission and fee rates, Faire's margin, internal pricing models, risk and underwriting signals                                                                                                                                                                                                     | The party it is about, for its own figures (a brand sees its own payouts and commission), and Faire workers. Never the counterparty: a retailer must not be able to work out the brand's payout or Faire's commission.                                                                                                                                                                                                                                                                                     |
| **Internal: non-PII business data** | Order contents, quantities, wholesale prices, discounts, ship dates, shipment tracking, return and issue-report status, message threads, internal ids                                                                                                                                                | Faire workers and S2S. **Also disclosable to the customers involved** in that order or relationship (its brand and retailer). Not to other brands on a multi-brand order or to unrelated accounts. Ops metadata and admin-only fields stay with Faire workers.                                                                                                                                                                                                                                             |
| **Public**                          | Published product and brand info                                                                                                                                                                                                                                                                     | Anyone.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |

The same rule covers every destination a proto reaches. The audience is whoever receives it:

- **Client API responses** (web, iOS, Android): the session principal, including sub-users and guests.
- **S2S RPC responses**: the calling service, and anyone that service forwards the data to. Return
  only the fields the caller strictly needs. "Internal only" is not a reason to send more.
- **Email / PDF / download render protos** (`email_renderer/templates/*`, invoice PDFs): every
  recipient, including CC'd team members.
- **Events, Kafka, analytics, third-party payloads** (Braze, Segment, vendors): the vendor. Restricted
  data is never allowed. Confidential data needs a DPA and InfoSec approval.
- **Logs** (`toString`, body logging): mask with `(indigofair.data.sensitive)` or `redacted`.

## What the existing controls do and do not cover

Know these before you trust them, or before you accept "there's a filter for that":

- **`(indigofair.data.redacted) = true`** is applied globally by `RedactFilter`. It nulls the field for
  **every session that is not a Faire worker**, and returns it unchanged to **every** Faire worker. It is
  necessary for Restricted fields but not sufficient: the endpoint must also be capability-gated to the
  team authorized to see the data. It is **not** a tool for
  Confidential data that the owner should see but a counterparty should not. It does nothing for
  S2S calls, emails or events.
- **`(indigofair.data.sensitive) = true`** masks the field **only in logs**. The value still goes over the
  wire unchanged.
- **`WireMessageFilter`s** (`core/core-http/.../WireMessageFilter.kt`) run **per message type** on every
  instance of that type in an HTTP API response tree. They run only in services that install a wire
  filter module, and they do **not** run on S2S RPC responses, email or PDF rendering, events or logs.
  A filter registered for `BrandOrder` redacts only the fields it names on `BrandOrder`. It does not
  cover `BrandOrder.items[].incomingPayment` unless an `OrderItem` filter also exists, and it does not
  cover a `Payment` that reaches the client through some other parent.
- **Type-scoped payment filters exist for some carriers.** Examples are `BrandOrderPaymentRedactionFilter`,
  `OrderItemPaymentRedactionFilter` and `MakerBuybackReturnPaymentRedactionFilter` in
  `backend/backend-orders/.../wire/response_filters/`. Read the filter before relying on it. Check
  that it covers this exact type and field, and that it decides by **ownership** (`isUserOf(owner)`),
  not **role** (`isBrand` / `isRetailer`).
- **`OrderInstrumentVisibilityFilter`** is **opt-in**: an endpoint has to inject it and call it. A
  new endpoint that reuses `OrdersResponse`, `BrandOrderDetails` or `BrandOrderIssueReport` without
  calling it gets no protection.
- **Wire adapters embed by default.** `PaymentWireable` always sets `instrumentLink` and
  `instrumentLinkToken`. `UserWireable` always sets `instruments` and `defaultPaymentInstrumentToken`.
  Calling `toWire()` on a payment or user and putting the result in a response sends the instrument.

## Nested-proto analysis (the core procedure)

Run this for every response type the diff adds, changes or newly populates. The carrier catalog and
grep recipes are in **[references/sensitive-carriers.md](references/sensitive-carriers.md)**.

1. **Find the response surfaces in the diff.**
   - New or changed `rpc ... returns (X)` and response messages.
   - New fields on an existing message, whether a message-typed field or a scalar like `cardLastFour`.
   - The Kotlin return types of new or changed `*Api` / `*Action` methods.
   - Constructor or `copy(...)` calls in builders, adapters and services that populate a response
     field, especially with `toWire()` of an entity.
2. **Name the audience.** Who can call it? Use `@UserSession(allowedRoles = …)`, `@RequiredCapabilities`,
   guest / `allowPublic`, admin path, and S2S-only annotations. Spell out each kind of caller: owning
   brand, retailer owner, retailer **sub-user** (contributor) with instrument sharing off, a different
   brand on the same multi-brand order, a guest, a Faire worker, a calling service.
3. **Expand the transitive closure.** For each message-typed field, open its definition (follow
   imports) and recurse through `optional`, `repeated`, `map` values and `oneof` arms until you reach
   scalars and enums. Track cycles. Write each sensitive leaf as a full path, for example
   `OrdersResponse.orders[].brandOrders[].items[].incomingPayment.instrumentLink.card.lastFour`.
4. **Classify each leaf** using the tier table and the catalog. A token field holding an `INSTRUMENT_LINK`
   token is Confidential even with no card details, because token-accepting endpoints turn it into
   a capability.
5. **Assign an owner to each sensitive leaf.** Whose data is it? The retailer who paid, the brand who is
   paid out, the retailer account owner, another brand on the order? Compare that owner with every
   audience from step 2. Where they differ, apply the business-need test. An involved counterparty
   receiving a field its relationship needs, such as the order's shipping address for the
   fulfilling brand, is allowed.
6. **Find the control on the path** for every (leaf, audience) pair where the owner ≠ the receiver
   and the business-need test fails:

   - **Preferred:** the builder leaves the field out, or builds it from a viewer-specific DTO.
   - **Acceptable:** a viewer-conditioned build. Visibility is checked at build time with
     `hasAccessToInstrument` or an owner comparison, and the field is null otherwise.
   - **Backstop:** a `WireMessageFilter` registered for **that exact type** that checks ownership,
     installed in the serving service, on an HTTP path. It does not apply to S2S, email or events.
   - **Restricted fields:** `(indigofair.data.redacted) = true` on the proto field **and**, on any
     endpoint a Faire worker can call, a team-scoped `@RequiredCapabilities` gate. `redacted` alone is
     not enough: `RedactFilter` returns the value to every Faire worker, and it has no effect on S2S,
     email/PDF or event paths.

   If none of these is on the path, it's a finding.

7. **Reverse direction: blast radius of a shared message.** When the diff adds a sensitive field, or a
   carrier-typed field, to a message that already exists, find every message that embeds it and every
   endpoint returning those. The new field reaches all of them on day one. Examples: a new field on
   `Payment`, `Retailer`, `Membership`, `OrderItem` or `BrandOrder`. Use the reverse-embedding grep in
   the reference file.

## Patterns that keep recurring

- **Embedding a whole entity in a counterparty response.** A brand-facing response that carries the
  retailer's `User` (`instruments`, `defaultPaymentInstrumentToken`). A brand-facing `Order` that
  holds **other brands'** `BrandOrder`s with their payouts. A retailer-facing `BrandOrder` with the
  brand's payout `Payment`. A brand-facing help-center or chat-bot payload with the retailer's
  `memberships[].currentPeriodPayment`.
- **Per-item copies of a top-level field.** The top-level `BrandOrder.incomingPayment` is redacted for
  brands, but `BrandOrder.items[].incomingPayment`, `issueReports[].orderItems[].incomingPayment` and
  `returnOrders[].clawbackPayment` are not. Every copy needs the same control.
- **Deprecated duplicate fields.** `BrandOrder.payment` (a copy of `outgoingPayment`) and
  `Order.paymentInstrument` are both still populated. A filter that blanks the new field and forgets
  the deprecated one leaks the data anyway.
- **Role checks where ownership is needed.** `if (session.isBrand) keep` passes **any** brand, including
  a different brand on the same order. Use `isUserOf(brandToken)` or compare the owner token.
- **A filter that returns early for one role.** For example, a visibility filter that only acts on
  retailer sessions and returns the response unchanged for brand sessions.
- **Formatted strings carry the data too.** "Visa •••• 1234", "Refunded to Chase ••6789", "Will be
  charged to <owner default>". A display string built from another party's instrument is the same
  disclosure as the struct. So is a `cardBrand` + `cardLastFour` pair on a DTO.
- **Falling back to the owner's default.** A sub-user's view that shows "pay with: <account owner's
  default card>" when sharing is off.
- **Instrument tokens in requests.** An endpoint that accepts an `instrumentToken` and then charges,
  attaches, displays or validates it has to verify that the session principal owns the instrument or
  is allowed to use it, **before** any lookup that echoes its type, state or card. An eligibility
  check (type, expiry, blocked) is not an ownership check. Raise the missing check under
  `backend-authz-object-access`. Raise any echoed instrument data under this skill.
- **S2S responses assumed safe.** RPC responses are not filtered. Return the minimum. A caller that
  forwards RPC data to clients owns the filtering.

## Authoring guidance

Prefer these, in order:

1. **Don't send it.** Build a purpose-built response DTO with only what this viewer needs. Do not embed
   `InstrumentLink`, `Payment`, `User`, `Order` or `Retailer`. For display, compute a viewer-specific
   summary (for example, `InstrumentLinkDisplayInfo`-style fields) only when the viewer may see it.
2. **Decide at build time, per viewer.** Resolve visibility where you have the session:
   `RetailerSharedInstrumentAccessChecker.hasAccessToInstrument(session, viewer, instrument)` for
   retailer instruments, and an owner comparison for brand payout instruments. Null the field otherwise.
   Extract the decision into an `@Singleton internal class …VisibilityResolver` (per AGENTS.md), not an
   `internal fun`.
3. **Gate Faire worker access with a capability.** When Faire workers need Restricted or Confidential
   data, serve it from a dedicated admin endpoint annotated with `@RequiredCapabilities` for a capability
   assigned only to the team members authorized to see it. Do not rely on `isEmployee` or a broad admin
   role. Follow `backend-authz-capabilities`.
4. **Add a type-scoped `WireMessageFilter` as a backstop** when a carrier type flows through many
   endpoints. It should decide by ownership, cover every field on that type that carries the data
   (including deprecated ones), and have a component test.
5. **Annotate the proto.** Restricted field → `(indigofair.data.redacted) = true`. A secret or token
   that must never appear in logs → `(indigofair.data.sensitive) = true`. Document the field's tier
   and owner in its proto comment.
6. **Tests.** Assert on the **nested path**, not just the top level. At minimum, write a negative test
   for each audience that applies:

   - The counterparty: a brand viewing the retailer's instrument, or a retailer viewing the brand's
     payout instrument.
   - Another brand on a multi-brand order.
   - A same-account sub-user without sharing.

   Follow `kotlin-testing` to choose the source set. `BrandOrderPaymentRedactionTestFixtures` shows
   how fixtures for this look.

## Review output

**Decision rule.** Raise a finding when a changed line adds, populates or newly exposes a field whose
transitive closure contains a Restricted or Confidential leaf (or Internal business data) that the
endpoint's audience does not own, is not authorized for, and has no business need for, and there is
no control from step 6 on that path. Quote the full leaf
path and name the audience: "a brand session on `GET /api/brand-order/{t}` receives
`users[0].instruments[].card.lastFour` of the ordering retailer".

**Anchor** the finding on the changed line that creates the exposure. That is the proto field line,
the `copy(` / constructor argument that populates it, or the endpoint's return type. Never anchor on
unchanged code. One finding per exposure path. Group multiple leaves under the same parent field.

| Finding                                                                                                                                                                                          | severity   | Notes                                                                                  |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---------- | -------------------------------------------------------------------------------------- |
| Restricted leaf reaches a customer client, a third party, a log without `redacted` / `sensitive`, or a Faire worker without a team-scoped capability gate                                        | 1.0        | Blocking                                                                               |
| Payment data or Faire financials reach another business. PII or order data reach a party **not involved**, or more than the relationship needs (e.g. every address on the account, IP addresses) | 0.9        | Blocking                                                                               |
| Another party's **instrument token** reaches a client, or a token-accepting endpoint skips the ownership check                                                                                   | 0.8        | Tokens enable charge, attach and lookup endpoints                                      |
| Owner's instrument reaches a same-account sub-user without sharing                                                                                                                               | 0.5–0.6    | Same-account exposure. Still a defect                                                  |
| New sensitive field on a shared message, and it can't be determined from the diff who populates it or for whom                                                                                   | 0.4–0.5    | Phrase it as a question and list the endpoints that already embed the message (step 7) |
| Mitigated by a filter you verified covers this type, field and audience                                                                                                                          | no finding |                                                                                        |

**Don't flag:**

- Request-only messages, unless they echo instrument data back.
- The viewer's own data on an endpoint only that viewer can call, when the data is strictly required
  for a business purpose. This does not cover a sub-user or team member seeing the account owner's
  data.
- Restricted leaves marked `redacted` on a customer-facing HTTP response, when every Faire worker path
  to that response is gated by a team-scoped capability. This does not cover S2S, email/PDF or event
  paths, where `redacted` has no effect.
- A disclosure to an involved counterparty that the relationship needs (the business-need test
  above). Examples: the order's shipping address, store name and contact on a brand's order page,
  packing slip or shipping label; a retailer seeing the brand's name, contact details and return
  address; either side seeing order contents, prices, tracking and status. Do flag it if the same
  response also carries data the relationship does not need.

**Incremental PRs:** a proto-only PR that adds a Confidential field to a message that is **already**
returned to the other side of an order is in scope (step 7). The exposure exists as soon as the field
is populated.

**No finding is a valid result.** Most proto and endpoint PRs carry no sensitive leaves. Don't invent
exposure on a diff whose closure contains only Internal or Public data.
