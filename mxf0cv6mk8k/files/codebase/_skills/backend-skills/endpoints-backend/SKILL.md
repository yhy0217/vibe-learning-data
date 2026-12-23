---
name: endpoints-backend
description: Create new API endpoints (Api classes or Actions) in the Faire backend, including proto definitions, authentication, capabilities, IDOR-safe ownership validation, and input validation. Trigger phrases - create api, create action, create endpoint, new api, new action, new endpoint, add endpoint.
paths:
  - protos/src/main/proto/**/*service*.proto
  - "**/src/main/kotlin/**/*Api.kt"
  - "**/src/main/kotlin/**/*Action.kt"
  - "**/src/main/kotlin/**/*ApiV*.kt"
metadata:
  id: a24e2b7d-fdef-4145-b8e0-ce9069ff1097
  version: 13
  product_area: INFRA
---

# Endpoints Skill

The endpoint shape depends on the project **and** on who calls it:

| Project                                   | Caller                         | Shape                                                                          |
| ----------------------------------------- | ------------------------------ | ------------------------------------------------------------------------------ |
| `backend/backend-*`                       | Any                            | **Api class** — JAX-RS                                                         |
| Everywhere else (`search/`, `retailers/`) | Web, iOS, Android, admin tools | **HTTP Action** — `WebAction` with `@Get`/`@Post`; no `rpc` in a service proto |
| Everywhere else                           | Another backend service        | **RPC Action** — `WebAction` implementing a generated `*BlockingServer`        |

RPCs are for service-to-service calls. Do not add an `rpc` to a `*_service.proto`, or a `*-client` wrapper
around it, for an endpoint that only clients call. If clients and another service both need the same data,
add an HTTP Action for the clients and a separate RPC Action for the service, sharing the service layer.

See `styleguide/codeorganization.md` for the expected layering: endpoints validate auth and
collect input, then delegate to a service layer.

---

## Step 1: Quiz

Ask the user before writing any code:

### Discovery (before writing code)

#### Common

1. **Project + endpoint name** — the project determines the type (`backend/backend-*` → Api class, else → Action).
2. **Caller** — outside `backend/backend-*`, is this called by clients (HTTP Action) or by another backend service (RPC Action)? Add an RPC only when another service must read or change the data server-side; that call adds a network hop to every request that makes it.
3. **Product area** — use the owning `ProductArea` for `@TagProductArea(...)`.
4. **Proto location** — which `protos-*` module should own the request/response messages?
5. **Request fields** — names + types; default to `optional` / `repeated` (not required-by-schema).
6. **Response fields** — names + types; default to `optional` / `repeated`. For every embedded message, who owns the data nested inside it (payment instruments, PII), and may this caller see it? Follow `backend-authz-response-data`.
7. **URL path** — e.g., `/api/product/badges/set-test-badges`. Required for Api classes and HTTP Actions; RPC Actions only need one if they must also be reachable by URL. Before choosing a root `@Path`, check for shadowing against existing resources (see [Path uniqueness & shadowing](#path-uniqueness--shadowing)).
8. **Capabilities and permissions** — who should have access? Reuse an existing `CapabilityEnum` if possible. Check `protos/protos-capabilities/src/main/proto/faire/capabilities/capability_enum.proto`.
9. **Ownership validation** — which resource owner token(s) must be derived from session (never from request params)? See IDOR rules below.
10. **Input validation needs** — required, max length, numeric bounds, max sizes; if any apply, follow the `endpoint-input-validation` skill after creating the skeleton.

#### Api class and HTTP Action

1. **HTTP method** — GET / POST / PUT / DELETE. A read is a GET, and a GET has no request body or request message; pass inputs as path or query params.
2. **Media types** — JSON, protobuf, or both (default: both).
3. **Auth** — one of: `@RequiredCapabilities([...])`, `@UserSession(allowedRoles = [...])`, `@UserSession(allowAnyRole = true)` (any logged-in user), or `@UserSession(allowPublic = true)` (truly public). `@RequiredCapabilities` can be combined with the `@UserSession` variants.
4. **Special flags (Api class only)** — is this staging-only / intentionally unused? Consider `@DoNotMarkAsUnused`.

#### Action only (outside `backend/backend-*`)

1. **RPC service + method (RPC Action only)** — service name and RPC method name (adds an `rpc` to the `.proto` service definition). HTTP Actions skip this.
2. **Exposure (RPC Action only)** — RPC-only, or RPC + HTTP (`@Post("{url-path}")`) for URL-based access by tools or other callers.
3. **Priority** — `@EndpointPriority(Priority.CRITICAL|NORMAL|SHEDDABLE|BACKGROUND)`.
4. **Service authentication (RPC Action only)** — choose one:
   - `@Authenticated(allowAnyService = true)` for service-to-service calls from any backend service.
   - `@Authenticated(services = [...])` for an allowlist.
   - `@BackendAccess` for backend-only access control.
5. **Rate limiting (optional)** — if this is a potentially hot endpoint, consider `@RateLimitAccessLogging(...)` based on module patterns.

### Process overview

1. Create/update protos: a response message, a request message unless the endpoint is a GET, and service+rpc for RPC Actions only.
2. Build protos: `bazel build //protos/{proto-project}/...` (see run-bazel).
3. Add module dependencies.
4. Implement Api class or Action.
5. Add/adjust input validation (`endpoint-input-validation`) if needed.
6. Build + lint + test (`kotlin-testing` for level selection; then targeted Bazel).

---

## Step 2: Proto Definition

Create or update the proto file. Field names must be camelCase. Always use `optional`/`repeated`.
Import `faire/common/token.proto` for token fields.

Request bodies and responses must be generated proto messages, not bare collections, `Map`,
`JsonObject`, or `String`. Never hand-roll JSON/protobuf encoding.

```protobuf
message CreateWidgetRequest {
  optional string name = 1;
}
message CreateWidgetResponse {}

// RPC Actions only — add an RPC method to the service definition:
service WidgetService {
  rpc CreateWidget (CreateWidgetRequest) returns (CreateWidgetResponse);
}
```

A GET endpoint (Api class or HTTP Action) needs only a response message. Do not define an empty
`Get*Request {}`; that exists only to satisfy an `rpc` signature.

Comment each response field with what it means and, when it isn't obvious, why the client needs it.

Then build: `bazel build //protos/{proto-project}/...` (see run-bazel)

---

## Step 3: Add Dependencies

Add to the `deps` of the target in the module's `BUILD.bazel`. Use the proto's `_jar` target from
`protos/{proto-project}/.../BUILD.bazel`.

**Api class:**

```python
"//core/core-capabilities/core-capabilities-api/src/main/kotlin:core_capabilities_api",
"//core/core-logging/src/main/kotlin:core_logging",
"//core/core-session/core-session-api/src/main/kotlin:core_session_api",
"//protos/{proto-project}/src/main/proto:{proto_target}_jar",
"@maven//:javax_ws_rs_jsr311_api",
```

**Action:**

```python
"//core/core-logging/src/main/kotlin:core_logging",
"//core/core-webserver/core-webserver-api/src/main/kotlin:core_webserver_api",
"//misk-core/misk-core-api/src/main/kotlin:misk_core_api",
"//protos/{proto-project}/src/main/proto:{proto_target}_jar",
"@maven//:com_squareup_misk_misk_actions",
```

---

## Step 4: Implement

### Capabilities

Prefer `@RequiredCapabilities` over `@UserSession(allowedRoles)` for new endpoints. Auth options:

- `@RequiredCapabilities([...])` alone: user must have **all** listed capabilities.
- `@RequiredCapabilities([...])` + `@UserSession(allowedRoles = [...])`: internal users checked by capabilities; external users are checked on any listed capability not marked `internalOnly` and not in the `ACCOUNT_USER_RESTRICTED_CAPABILITIES` denylist setting — if none remain, they fall back to the role check.
- `@UserSession(allowedRoles = [...])` alone: user needs **any** listed role. Use only when no capability fits.
- `@UserSession(allowAnyRole = true)`: any logged-in user (session has a `userToken`).
- `@UserSession(allowPublic = true)`: truly public; no authentication required.

Do not use `UserRole.ALL` — it is deprecated. Use `allowPublic = true` for truly public endpoints, or `allowAnyRole = true` for any logged-in user.

If a new capability is needed, add it to `capability_enum.proto` and the appropriate team config:

```protobuf
MY_NEW_CAPABILITY = <next_number> [
  (productArea) = MY_PRODUCT_AREA,
  (title) = "My New Capability",
  (description) = "Grants access to do X on Y resources.",
  (internalOnly) = false
];
```

| User type                    | Config class                   | Team                                |
| ---------------------------- | ------------------------------ | ----------------------------------- |
| Faire employees/contractors  | `AdminTeamConfiguration.kt`    | relevant admin team                 |
| Retailers (all)              | `RetailerTeamConfiguration.kt` | `RETAILER_USER`                     |
| Retailers (admin/owner only) | `RetailerTeamConfiguration.kt` | `RETAILER_ADMIN` / `RETAILER_OWNER` |
| Brands (all)                 | `BrandTeamConfiguration.kt`    | `BRAND_MEMBER`                      |
| Brands (admin/owner only)    | `BrandTeamConfiguration.kt`    | `BRAND_ADMIN` / `BRAND_OWNER`       |

Also add to `UserTesterTeams.kt` for test coverage.

When annotation-level checks aren't sufficient, use `CapabilitiesClient` for programmatic checks:

```kotlin
// Check if caller is a Faire employee
capabilitiesClient.isFaireWorker(sessionData)

// Throw 403 if user lacks all required capabilities
capabilitiesClient.hasCapabilitiesOrThrow(
    userToken = sessionData.userToken!!,
    accountUserToken = sessionData.accountUserToken,
    capabilitiesRequired = setOf(CapabilityEnum.MY_CAPABILITY),
)

// Check capabilities with user-role fallback (for endpoints transitioning from roles to capabilities)
capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(
    userToken = sessionData.userToken,
    accountUserToken = sessionData.accountUserToken,
    roles = sessionData.userRoles,
    capabilitiesRequired = setOf(CapabilityEnum.MY_CAPABILITY),
    userRolesRequired = setOf(UserRole.ADMIN),
)
```

### Sensitive Data Logging (`@LogRequest` and `@DoNotLogRequest`)

**When to use `@LogRequest`**:

Add `@LogRequest` (`com.faire.core.logging.LogRequest`) to endpoints where request body logging
is safe and useful for debugging. Do NOT apply to endpoints whose request body contains sensitive data.

```kotlin
// Search request — safe to log, helpful for debugging
@POST @Path("/search")
@LogRequest
@UserSession(allowedRoles = [UserRole.RETAILER])
fun search(request: SearchRequest): SearchResponse

// Webhook payload — safe to log for debugging integrations
@POST @Path("/webhook")
@LogRequest
@Unauthenticated
fun handleWebhook(request: WebhookPayload): WebhookResponse
```

**Do NOT add `@LogRequest`** (request body should NOT be logged) when the request contains:

| Category                       | Examples                                                                         |
| ------------------------------ | -------------------------------------------------------------------------------- |
| Authentication credentials     | Passwords, tokens used for login, session cookies, API keys                      |
| Sign-up / registration data    | Email + password combos, personal details submitted on sign-up forms             |
| Payment / financial data       | Credit card numbers, bank account numbers, ACH routing info, PGP keys            |
| PII beyond a token             | Full name, address, date of birth, government ID, tax identifiers (SSN/ITIN/SIN) |
| User-generated content         | Messages, notes, or free-text that could contain sensitive personal data         |
| High-volume analytics with PII | Client event payloads that embed user context                                    |

**Legacy mode (`@DoNotLogRequest`):**

`@DoNotLogRequest` was the original annotation for disabling request body logging from when the process was opt-out instead of opt-in. It
is still recommended that you add this to endpoints that you know should not have request body logging since this acts as a clear signal
to other developers at a glance that the endpoint contains sensitive data in the request body.

```kotlin
// Sign-up — password in request body
@POST @Path("/sign-up")
@DoNotLogRequest
@UserSession(allowPublic = true)
fun createUser(request: SignUpRequest): User

// Financial credential — bank account number in request body
@POST @Path("/link-bank-account")
@DoNotLogRequest
@UserSession(allowedRoles = [UserRole.RETAILER])
fun linkBankAccount(request: LinkBankAccountRequest): InstrumentLink

// Session credential — cookie payload in request body
@DoNotLogRequest
@AnyServiceAccess
override fun WhoisByCookie(request: WhoisByCookieRequest): WhoisByCookieResponse
```

Both annotations are method-level and work identically for JAX-RS Api classes and Misk Actions.
They affect only the _request_ body.

**Response body logging rules:**

- **2xx responses** — body is _not_ logged by default; `@LogResponse` is opt-in. Do not add
  `@LogResponse` to endpoints whose success response contains sensitive data.
- **4xx/5xx responses** (`400..510` specifically) — body _is_ logged automatically (when body logging is enabled). However,
  what gets logged is the error payload (`ApiError` — error code and message), not the normal
  endpoint response proto. By design, `ApiError` should not contain sensitive fields. If an error
  message embeds PII (e.g., `"User foo@example.com not found"`), that PII will appear in logs —
  keep error messages free of PII.

### IDOR Prevention

- **Never accept owner tokens in URL/request params** for customer-facing endpoints — source them from the session.
- **Separate customer and admin endpoints into distinct classes** with their own path, request type, and access controls. Never branch on `isAdmin` inside a single endpoint.
- **Scope admin endpoints under `/api/<service>/admin/*`**.

```kotlin
// ❌ WRONG — caller can spoof any retailer by changing the query param
@GET @Path("/orders")
fun getOrders(@QueryParam("retailer_token") retailerToken: String): GetOrdersResponse

// ✅ CORRECT — ownership sourced from the authenticated session
@GET @Path("/orders")
@UserSession(allowedRoles = [UserRole.RETAILER])
fun getOrders(): GetOrdersResponse {
    val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: throw forbidden()
    return GetOrdersResponse(orders = orderService.findByRetailer(retailerToken))
}
```

Admin endpoints that act on behalf of any retailer/brand _may_ accept tokens in path/params,
but must require admin-only capabilities or roles.

### Error status codes

Use the `com.faire.api.ApiException` helpers and pick the status by the reason for refusal:

| Reason                                                                                | Helper           |
| ------------------------------------------------------------------------------------- | ---------------- |
| No signed-in user or session where one is required                                    | `unauthorized()` |
| Signed in, but not allowed: missing capability, impersonation, feature not rolled out | `forbidden()`    |
| The request itself is malformed: missing or invalid field                             | `badRequest()`   |
| The resource does not exist, or exists but the caller must not learn that it does     | `notFound()`     |

Do not use `badRequest()` for a request that would be valid from a different user or with a setting
turned on; that is `forbidden()`.

### Security & Transport Layer Decoupling

See [IDOR Prevention](#idor-prevention) above for session-sourced ownership tokens. Additional security rules:

- **Fail-Closed Security**: Never silently fall back to untrusted request data when a security signature, HMAC, or checksum verification fails. Reject the request immediately to prevent replay attacks or parameter tampering.
- **Unwrap Ingress Objects**: Do not pass transport-layer objects (Misk `Action` requests, gRPC request protos, or `Job` metadata) directly into service-layer functions. Extract the required parameters (tokens, IDs, domain objects) and pass those instead. This avoids coupling business logic to specific ingress mechanisms.
- **Generic Error Messages**: Avoid returning detailed exception reasons (`e.message` or `e.reason`) in cross-service or public API responses; doing so allows callers to probe system state. Return a static error message and log the detail internally.

Anti-pattern — the transport-layer request object is forwarded directly to the service, coupling business logic to the API proto:

```kotlin
@POST
@Path("/api/crm/admin/{brandToken}/attested-customer-list")
@UserSession(allowedRoles = [UserRole.ADMIN])
fun getList(@PathParam("brandToken") brandToken: String, request: GetListRequest): GetListResponse {
    return service.fetch(request)
}
```

Correct pattern — admin endpoints acting on a target brand accept the owner token via `@PathParam` (see [IDOR Prevention](#idor-prevention)); extract domain parameters before calling the service:

```kotlin
@POST
@Path("/api/crm/admin/{brandToken}/attested-customer-list")
@UserSession(allowedRoles = [UserRole.ADMIN])
fun getList(@PathParam("brandToken") brandToken: String, request: GetListRequest): GetListResponse {
    return service.fetch(brandToken, request.query)
}
```

### Api Class (for `backend/backend-*`)

File layout: `{project}/src/main/kotlin/com/faire/{package}/{Name}Api.kt`

```kotlin
@Path("{url-path-prefix}")
@TagProductArea(ProductArea.{PRODUCT_AREA})
@Singleton
internal class {Name}Api @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
) {
    @{HTTP_METHOD}
    @Path("{url-path-suffix}")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [{ROLES}])
    @RequiredCapabilities([CapabilityEnum.{CAPABILITY}])
    fun {methodName}(request: {Request}): {Response} {
        val brandToken = sessionDataProvider.getOrThrow().brandToken ?: throw forbidden()
        return {Response}()
    }
}
```

Session ownership helpers:

```kotlin
val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: throw forbidden()
val brandSession = BrandSessionData.fromSessionData(sessionData) ?: throw forbidden("No brand in session.")
```

Admin variant — separate class under `/api/{service}/admin`:

```kotlin
@Path("/api/{service}/admin")
@TagProductArea(ProductArea.{PRODUCT_AREA})
@Singleton
internal class Admin{Name}Api @Inject internal constructor(...) {
    @{HTTP_METHOD}
    @Path("/{resource_token}")
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_{CAPABILITY}])
    fun adminUpdate(...): {Response} { ... }
}
```

### Path uniqueness & shadowing

Two routes that compile to the same or overlapping path regex collide, even when only their parameter names
differ (`{brandToken}` vs `{supplier_token}`). In Jersey, a more-specific parametric root such as
`/api/product/{token}` also swallows that URI space from less-specific roots. Keep related endpoints on the class
that already owns the root. `UniqueApiPathsTest` (monolith) and `ServiceBindingBaseTest` (extracted services) check
this; when either fails, it is almost always a real collision, so move the route rather than suppressing the check.

See [references/path-uniqueness.md](references/path-uniqueness.md) for the detection rules and examples.

### HTTP Action (client-facing, outside `backend/backend-*`)

File layout: `{project}/src/main/kotlin/com/faire/{package}/endpoint/{ActionName}Action.kt`

A plain `WebAction` with HTTP annotations. It does not implement a `*BlockingServer`, and nothing is
added to a `*_service.proto`. Apply the same [Capabilities](#capabilities) and
[IDOR Prevention](#idor-prevention) rules as an Api class: the owner token comes from the session, never the
URL or body.

Serve every operation on one resource from one class: a GET and the PUT/POST that updates the same thing
belong together, each as its own annotated method. Misk routes each method separately, so one class with
several `@Get`/`@Put`/`@Post` methods needs one `WebActionModule.create<...>()` install, not one per operation
(`GetLayoutV3SearchPageAction` in `layout` serves several routes this way). Split into another class only for a
different resource or a different caller, such as an admin-only variant.

Declare the path where it is used: as the literal on the annotation, or as a `private const val` in the action
file when several methods share it. Do not put path constants on a Guice module or another shared object for
actions to import, and do not copy the path into a service class; a service that needs the request path (for
example, for an analytics event) receives it from the action.

```kotlin
private const val {THING}_PATH = "{url-path}"

@Singleton
@TagProductArea(ProductArea.{PRODUCT_AREA})
internal class {Thing}Action @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Get({THING}_PATH)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [{ROLES}])
    @RequiredCapabilities([CapabilityEnum.{CAPABILITY}])
    @EndpointPriority(Priority.{PRIORITY})
    fun get{Thing}(): Get{Thing}Response {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: throw forbidden()
        return Get{Thing}Response()
    }

    @Post({THING}_PATH)
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [{ROLES}])
    @RequiredCapabilities([CapabilityEnum.{CAPABILITY}])
    @EndpointPriority(Priority.{PRIORITY})
    fun update{Thing}(@RequestBody request: Update{Thing}Request): Update{Thing}Response {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: throw forbidden()
        return Update{Thing}Response()
    }
}
```

Use `brandToken` instead of `retailerToken` for brand endpoints. Key on `userToken` only for data that
belongs to the person rather than the shop, such as a per-user preference.

### RPC Action (service-to-service, outside `backend/backend-*`)

File layout: `{project}/src/main/kotlin/com/faire/{package}/endpoint/{ActionName}Action.kt`

```kotlin
@Singleton
@TagProductArea(ProductArea.{PRODUCT_AREA})
internal class {ActionName}Action @Inject internal constructor(
) : WebAction, {Service}{RpcMethod}BlockingServer {

    @Authenticated(allowAnyService = true) // or @BackendAccess
    @EndpointPriority(Priority.{PRIORITY})
    @Post("{url-path}") // optional: also expose over HTTP for tools; clients should call an HTTP Action instead
    override fun {RpcMethod}(request: {RpcMethod}Request): {RpcMethod}Response {
        return {RpcMethod}Response()
    }
}
```

RPC skeleton note: if you’re adding a new RPC between services and want to create an empty request/response first (before adding fields), follow the `create-rpc-endpoint` skill.

---

## Step 5: Input Validation

If any request fields need validation (from quiz question 10), follow the `endpoint-input-validation`
skill and add `@EnableInputValidation` to the method.

---

## Step 6: Build, Lint & Test

```bash
bazel build //{project}/...   # see run-bazel
```

Re-run detekt if it auto-fixed issues.

**Tests — load `kotlin-testing` before writing any test.** Choose levels there before opening a
source set. Use nearby files for fixtures/wiring only. Do **not** choose a source set by copying
a nearby oversized integration suite.

Default composition for a new monolith endpoint (`backend/backend-*`):

- **Unit** — pure validation, transforms, merge/sort/cursor/filter helpers
  (`refactor-extract-unit-tests` when extraction is needed).
- **Component** — service / fetcher / handler behavior with real collaborators
  (`create-component-test`).
- **Integration (MVIC)** — typically one happy-path ingress smoke per endpoint, plus
  justified high-severity boundaries (auth/IDOR via `backend-authz-object-access`).
  Keep `*Api` / `*Action` coverage at this layer only for HTTP/Action wiring.

Non-monolith services: follow `kotlin-testing` (unit + service integration; do not force the
monolith component model).
