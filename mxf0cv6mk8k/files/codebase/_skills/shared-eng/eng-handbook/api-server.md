| [← API Design at Faire](./api.md) | [Table of Contents](./index.md#api-documentation) | [Calling APIs →](./api-client.md) |
| :-------------------------------- | :-----------------------------------------------: | --------------------------------: |

---

# Implementing APIs

This guide covers how to build API endpoints at Faire. For shared fundamentals like request flow
and HTTP status codes, see [API Design at Faire](./api.md). For how to call APIs, see
[Calling APIs](./api-client.md).

## At a Glance Flow

Use this as the quick map before diving into section details:

1. **Define the contract** - request/response protos and route/auth shape
   ([Defining Inputs and Outputs](#defining-inputs-and-outputs), [API is a Contract](#api-is-a-contract))
2. **Pick implementation pattern** - WebAction, gRPC, or JAX-RS
   ([Choosing the Right Pattern](#choosing-the-right-pattern))
3. **Understand request exposure** - frontend routing, service traffic, external platforms
   ([How APIs Are Exposed](#how-apis-are-exposed))
4. **Protect the endpoint** - user/service auth and resource checks
   ([Server Authentication and Authorization](#server-authentication-and-authorization))
5. **Handle failures and readiness** - errors, performance controls, test-only safeguards
   ([Error Handling](#error-handling), [Performance](#performance), [Testing](#testing))

## Choosing the Right Pattern

The following decision tree provides guidance for selecting the appropriate API pattern:

```mermaid
graph TD
    A{Is this new development?}
    A -->|Yes - New feature| B[Create/extend service project]
    A -->|No - Maintaining existing| C{Where is existing code?}

    B --> D{What kind of API?}
    D -->|User-facing HTTP| E[✓ Use WebAction with @UserSession]
    D -->|Service-to-service| F[✓ Define gRPC service + implement with WebAction]

    C -->|backend/backend-*| G[✓ Use JAX-RS]
    C -->|Service project| D
```

**Quick guidelines:**

- **New feature development?** → Create or extend a service project, use
  [WebAction](https://cashapp.github.io/misk/actions/#web-actions)
- **User-facing endpoint in service?** → Use
  [WebAction](https://cashapp.github.io/misk/actions/#web-actions) with
  `@UserSession`
- **Service-to-service?** → Define gRPC service, implement with
  [WebAction](https://cashapp.github.io/misk/actions/#grpc-actions)
- **Maintaining existing monolith code?** → Use JAX-RS

> [!TIP]
> When working in the monolith (`backend/backend-*`), consider whether migrating the functionality
> to a service project is feasible as part of the work.

## API is a Contract

APIs form long-term contracts between systems. Once an API is widely used, changing it becomes
costly - you may need to coordinate with multiple teams, maintain backward compatibility, or
support multiple versions indefinitely. A few minutes of careful thought upfront can save
significant effort later.

### What Makes Up an API Contract

Every API contract includes:

1. **Route** - the URL path pattern
2. **HTTP method** - GET, POST, PUT, DELETE, PATCH
3. **Path parameters** - dynamic segments in the URL (e.g., `{tenant_id}`)
4. **Query parameters** - key-value pairs in the query string
5. **Request body** - the proto message (for POST/PUT/PATCH)
6. **Response body** - the proto message
7. **Authentication** - who can call this API and what permissions they need

When understanding an existing API, examine both the proto definitions AND the endpoint
implementation for the complete picture.

### Before You Implement

Ask yourself:

- **Is this the right abstraction?** Will this API make sense as the product evolves?
- **Is the naming clear?** Will other engineers understand what this endpoint does?
- **Who are the consumers?** Are you designing for one caller or many? Internal or external?
- **How will you evolve this API?** If requirements change, can you add fields or capabilities
  without breaking existing callers?

### Further Reading

- [Faire API Guidelines][api-guidelines] - Checklist of best practices for URL naming,
  HTTP verb usage, response design, pagination, and security patterns

[api-guidelines]: https://github.com/Faire/styleguide-api/blob/main/new-api-guidance.md

## Defining Inputs and Outputs

Request and response types are defined as [Protocol Buffer](https://protobuf.dev/) messages. This
applies to all API patterns - WebAction, JAX-RS, and gRPC.

### Proto Messages

Proto messages are defined in the [`protos/`](https://github.com/Faire/backend/tree/main/protos) directory:

```proto
syntax = "proto2";
package faire.ping;

message PingRequest {
  // The message to echo back
  optional string message = 1;

  // Optional: specify response delay for testing (0-5000ms)
  optional int32 delay_ms = 2 [
    (.faire.protobuf.validation.int32Rules).gte = 0,
    (.faire.protobuf.validation.int32Rules).lte = 5000
  ];

  // Optional: include server metadata in response
  optional bool include_metadata = 3;
}

message PongResponse {
  // The echoed message
  optional string message = 1;

  // Server timestamp when request was processed
  optional int64 processed_at_ms = 2;

  // Optional server metadata
  optional ServerMetadata metadata = 3;
}

message ServerMetadata {
  optional string server_id = 1;
  optional string region = 2;
  optional int64 uptime_ms = 3;
}
```

Protocol Buffer options allow defining Faire-specific field semantics and validation:

- **Type-safe tokens:** [`.faire.common.tokenType`][token-type] for entity references
  (e.g., `BRAND`, `PRODUCT`)
- **Field validation:** [`.faire.protobuf.validation`][validation] for constraints
  (ranges, required fields)

[token-type]: https://github.com/Faire/backend/blob/main/protos/protos-backend-token/src/main/proto/faire/common/token.proto
[validation]: https://github.com/Faire/backend/blob/main/protos/protos-core-proto-extensions/src/main/proto/faire/proto-extensions/protobuf.proto

### Supporting Multiple Formats

Proto messages can be serialized as either JSON or binary protobuf. The framework automatically
handles conversion based on client headers:

- `Content-Type` header specifies the request body format
- `Accept` header specifies the desired response format

To support both formats, declare multiple content types in your endpoint annotations. The specific
annotations vary by framework - see the Content Type Annotations section under
[WebAction APIs](#webaction-apis) or [JAX-RS APIs](#jax-rs-apis-monolith).

### What's NOT in Protos

Proto messages define **request body** and **response body** only. Path parameters, query
parameters, and authentication requirements are defined in the endpoint code, not in protos.

```kotlin
@Post("/{tenant_token}/ping")
fun ping(
    @PathParam("tenant_token") tenantId: Token<TENANT>,  // From URL path - not in proto
    @QueryParam("trace") trace: Boolean?,                 // From query string - not in proto
    @RequestBody request: PingRequest,                     // From request body - defined in proto
): PongResponse                                            // Response body - defined in proto
```

### Further Reading

- [Protocol Buffers](https://protobuf.dev/) - Request/response serialization format

## Documenting Your API

Use the [`@Docs`][docs-annotation] annotation to provide a brief description of your endpoint:

[docs-annotation]: https://github.com/Faire/backend/blob/main/core/core-endpoints/src/main/kotlin/com/faire/api/Docs.kt

```kotlin
@Post("/api/ping")
@Docs("Echo a message back to the caller with server timestamp")
fun ping(@RequestBody request: PingRequest): PongResponse
```

The description should be concise (one sentence) and explain what the endpoint does from the
caller's perspective. This documentation is surfaced in internal API tooling.

**Tips for good API documentation:**

- **Focus on the "what"** - describe what the endpoint does, not how it's implemented
- **Include key constraints** - mention important limitations
  (e.g., "Returns up to 100 items per page")
- **Specify the audience** - if the endpoint is for a specific user type, mention it
  (e.g., "For brand users only")

Proto field comments also serve as documentation - use them to explain field semantics:

```proto
message PingRequest {
  // The message to echo back. Maximum 1000 characters.
  optional string message = 1;
}
```

## WebAction APIs

[WebAction](https://cashapp.github.io/misk/actions/#web-actions) is the
[Misk](https://github.com/cashapp/misk)-based framework for APIs in service projects
([`retailers/`](https://github.com/Faire/backend/tree/main/retailers),
[`catalogs/`](https://github.com/Faire/backend/tree/main/catalogs),
[`messenger/`](https://github.com/Faire/backend/tree/main/messenger), etc.). If you're working
outside the monolith, this is the standard approach.

Here's what a typical WebAction looks like:

```kotlin
@Singleton
@TagProductArea(ProductArea.PING_PONG)
internal class PingAction @Inject internal constructor(
    private val pingService: PingService,
) : WebAction {

    @Post("/api/ping")
    @RequestContentType(APPLICATION_JSON)
    @ResponseContentType(APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER])
    fun ping(@RequestBody request: PingRequest): PongResponse {
        return pingService.ping(request)
    }
}
```

The class implements `WebAction` and uses Misk annotations (`@Post`, `@Get`, etc.) to define the
route and content types. While one API method per class is the standard pattern, multiple methods
are acceptable for closely related operations (e.g., list all vs. get one).

### Request Lifecycle (Canonical)

All server-side API patterns at Faire follow the same core lifecycle:

1. **Routing** selects the endpoint from route annotations.
2. **Authentication/authorization** validates caller identity and access annotations.
3. **Deserialization** converts JSON/protobuf into request types.
4. **Handler execution** runs business logic.
5. **Serialization + observability** emits response, metrics, and logs.

WebAction-specific detail: method annotations define full routes directly (for example,
`@Post("/api/ping")`), and gRPC handlers additionally implement the generated server interface.

### Access Control

WebAction supports user authentication (`@UserSession`, `@RequiredCapabilities`) and service
authentication (`@BackendAccess`, etc.). See
[Server Authentication and Authorization](#server-authentication-and-authorization) for available
annotations and guidance.

### Content Type Annotations

Request and response types use proto messages (see
[Defining Inputs and Outputs](#defining-inputs-and-outputs)). Declare supported formats with Misk
annotations:

```kotlin
@Post("/api/ping")
@RequestContentType(APPLICATION_JSON)
@ResponseContentType(APPLICATION_JSON)
fun ping(@RequestBody request: PingRequest): PongResponse
```

To support both JSON and protobuf:

```kotlin
@RequestContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
@ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
```

### Registering Your Endpoint

To make your WebAction available, register it in a module using `WebActionModule`:

```kotlin
internal object PingModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<PingAction>())
    }
}
```

See [`WebActionModule`][webaction-module] for details.

[webaction-module]: https://github.com/cashapp/misk/blob/master/misk/src/main/kotlin/misk/web/WebActionModule.kt

### External App Integrations

Some APIs are called by external applications running outside Faire's infrastructure, such as
Shopify apps. Use HTTP WebAction endpoints with `@Authenticated(services = [...])` when callers
cannot use internal gRPC/service-mesh credentials.

> [!NOTE]
> This is distinct from internal service-to-service communication, which should use
> [gRPC Services](#grpc-services).

#### Example: Shopify App Integration

The [`shop-integration`](https://github.com/Faire/backend/tree/main/shop-integration) service exposes HTTP endpoints
for Shopify apps:

```kotlin
@Singleton
@TagProductArea(ProductArea.RETAILER_SHOPIFY_APP)
internal class GetRetailerShopifyIntegrationSummaryAction @Inject constructor(
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
    private val retailerLinkManager: RetailerLinkManager,
) : WebAction {

    @Get("$SHOPIFY_RETAILER_APP_API_PATH/app-summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Authenticated(services = ["shopify-retailer-app"])
    fun getAppSummary(): GetRetailerShopifyIntegrationSummaryResponse {
        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForRetailerApp()
        return retailerLinkManager.getRetailerShopifyIntegrationAppSummary(shopifyStoreId)
    }
}
```

How this differs from internal service APIs:

- **Transport:** HTTP/JSON instead of gRPC
- **Authentication:** app/platform credentials (for example Shopify JWT), not service-mesh identity
- **Contract shape:** WebAction route with proto request/response models

### gRPC Services

[gRPC](https://grpc.io/) is the standard for service-to-service communication. It provides strong
typing, code generation, and efficient binary serialization. gRPC services are defined in `.proto`
files and implemented using WebActions.

#### How gRPC Calls Work

gRPC uses [HTTP/2](https://http2.github.io/) for efficient binary communication. Services
authenticate using credentials provided by the infrastructure:

```mermaid
sequenceDiagram
    participant gRPC Client
    participant gRPC Server
    participant Access Control
    participant WebAction
    participant Service Layer

    gRPC Client->>gRPC Server: Ping(request)
    gRPC Server->>Access Control: Check @BackendAccess
    Access Control->>Access Control: Verify service identity
    alt Not Authenticated
        Access Control->>gRPC Client: 401 Unauthorized
    else Not Authorized
        Access Control->>gRPC Client: 403 Forbidden
    else Authorized
        Access Control->>gRPC Server: Continue
        gRPC Server->>gRPC Server: Deserialize protobuf
        gRPC Server->>WebAction: Ping(request)
        WebAction->>Service Layer: Business logic
        Service Layer->>WebAction: Result
        WebAction->>gRPC Server: Return proto response
        gRPC Server->>gRPC Server: Serialize protobuf
        gRPC Server->>gRPC Client: Response
    end
```

#### Access Control

gRPC endpoints use service access annotations (`@BackendAccess`, `@CatalogsAccess`, etc.) to
control which services can call them. See
[Server Authentication and Authorization](#server-authentication-and-authorization) for available
annotations.

#### Defining gRPC Services

gRPC services are defined in Protocol Buffer files using the `service` keyword:

```proto
syntax = "proto2";
package faire.ping;

service PingRPCService {
  rpc Ping(PingRequest) returns (PongResponse);
}

message PingRequest {
  optional string message = 1;
}

message PongResponse {
  optional string message = 1;
  optional int64 processed_at_ms = 2;
}
```

#### Implementing gRPC Services

gRPC services are implemented by WebActions that implement the generated server interface:

```kotlin
@Singleton
@TagProductArea(ProductArea.PING_PONG)
internal class PingAction @Inject constructor(
    private val pingService: PingService,
) : WebAction,
    PingRPCServicePingBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.RETAILER])
    override fun Ping(request: PingRequest): PongResponse {
        return pingService.ping(request)
    }
}
```

Use `@UserSession` on gRPC methods when the call must carry user context from an upstream request.
The user session is forwarded automatically across service hops.

The proto compiler generates:

- **Request/response message classes** (e.g., `PingRequest`)
- **Server interfaces** (e.g., `PingRPCServicePingBlockingServer`)
- **Client stubs** (e.g., `PingRPCServiceBlockingStub`)

#### Registering gRPC Endpoints

gRPC actions are registered the same way as HTTP WebActions:

```kotlin
internal object PingModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<PingAction>())
    }
}
```

### Further Reading

- [Misk Framework](https://github.com/cashapp/misk) - The framework powering Faire's services
- [Misk Web Actions](https://cashapp.github.io/misk/actions/) - WebAction documentation

## JAX-RS APIs (Monolith)

[JAX-RS](https://jakarta.ee/specifications/restful-ws/) (Jakarta RESTful Web Services) is the
framework for REST APIs in the
[`backend/backend-*`](https://github.com/Faire/backend/tree/main/backend) monolith. If you're
working on existing endpoints in the monolith, this is the pattern you'll encounter.

> [!NOTE]
> For new feature development, prefer creating APIs in service projects using [WebAction](#webaction-apis).

Here's what a typical JAX-RS endpoint looks like:

```kotlin
@Singleton
@Path("/api/ping")
@TagProductArea(ProductArea.PING_PONG)
internal class PingApi @Inject constructor(
    private val userSessionProvider: UserSessionProvider,
    private val pingService: PingService,
) {
    @POST
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER])
    fun ping(request: PingRequest): PongResponse {
        val session = userSessionProvider.getOrThrow()
        return pingService.ping(request, session)
    }
}
```

The class uses [`@Path`][jaxrs-path] at the class level to define the base route, with HTTP method
annotations ([`@GET`][jaxrs-get], [`@POST`][jaxrs-post], [`@PUT`][jaxrs-put],
[`@DELETE`][jaxrs-delete], [`@PATCH`][jaxrs-patch]) on methods. Media types are declared with
[`@Consumes`][jaxrs-consumes] and [`@Produces`][jaxrs-produces].

[jaxrs-path]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/path
[jaxrs-get]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/get
[jaxrs-post]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/post
[jaxrs-put]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/put
[jaxrs-delete]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/delete
[jaxrs-patch]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/patch
[jaxrs-consumes]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/consumes
[jaxrs-produces]: https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/produces

### Differences from the Canonical Lifecycle

JAX-RS follows the same lifecycle described in [Request Lifecycle (Canonical)](#request-lifecycle-canonical),
with three practical differences:

- Route matching composes class-level and method-level `@Path` values.
- Path/query extraction uses `@PathParam` and `@QueryParam`.
- Request/response hooks are usually expressed via JAX-RS filters.

Path/query parameter extraction example using [`@PathParam`](https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/pathparam)
and [`@QueryParam`](https://jakarta.ee/specifications/restful-ws/3.1/apidocs/jakarta.ws.rs/jakarta/ws/rs/queryparam):

```kotlin
@GET
@Path("/{id}")
fun getById(
    @PathParam("id") id: String,
    @QueryParam("include_details") includeDetails: Boolean?,
): PongResponse
```

### Access Control

JAX-RS APIs use `@UserSession` for user authentication. See
[Server Authentication and Authorization](#server-authentication-and-authorization) for available
annotations, roles, and guidance on resource-level authorization.

### Content Type Annotations

Request and response types use proto messages (see
[Defining Inputs and Outputs](#defining-inputs-and-outputs)). Declare supported formats with
JAX-RS annotations:

```kotlin
@Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
@Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
fun ping(request: PingRequest): PongResponse
```

### Registering Your Endpoint

To make your JAX-RS endpoint available, register it in a module using `JerseyResourceModule`:

```kotlin
object BackendPingModule : InstallOnceModule() {
    override fun configure() {
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<PingApi>()
            }
        })
    }
}
```

See [`JerseyResourceModule`][jersey-module] for details.

[jersey-module]: https://github.com/Faire/backend/blob/main/core/core-webserver/core-webserver-api/src/main/kotlin/com/faire/webserver/JerseyResourceModule.kt

### Further Reading

- [JAX-RS Specification](https://jakarta.ee/specifications/restful-ws/) - Jakarta REST standard

## How APIs Are Exposed

Understanding how requests reach your API helps you make the right design decisions.

### Frontend Traffic

Frontend requests enter [edge routing][edge-routing] infrastructure and are routed by path to the
service that owns the endpoint:

```mermaid
graph LR
    A[Frontend] --> B[Edge routing]
    B --> C[Owning API Service]
```

- **Edge routing**: Path-based routing at nginx + edge-router
- **Owning API service**: Can be either the monolith (`backend/backend-*`) or a service project

At runtime, edge-router sets routing headers (for example, `X-IF-EDGE-ROUTING-TARGET`), and
`web-proxy` consumes those headers to validate/adjust routing. See
[edge-router package][edge-routing] and
[ProxyRequestAction](https://github.com/Faire/backend/blob/main/web-proxy/src/main/kotlin/com/faire/web_proxy/ProxyRequestAction.kt).

During service extraction, some frontend endpoints still use a bridge through the monolith:

```mermaid
graph LR
    A[Frontend] --> B[Edge routing]
    B --> C[Backend Monolith]
    C -->|gRPC| D[Extracted Service]
```

Do not assume the monolith is always the frontend gateway - route ownership is endpoint-specific.

### Service-to-Service Traffic

Services communicate directly via gRPC, bypassing frontend edge routing and the monolith:

```mermaid
graph LR
    A[Service A] -->|gRPC| B[Service B]
```

Use the appropriate access annotation (`@BackendAccess`, `@CatalogsAccess`, etc.) to control
which services can call your endpoint. See
[Server Authentication and Authorization](#server-authentication-and-authorization).

### External Platforms

External applications (like Shopify apps) can call specific services directly over HTTP,
bypassing both frontend edge routing and the monolith. These endpoints use
`@Authenticated(services = [...])` with platform-specific authentication. See
[External App Integrations](#external-app-integrations).

[edge-routing]: https://github.com/Faire/frontend/tree/main/packages/cloudflare/edge-router

### Making APIs Available to Frontend Code

In addition to runtime routing, a build-time pipeline generates TypeScript clients for frontend
applications:

```mermaid
graph LR
    A[Backend API Code] -->|./gradlew generateWebApiAll| B[endpoints.json]
    A -->|./gradlew generateWebApiAll| C[protos.json]
    B --> D[S3 Bucket]
    C --> D
    D -->|yarn nx g web-api| E[Frontend Repo]
    E -->|nx regenerate web-api| F[TypeScript Clients]
```

1. **Backend CI generates metadata** - The `./gradlew generateWebApiAll` task scans the codebase
   and produces:
   - `endpoints.json` - Complete endpoint metadata (routes, methods, auth requirements, parameters)
   - `protos.json` - Protocol Buffer definitions for request/response types

2. **Artifacts stored in S3** - CI uploads these JSON files to an S3 bucket for frontend consumption

3. **Frontend pulls updates** - Developers use `yarn nx g web-api` to interactively select which
   API changes to pull into their project (an automated process also attempts this daily)

4. **TypeScript generation** - The `nx regenerate web-api` command generates type-safe hooks and
   client code from the JSON files

For how frontend developers consume these APIs, see [Calling APIs](./api-client.md#from-frontend-typescript).

#### Further Reading

- [Pulling in changes from the backend][pulling-changes] - Detailed guide for frontend developers
  updating web-api, including troubleshooting
- [How Web Api code generation works][web-api-codegen] - Technical deep-dive on the generation
  pipeline

[pulling-changes]: https://www.notion.so/faire/Pulling-in-changes-from-the-backend-21d2efb5c25a80f2b760c5a91a89e533
[web-api-codegen]: https://www.notion.so/faire/How-Web-Api-code-generation-works-21d2efb5c25a8028b9f3cb41d05e2f3f

## Server Authentication and Authorization

This section covers how to **protect** your endpoints - controlling who can call them. For how to
**authenticate when calling** APIs, see [Client Authentication](./api-client.md#client-authentication).

Two main scenarios: authenticating **users** (for user-facing APIs) and authenticating **services**
(for service-to-service calls).

### User Authentication

For endpoints called by users, use `@UserSession` or `@RequiredCapabilities`:

| Annotation                           | Link                                                                                                                                                             |
| ------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `@UserSession(allowedRoles = [...])` | [source](https://github.com/Faire/backend/blob/main/core/core-session/core-session-api/src/main/kotlin/com/faire/core/session/UserSession.kt)                    |
| `@RequiredCapabilities([...])`       | [source](https://github.com/Faire/backend/blob/main/core/core-capabilities/core-capabilities-api/src/main/kotlin/com/faire/capabilities/RequiredCapabilities.kt) |

For new code, expect `@RequiredCapabilities` for fine-grained permission checks. See the
[Capabilities & Teams][capabilities-docs] documentation for details on creating capabilities,
assigning them to teams, and rolling them out.

**Available roles** (see [`UserRole`](https://github.com/Faire/backend/blob/main/protos/protos-core-users/src/main/proto/faire/users/user.proto)):

| Role                        | Description         |
| --------------------------- | ------------------- |
| `UserRole.RETAILER`         | Retailer users      |
| `UserRole.MAKER`            | Brand users         |
| `UserRole.ADMIN`            | Admin users         |
| `UserRole.CUSTOMER_SUPPORT` | Support team        |
| `UserRole.MAKER_EDITOR`     | Brand collaborators |

### Further Reading

- [Capabilities & Teams][capabilities-docs] - Framework for fine-grained permissions

[capabilities-docs]: https://www.notion.so/faire/Capabilities-Teams-4cbebdaab23d4a2c91d710520026231b

### Service-to-Service Authentication

For internal service APIs, use specific service annotations:

| Annotation          | Typical use case                                         |
| ------------------- | -------------------------------------------------------- |
| `@BackendAccess`    | Endpoint is intended to be called by backend monolith    |
| `@CatalogsAccess`   | Endpoint is intended to be called by catalogs service    |
| `@AnyServiceAccess` | Broad allowlist when multiple internal services can call |

For the current full list, see the
[`misk/authentication` package](https://github.com/Faire/backend/tree/main/misk-core/misk-core-api/src/main/kotlin/com/faire/misk/authentication/).

To discover new/renamed access annotations quickly, use
[GitHub code search for `annotation class *Access`](https://github.com/Faire/backend/search?q=repo%3AFaire%2Fbackend+path%3Amisk-core%2Fmisk-core-api%2Fsrc%2Fmain%2Fkotlin%2Fcom%2Ffaire%2Fmisk%2Fauthentication+%22annotation+class%22+%22Access%22&type=code).

Prefer specific annotations over `@AnyServiceAccess` - they document which services are expected to call the endpoint.

### Combining User and Service Authentication

Endpoints can require both service authentication AND user context:

```kotlin
@BackendAccess
@UserSession(allowedRoles = [UserRole.RETAILER])
fun getLayout(request: GetLayoutRequest): GetLayoutResponse
```

The calling service must be authenticated, and a valid user session must be present (forwarded via
the `X-IF-WSAT` header).

### Resource-Level Authorization

Role-based checks verify _who_ the user is, but you must also verify they can access the _specific
resource_. This prevents [IDOR vulnerabilities][idor]:

[idor]: https://owasp.org/www-project-web-security-testing-guide/latest/4-Web_Application_Security_Testing/05-Authorization_Testing/04-Testing_for_Insecure_Direct_Object_References

```kotlin
@UserSession
fun getRetailerData(@PathParam("retailer_token") retailerToken: Token<RETAILER>) {
    val session = sessionDataProvider.getOrThrow()
    requireAuth(retailerToken == session.retailerToken || session.isFaireWorker)
    // ...
}
```

See [`requireAuth`][require-auth] for the helper function.

[require-auth]: https://github.com/Faire/backend/blob/main/core/core-endpoints/src/main/kotlin/com/faire/api/ApiValidation.kt

## Request Processing Pipeline

Authentication is just one step in the request processing pipeline. Before your handler code
executes, requests pass through interceptors (Misk) or filters (JAX-RS) for cross-cutting concerns
like logging, metrics, rate limiting, and header validation.

Minimal interceptor example:

```kotlin
class SecureHeadersInterceptor : NetworkInterceptor {
    override fun intercept(chain: Chain): Response {
        val response = chain.proceed(chain.request)
        return response.newBuilder().header("X-Frame-Options", "SAMEORIGIN").build()
    }
}
```

Use this layer when behavior should apply to many endpoints; keep business logic in handlers and
service classes.

### Further Reading

- [Misk Interceptors](https://cashapp.github.io/misk/interceptors/) - Misk interceptor model
- [SecureHeadersInterceptor](https://github.com/Faire/backend/blob/main/web-proxy/src/main/kotlin/com/faire/web_proxy/interceptors/SecureHeadersInterceptor.kt) - Real NetworkInterceptor example
- [SqlStatementCountFilter](https://github.com/Faire/backend/blob/main/backend/backend-webserver/src/main/kotlin/com/faire/webserver/SqlStatementCountFilter.kt) - Real JAX-RS filter example

## Error Handling

Use [`ApiException`][api-exception] for consistent error responses:

[api-exception]: https://github.com/Faire/backend/blob/main/core/core-endpoints/src/main/kotlin/com/faire/api/ApiException.kt

```kotlin
import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.ApiException.Companion.forbidden

// Not found
throw notFound(entityToken = brandToken, message = "Brand not found")

// Bad request
throw badRequest("Invalid page size: must be between 1 and 100")

// Unauthorized
throw unauthorized()

// Forbidden
throw forbidden()
```

These exceptions are automatically converted to appropriate [HTTP status codes](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status):

- `notFound()` → [404 Not Found](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/404)
- `badRequest()` → [400 Bad Request](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/400)
- `unauthorized()` → [401 Unauthorized](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/401)
- `forbidden()` → [403 Forbidden](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/403)

## Performance

### Endpoint Priority

Use [`@EndpointPriority`][endpoint-priority] to control request prioritization during high load:

[endpoint-priority]: https://github.com/Faire/backend/blob/main/core/core-webserver/core-webserver-api/src/main/kotlin/com/faire/priority/EndpointPriority.kt

```kotlin
@EndpointPriority(Priority.CRITICAL)  // Checkout, payments
@EndpointPriority(Priority.HIGH)      // Core user flows
@EndpointPriority(Priority.NORMAL)    // Default
@EndpointPriority(Priority.LOW)       // Background, analytics
```

### Database Read Replicas

Use [`@DarkReads`][dark-reads] for read-heavy endpoints that can tolerate slight staleness:

[dark-reads]: https://github.com/Faire/backend/blob/main/core/core-endpoints/src/main/kotlin/com/faire/api/DarkReads.kt

```kotlin
@DarkReads
fun getProductCatalog(...): CatalogResponse
```

This enables mirrored reads used for load/performance validation. Current behavior is opt-in via
annotation.

### Client-Side Latency Tracking

Use `@TrackClientSideLatency` to monitor end-to-end latency including network time.

## Testing

### Preserving Staging-Only Endpoints

Use [`@DoNotMarkAsUnused`][do-not-mark-unused] to prevent automated cleanup of endpoints that are
only used in staging or test environments:

[do-not-mark-unused]: https://github.com/Faire/backend/blob/main/core/core-endpoints/src/main/kotlin/com/faire/api/DoNotMarkAsUnused.kt

```kotlin
@DoNotMarkAsUnused
@Post("/api/test/reset-state")
fun resetTestState(): ResetResponse
```

Without this annotation, endpoints that aren't called in production may be flagged for removal by
automated tooling. Use this for:

- Staging-only test utilities
- Endpoints used by integration tests but not production code
- Debug endpoints that should remain available in non-production environments

---

| [← API Design at Faire](./api.md) | [Table of Contents](./index.md#api-documentation) | [Calling APIs →](./api-client.md) |
| :-------------------------------- | :-----------------------------------------------: | --------------------------------: |
