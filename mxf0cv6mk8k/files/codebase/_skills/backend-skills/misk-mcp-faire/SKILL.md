---
name: misk-mcp-faire
description: >
  Build, wire, review, or test Misk MCP servers and tools in Faire/backend using
  misk-mcp and misk-mcp-faire, across both Portkey-fronted internal servers
  and customer-facing OAuth servers. Use whenever creating or modifying an MCP server,
  @McpPost endpoint, MCP tool, tool hints (readOnlyHint, destructiveHint, idempotentHint,
  openWorldHint), error mapping, per-tool authorization, or MCP tests.
paths:
  - misk-core/misk-mcp-faire/**
  - misk-core/misk-mcp/**
  - misk-core/misk-portkey-auth/**
  - "**/mcp/**/*.kt"
  - "**/*Mcp*.kt"
metadata:
  id: a174b8ef-f81e-4d9b-a2aa-425c5a3b83d9
  version: 1
  product_area: INFRA
---

# Misk MCP Servers and Tools (`misk-mcp-faire`)

`misk-mcp` and `misk-mcp-faire` provide Faire's auth-agnostic MCP server, schema, error-mapping, and authorization layer.

Reference implementations can be found in:

- `release-tool/.../mcp/`: internal server
- `brand-mcp/`: customer-facing OAuth server

## Libraries and Build Setup

| Library             | Bazel target                                                      | Role                                                              |
| ------------------- | ----------------------------------------------------------------- | ----------------------------------------------------------------- |
| `misk-mcp`          | `//misk-core/misk-mcp/src/main/kotlin:misk_mcp`                   | Vendored copy of upstream `cashapp/misk` `misk-mcp`.              |
| `misk-mcp-faire`    | `//misk-core/misk-mcp-faire/src/main/kotlin:misk_mcp_faire`       | Auth-agnostic Faire MCP layer (`FaireMcpModule`, `FaireMcpTool`). |
| `misk-portkey-auth` | `//misk-core/misk-portkey-auth/src/main/kotlin:misk_portkey_auth` | Portkey header and Okta capability auth for internal servers.     |

- Never add Faire-specific behavior to `misk-core/misk-mcp/`; put it in `misk-mcp-faire` or the calling service.
- Depend on `@maven//:io_modelcontextprotocol_kotlin_sdk_server_jvm` and `@maven//:org_jetbrains_kotlinx_kotlinx_serialization_json_jvm` with `kt_jvm_library_with_faire_plugins`.
- Set `extra_linkage_package_prefixes = MISK_LINKAGE_PACKAGE_PREFIXES + MCP_LINKAGE_PACKAGE_PREFIXES` (`//bazel:img.bzl`) on `faire_service_image`.

---

## 1. Wiring a Misk MCP Server

### Shared Server Module & Streamable HTTP Wiring

- Install `McpServerModule` **before** `FaireMiskServiceModule` / `MiskWebModule` / `WebServerTestingModule`.
- Install `FaireMcpModule` **alongside** `McpServerModule.create(...)` when gating `FaireMcpTool`s with `@RequiredCapabilities`.
  - Multibind a custom `McpToolAuthorizer.Factory` instead of `FaireMcpModule` when per-tool grants use OAuth scopes rather than `CapabilityEnum`.
- **Keep `INSTRUCTIONS` to 1–2 sentences**; serve multi-step workflow guidance from an `McpResource`.
  - **Only** resolve session instructions dynamically when write or feature surfaces are gated.
- **Expose exact `POST /mcp` (`^/mcp$` on ingress, never `/mcp.*`)** with `@McpPost` and `@DoNotLogRequest`, delegating to `mcpStreamManager.withSseChannel(sendChannel) { handleMessage(message) }`.
- **Never trust caller identity in tool arguments or JSON-RPC `_meta`**: read verified identity and permissions only from Misk `ActionScoped` or request-scoped state populated at admission.

```kotlin
@OptIn(ExperimentalMiskApi::class)
internal class MyServiceMcpModule(
    private val config: McpConfig,
) : KAbstractModule() {
    override fun configure() {
        install(FaireMcpModule)
        install(
            McpServerModule.create(
                name = SERVER_NAME,
                config = config,
                instructionsProvider = Provider { INSTRUCTIONS },
            ),
        )
        install(WebActionModule.create<MyServiceMcpAction>())
        install(McpResourceModule.create<MyServiceUsageResource>())
        install(McpToolModule.create<GetWidgetMcpTool>())
        install(McpToolModule.create<UpdateWidgetMcpTool>())
    }

    companion object {
        const val SERVER_NAME = "my_service"
        const val INSTRUCTIONS =
            "Inspect and manage widgets. Read my-service://guides/usage before choosing a tool."
    }
}
```

Add `val mcp: McpConfig` to your service's Misk `Config` data class and configure `<service>-common.yaml`:

```yaml
mcp:
  my_service:
    version: 1.0.0
```

### Caller Profile A: Internal Employee / Agent Servers (`@PortkeyUserAccess`)

- Install `PortkeyUserAuthModule` **before** `FaireMiskServiceModule`, using a dedicated per-service Portkey header secret.
- Pair with `OktaUserGroupsModule.create(...)` to resolve verified `@faire.com` / `@ext.faire.com` callers' Okta groups onto `MiskCaller.capabilities`.
- Annotate `post(...)` with `@McpPost`, `@PortkeyUserAccess`, `@DoNotLogRequest`, and method-level `@RequiredCapabilities([...])` (never `@Unauthenticated`, never on the class, and never empty `[]`).
  - Omitting `@RequiredCapabilities` on `post(...)` does not fail startup; explicitly test that callers missing the baseline capability are rejected.

```kotlin
@OptIn(ExperimentalMiskApi::class)
@Singleton
@TagProductArea(ProductArea.MY_SERVICE)
internal class MyServiceMcpAction @Inject constructor(
    private val mcpStreamManager: McpStreamManager,
) : WebAction {
    @McpPost
    @PortkeyUserAccess
    @RequiredCapabilities([CapabilityEnum.VIEW_MY_SERVICE])
    @DoNotLogRequest
    suspend fun post(
        @RequestBody message: JSONRPCMessage,
        sendChannel: SendChannel<ServerSentEvent>,
    ) {
        mcpStreamManager.withSseChannel(sendChannel) { handleMessage(message) }
    }
}
```

### Caller Profile B: Customer-Facing MCP Servers (OAuth 2.1)

- **OAuth 2.1 Bearer admission & RFC 9728 discovery**: serve public `GET /.well-known/oauth-protected-resource` and introspect `Authorization: Bearer <token>` on `POST /mcp` before dispatch.
  - Return HTTP `401` with `WWW-Authenticate` when missing, blank, or inactive.
- Validate `Origin` against the server's resource URL (`403`) and require `Accept` to include both `application/json` and `text/event-stream` (`406`).
- Bind the verified customer principal and OAuth grant scopes into `MiskCaller` or `ActionScoped` state ahead of `mcpStreamManager.withSseChannel`, and keep customer-facing and internal/admin MCP servers separate (`backend-authz-capabilities`).
- Enforce per-tool OAuth scopes before tool execution via a multibound `McpToolAuthorizer.Factory`, and re-validate credentials on authoritative downstream API calls rather than relying on cached introspection alone.
- **Tenant isolation & response scoping**: derive the acting brand, retailer, or user from the verified principal — never from tool arguments — and enforce object ownership on every lookup or mutation (`backend-authz-object-access`).
  - Return purpose-built, viewer-scoped DTOs that omit internal fields and counterparty payment, financial, or unauthorized PII data (`backend-authz-response-data`).

---

## 2. Two-Layer Tool Authorization

Enforce authorization at two layers:

1. **HTTP admission (`POST /mcp`)**: reject unauthenticated or unauthorized callers with HTTP `401` / `403` before `mcpStreamManager.withSseChannel` opens an SSE stream.
2. **Per-tool `tools/call` (`McpToolAuthorizer.Factory`)**: authorize the tool's required capability or OAuth scope against `ActionScoped<MiskCaller?>` before decoding tool arguments (`misk-mcp` leaves `tools/list` unfiltered unless customized).

When using `FaireMcpModule` (`RequiredCapabilitiesMcpToolAuthorizer`, internal `CapabilityEnum` servers):

- Register only `FaireMcpTool` subclasses on the server.
- Place `@RequiredCapabilities([...])` on `execute(request)` — never on the class, never on another method, and never empty (`[]`).
- **Read-only tools (`readOnlyHint = true`)**: may omit `@RequiredCapabilities` to inherit the endpoint's baseline gate, or declare stricter capabilities on `execute(request)`.
- **Mutating tools (`readOnlyHint = false`)**: **must** declare non-empty `@RequiredCapabilities([...])` on `execute(request)`, even when matching the endpoint's baseline capability.
- Do not drop inherited `execute(request)` capabilities when overriding; superclass and subclass capabilities are unioned.

---

## 3. Authoring Tools with `FaireMcpTool`

### Tool Skeleton

Pass tool metadata and hints to `FaireMcpTool<Req, Resp>(...)` (use `EmptyInput` for zero-arg tools) and annotate the tool or its shared base class with `@TagProductArea`:

```kotlin
@OptIn(ExperimentalMiskApi::class)
@Singleton
@TagProductArea(ProductArea.MY_SERVICE)
internal class UpdateWidgetMcpTool @Inject constructor(
    private val widgetService: WidgetService,
    private val caller: ActionScoped<MiskCaller?>,
) : FaireMcpTool<UpdateWidgetRequest, UpdateWidgetResponse>(
    name = "update_widget",
    description = "Update a widget's state. Idempotent when already in target_state.",
    readOnlyHint = false,
    destructiveHint = false,
    idempotentHint = true,
    openWorldHint = false,
) {
    @RequiredCapabilities([CapabilityEnum.MANAGE_WIDGETS])
    override fun execute(request: UpdateWidgetRequest): ToolResult {
        val actor = caller.get()?.user
            ?: throw ApiException.unauthorized("Authenticated user caller is required.")
        val updated = widgetService.updateState(
            widgetToken = request.widget_token.toToken(),
            targetState = request.target_state,
            effectiveAt = request.effective_at,
            actor = actor,
        )
        return ToolResult(UpdateWidgetResponse(widget_token = updated.token.string, state = updated.state))
    }
}
```

- Keep `execute(request)` synchronous and thin: read verified caller context from `ActionScoped` state, delegate domain work to injected services, and return `ToolResult(response)`.
- Use `protected val logger` for logging (`mcp_tool` and product-area MDC tags are attached automatically).

### Typed `@Serializable` Inputs and Outputs

```kotlin
@Serializable
internal data class UpdateWidgetRequest(
    @Description("Widget token.")
    val widget_token: String,
    @Description("Desired widget lifecycle state.")
    val target_state: WidgetStateWire,
    @Serializable(with = IsoInstantSerializer::class)
    @Description("Optional effective timestamp in ISO-8601 UTC.")
    val effective_at: Instant? = null,
) {
    init {
        require(widget_token.isNotBlank()) { "widget_token must not be blank" }
    }
}

@Serializable
internal enum class WidgetStateWire {
    @SerialName("active")
    ACTIVE,

    @SerialName("paused")
    PAUSED,
}
```

- Use `kotlinx.serialization` `@Serializable` DTOs **only** at the MCP boundary; keep Wire and Gson elsewhere.
- Use `@Serializable data class` (or `EmptyInput` / `@Serializable data object` for zero-arg inputs) for root `Req` and `Resp` types — never a root `sealed interface`.
  - Nest `sealed interface` unions inside an enclosing `data class` using the `"type"` discriminator.
- Name DTO properties in `snake_case` directly without `@SerialName`, and annotate non-obvious input and output fields with `@misk.mcp.Description(...)`.
- Keep required fields non-nullable without defaults; give optional fields a default (`= null` or a domain default).
- Use `@Serializable enum class` with lowercase `@SerialName` values, serialize `Instant` with a `PrimitiveKind.STRING` ISO-8601 `KSerializer<Instant>`, and validate request invariants in `init { require(...) }`.

### Tool Annotations (`ToolAnnotations`)

| Parameter         | Default        | Rule                                                                                                                                                                             |
| ----------------- | -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `readOnlyHint`    | _(required)_   | `true` **only** when the tool mutates no state. Set `false` on every state-changing tool (MCP clients ignore `destructiveHint` and `idempotentHint` when `readOnlyHint = true`). |
| `destructiveHint` | `false`        | `true` only on `readOnlyHint = false` tools that delete, cancel, or irreversibly overwrite data; `false` for additive or reversible writes.                                      |
| `idempotentHint`  | `readOnlyHint` | `true` when repeating an identical call has no additional effect; `false` when calls append or create new records.                                                               |
| `openWorldHint`   | `false`        | `true` when reaching systems or services outside the server's closed local store; `false` when bounded to local state.                                                           |

### Error Handling and Customer-Facing Safety

- Do **not** wrap `execute(request)` in `try/catch` to format 4xx errors. `FaireMcpTool` maps client 4xx `ApiException`s (excluding `ExternalException` and `InternalServiceException`) and Misk 4xx `WebActionException`s (excluding `ClientClosedRequestException`) to `CallerError`, and masks 5xx, upstream/internal service, and unexpected exceptions as `InternalError`.
- Override `classifyForMcp(exception)` to surface domain validation exceptions as `CallerError`.
- Override `handleException(request, exception)` (delegating to `super.handleException(request, exception)`) only for side effects such as metrics or quota refunds.
- **Customer-safe error & schema hygiene**: never leak stack traces, internal service or table names, or unredacted downstream exception bodies in `CallToolResult(isError = true)` messages or `@Description` schemas (`CallerError` surfaces `ApiException.message` and `WebActionException.responseBody` verbatim unless overridden). Fail closed with `NotFoundException` or `ForbiddenException` on cross-tenant lookups (`backend-authz-object-access`).
- On customer-facing or untrusted-data servers, wrap untrusted text in delimiter tags before returning it and guard destructive or high-volume writes with explicit confirmation and rate budgets.

```kotlin
override fun classifyForMcp(exception: Throwable): McpExceptionClassification = when (exception) {
    is InvalidWidgetTransitionException -> McpExceptionClassification.CallerError(
        exception.message ?: "Invalid widget state transition.",
    )
    else -> super.classifyForMcp(exception)
}
```

---

## 4. Testing

Load `kotlin-testing` to select the lightest test tier:

1. **Unit tests (`src/test`)**:
   - Test DTO `init { require(...) }` rules (one valid and one invalid case per constraint) and `generateJsonSchema<MyRequest>()`.
   - Install `McpServerModule`, `FaireMcpModule` (or your `McpToolAuthorizer.Factory` module), and your `McpToolModule`s in a test injector and resolve `MiskMcpServer` to validate root schemas and authorizer rules.
   - Test only the expected domain errors your tool throws and any custom `classifyForMcp` / `handleException` overrides; do not re-test `FaireMcpTool`'s built-in exception handling.
2. **Component tests (`src/componentTest`)**:
   - Exercise tools through a reusable `ActionScope` caller fixture against in-process persistence or fake upstream clients.
   - Verify every gated tool rejects callers missing its required capability or scope (`mcpStreamManager.withSseChannel(channel) { handleMessage(message) }` returns `"Not authorized to call tool <name>"` with `isError = true` and no side effects).
   - Verify forged identity or tenant fields in arguments or `_meta` are ignored.
   - On customer-facing servers, add cross-tenant negative tests (tenant A passing tenant B's object token is denied) and assert internal or counterparty fields are absent from tool responses.
3. **HTTP / SSE integration test (`src/integrationTest`, one per server)**:
   - Keep a single `@MiskTest(startService = true)` test class with production module ordering covering transport and admission only: `initialize`, `tools/list`, and the expected auth/admission rejections your server returns before SSE opens.
