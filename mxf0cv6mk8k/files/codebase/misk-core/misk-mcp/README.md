# misk-mcp (temporary copy)

A trimmed, Apache-2.0 copy of upstream
[`misk-mcp`](https://github.com/cashapp/misk/tree/9f75c59/misk-mcp) at release
`2026.05.30.235949-9f75c59` (sources are identical through `2026.11.24.174009-92094cc`).

It exists because the published `misk-mcp` jar is compiled against a newer Misk ABI
than the repo-wide pin (`2026.02.19.221444-5584a37`): it calls
`misk.metrics.v2.Metrics.histogram$default`, which the pinned `misk-metrics` only
exposes as `Metrics$DefaultImpls.histogram$default`. Compiling the same sources here
links against the pinned Misk and the pinned `kotlin-sdk` (`0.10.0`).

Packages and public names match upstream (`misk.mcp.*`), so consumers depend on
`//misk-core/misk-mcp/src/main/kotlin:misk_mcp` and need no source changes when
switching to the published artifact once upstream includes the patches below.

## Do not modify this project

This directory is a copy of upstream source, not first-party code. See `AGENTS.md` for the agent-facing rule on
accepted changes before editing anything here.

## Differences from upstream

- KDoc removed; repo formatting and detekt fixes applied.
- Not copied: WebSocket transport (`McpWebSocket`, `McpStreamManager.withWebSocket`),
  `McpGet` / `McpDelete`, `McpSessionHandler` / `McpSessionHandlerModule` /
  `McpSessionId`, `McpResourceTemplate` / `McpResourceTemplateModule`,
  `MetaAware*Tool`, and `TypedElicitation` (needs `kotlin-sdk` `0.11.0`).
- `McpServerModule.create` keeps only the `groupAnnotation: KClass<out Annotation>?`
  overload; pass `groupAnnotation = MyGroup::class` instead of `create<MyGroup>(...)`.
- Removed the deprecated `McpStreamManager.withResponseChannel` and the public
  `EmptyJsonArray` value.
- Upstream patches applied verbatim to `src/main`, with their unit tests copied to
  `src/test/kotlin/misk/mcp/`:

  - [cashapp/misk#4063](https://github.com/cashapp/misk/pull/4063) (merged): `McpTool.title` uses
    `open val title: String get() = name`, so the default title is not read as `null`
    during `McpTool.<init>()` before subclasses set `name`. Test: `McpToolTitleTest`.
  - [cashapp/misk#4064](https://github.com/cashapp/misk/pull/4064) (merged): `McpTool.handler` decodes
    `(request.arguments ?: EmptyJsonObject)`, so `tools/call` requests that omit
    `arguments` work for no-input and defaulted-input tools. Test: `McpToolHandleArgumentsTest`.
  - [cashapp/misk#4104](https://github.com/cashapp/misk/pull/4104): `McpServerConfig` accepts an optional
    `icons: List<McpIconConfig> = listOf()`, mapped via `asIcon()` onto `Implementation.icons` in
    `MiskMcpServer` so servers can advertise `serverInfo.icons` on `initialize`. Tests:
    `McpConfigTest`, `McpIconConfigTest`.
  - [cashapp/misk#4105](https://github.com/cashapp/misk/pull/4105) (merged):
    `JsonSchemaExtensions` requires the `type` discriminator on polymorphic class and
    object variants, matching `McpJson` decoding. Test: `JsonSchemaDiscriminatorTest`.
  - [SDI-2173](https://linear.app/faire/issue/SDI-2173), upstream
    [cashapp/misk#4113](https://github.com/cashapp/misk/pull/4113) (`McpToolAuthorizer`) and
    [Nava2/misk#13](https://github.com/Nava2/misk/pull/13) (access annotations, upstream after
    [cashapp/misk#4112](https://github.com/cashapp/misk/pull/4112)): per-tool access control.
    `McpToolAuthorizer.Factory` is multibound; a caller may call a tool only if every authorizer
    allows them. misk-mcp binds `AccessAnnotationMcpToolAuthorizer.Factory`, which applies
    `@Authenticated`, `@Unauthenticated` and registered `AccessAnnotationEntry` annotations on the
    `handle` MCP invokes, like `AccessInterceptor`. `tools/list` lists every tool; a denied
    `tools/call` returns `Not authorized to call tool <name>` with `isError = true` before
    arguments are decoded and records `McpMetrics.ToolCallOutcome.Unauthorized`. Authorizers are
    created once, when the first server is created (`McpToolAuthorizers`), so misplaced or
    contradictory annotations and duplicate tool names fail every request to that server. The caller is
    captured per request through `McpSessionCaller`. Differences from upstream: no
    `MetaAwareTool` handling (not in this copy), and the pinned Misk lacks
    `misk.security.authz.AccessAnnotationPolicy` and `MiskCaller.allowAll`, so
    `AccessAnnotationMcpToolAuthorizer` mirrors the pinned `AccessInterceptor` rules. Tests:
    `McpToolAuthorizerTest`, `AccessAnnotationMcpToolAuthorizerTest`, `McpServerModuleTest`.

  The copied tests use AssertJ and `runBlocking` instead of `kotlin.test` and
  `kotlinx-coroutines-test`, which are not pinned in this repo. Upstream's
  `McpServerActionTest` and `McpServerIconTest` additions are covered by
  `McpServerModuleTest` (`initialize advertises tool and prompt capabilities`,
  `initialize returns configured server icons`, `tool title defaults to its name`,
  `tools call without arguments runs a no-input tool`).

Install `McpServerModule` before `MiskWebModule` / `WebServerTestingModule`: Misk picks
the first matching `Unmarshaller.Factory`, and Misk's JSON unmarshaller otherwise claims
`@RequestBody JSONRPCMessage`.

## Deleting this target

Tracked under [SDI-328](https://linear.app/faire/issue/SDI-328/upgrade-misk-to-20260530235949-9f75c59-across-fairebackend)
(Misk upgrade) and [LQ-2192](https://linear.app/faire/issue/LQ-2192/transport-line-up-misk-mcp-with-our-kotlin-sdk-and-ktor-pins)
(Brand MCP transport alignment). Once the repo's Misk pin is at or past
`2026.05.30.235949-9f75c59`:

1. Verify the target upstream `misk-mcp` release includes all patches carried here —
   [cashapp/misk#4064](https://github.com/cashapp/misk/pull/4064) (decoding
   `EmptyJsonObject` (`{}`) when `CallToolRequest.arguments` is omitted on `tools/call`),
   [cashapp/misk#4063](https://github.com/cashapp/misk/pull/4063) (`open val title: String get() = name`),
   [cashapp/misk#4104](https://github.com/cashapp/misk/pull/4104) (`McpServerConfig.icons` /
   `McpIconConfig` advertising `serverInfo.icons` on `initialize`), and
   [cashapp/misk#4105](https://github.com/cashapp/misk/pull/4105) (requiring the `type`
   discriminator on polymorphic class and object variants), and
   [SDI-2173](https://linear.app/faire/issue/SDI-2173) (`McpToolAuthorizer` and access
   annotations on MCP tools) — or keep/port caller-side handling
   before switching callers (`brand-mcp`, `release-tool`, etc.).
2. Add `com.squareup.misk:misk-mcp` to `MODULE.bazel` (excluding `io.ktor:*`, like
   `kotlin-sdk`) and repin.
3. Replace `//misk-core/misk-mcp/src/main/kotlin:misk_mcp` with
   `@maven//:com_squareup_misk_misk_mcp` in every BUILD file.
4. Delete `misk-core/misk-mcp/`.
