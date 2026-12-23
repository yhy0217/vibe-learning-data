---
name: web-filter-interceptor-review
description: >
  Review PRs that add, change, or install HTTP request middleware in `Faire/backend`: Jetty servlet
  filters (`javax.servlet.Filter`) and Jersey filters (`ContainerRequestFilter`,
  `ContainerResponseFilter`, `ResourceFilterFactory`) in the monolith, and Misk interceptors
  (`NetworkInterceptor`, `ApplicationInterceptor`) in extracted services and web-proxy. Use whenever a
  diff touches a `*Filter`, `*FilterFactory`, or `*Interceptor` class on the HTTP request path, or a
  module that installs one. Not for OkHttp client interceptors or non-HTTP "filter" classes.
metadata:
  id: ce4eff40-75d4-49ce-808f-be780ed43ca9
  version: 2
  product_area: WEBSERVER
file_review_triggers:
  - "**/src/main/**/*Filter.kt"
  - "**/src/main/**/*FilterFactory.kt"
  - "**/src/main/**/*Interceptor.kt"
  - "**/src/main/**/*FiltersModule.kt"
  - "**/src/main/**/*InterceptorModule.kt"
  - "**/WebServerServletFiltersModule.kt"
  - "**/WorkerServletFiltersModule.kt"
  - "**/FaireMiskCommonWebModule.kt"
content_review_triggers:
  - "chain\\.doFilter\\("
  - "chain\\.proceed\\("
  - ":\\s*Filter\\b"
  - "javax\\.servlet\\.Filter\\b"
  - "ContainerRequestFilter|ContainerResponseFilter|ResourceFilterFactory|ResourceFilter\\b"
  - "misk\\.web\\.NetworkInterceptor|misk\\.ApplicationInterceptor"
  - ":\\s*NetworkInterceptor(\\.Factory)?\\b|:\\s*ApplicationInterceptor(\\.Factory)?\\b"
  - "multibind<(NetworkInterceptor|ApplicationInterceptor)\\.Factory>"
  - "bind(Request|Response|Resource)Filter\\(\\)"
  - "filter\\(\"[^\"]*\"\\)\\.through\\("
  - "HttpServletResponseWrapper|HttpServletRequestWrapper|ContainerResponseWriter"
  - "takeRequestBody\\(\\)|takeResponseBody\\(\\)|putRequestBody\\(|putResponseBody\\("
---

# Web filter and interceptor review

## Why this skill exists

Jetty filters, Jersey filters, and Misk interceptors run on **every request** to a service and sit
**in front of authentication, logging, metrics, and the endpoint itself**. A bug in one of them is
never local: a missing `return` bypasses auth or double-writes a response, a swallowed exception
turns every 500 into a 200 in the error-rate dashboards, a leaked thread-local attributes one user's
session to the next request on the same Jetty thread. They can be declared and installed from any
module in the repo, so no path-based code owner sees them all. Every finding in this skill traces
back to a real incident or fix in this repo.

## Scope check (do this first)

Only review a class if it is one of these. Otherwise return nothing for that file.

| Layer                              | Identify by                                                                                                                                                                                                                                                                                              | Runs in                                                   |
| ---------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------- |
| **Jetty servlet filter**           | `: Filter` + `override fun doFilter(request, response, chain)` (`javax.servlet`)                                                                                                                                                                                                                         | Monolith (`backend/`), before Jersey                      |
| **Jersey request/response filter** | `ContainerRequestFilter` (`filter(request): ContainerRequest`), `ContainerResponseFilter` (`filter(request, response): ContainerResponse`)                                                                                                                                                               | Monolith, inside Jersey, all resources                    |
| **Jersey resource filter factory** | `ResourceFilterFactory.create(method: AbstractMethod): List<ResourceFilter>` returning per-method `ResourceFilter`s                                                                                                                                                                                      | Monolith, per bound resource method                       |
| **Misk network interceptor**       | `misk.web.NetworkInterceptor` (`intercept(chain: NetworkChain)`), plus a `NetworkInterceptor.Factory`                                                                                                                                                                                                    | Misk services and web-proxy, before marshalling           |
| **Misk application interceptor**   | `misk.ApplicationInterceptor` (`intercept(chain: Chain): Any`), plus an `ApplicationInterceptor.Factory`                                                                                                                                                                                                 | Misk services, after unmarshalling, wraps the action call |
| **Install site**                   | `WebServerServletFiltersModule` / `WorkerServletFiltersModule` (`filter("/*").through(...)`), a `JerseyFiltersModule` subclass (`bindRequestFilter()`, `bindResponseFilter()`, `bindResourceFilter()`), or any `multibind<NetworkInterceptor.Factory>()` / `multibind<ApplicationInterceptor.Factory>()` | Any module                                                |

**Out of scope**: `okhttp3.Interceptor` (outbound client; `chain.proceed(request)` returns a
`Response`, different contract), Kotlin collection `filter {}`, search/Elasticsearch filter query
classes, Kafka/event consumers, and test-only files (`src/test`, `src/integrationTest`,
`src/componentTest`, `testFixtures`). Do not review those here.

## Embedded reference

### The chain contract per layer

| Layer                         | Continue the request                                     | Short-circuit (reject / redirect / serve)                                                                                                            | Read outcome afterwards                                            |
| ----------------------------- | -------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------ |
| Jetty `Filter`                | `chain.doFilter(request, response)` exactly once         | `response.sendError(...)` / `sendRedirect(...)` / set status + `flushBuffer()`, then `return`                                                        | `(response as HttpServletResponse).status`; an exception means 500 |
| Jersey request filter         | `return request` (same instance)                         | `throw ApiException.xxx()` or `WebApplicationException` (mapped by `ExceptionMapper`)                                                                | n/a                                                                |
| Jersey response filter        | `return response` (same instance)                        | mutate `response.httpHeaders` / `response.status`; throwing here is rare (`NotModifiedException`)                                                    | `response.status`, `response.entity`                               |
| Misk `NetworkInterceptor`     | `chain.proceed(chain.httpCall)` exactly once             | `throw ApiException.xxx()` (mapped by installed `ExceptionMapperModule`s) **or** `httpCall.setStatusCodes(code, code)` + headers/body, then `return` | `chain.httpCall.statusCode`, but see "status after exception"      |
| Misk `ApplicationInterceptor` | `return chain.proceed(chain.args)` and return that value | `throw`                                                                                                                                              | the returned value (may be `misk.web.Response<*>`)                 |

### Where each layer is installed and how order is decided

- **Jetty filters (monolith)**: only `backend/src/main/kotlin/com/faire/core/WebServerServletFiltersModule.kt`
  (and `WorkerServletFiltersModule` for workers). Jetty runs them in install order; the file's comments
  document why each sits where it does (`UncaughtExceptionFilter` first and again after
  `AccessLoggingFilter`, `RequestContextFilter` before anything that logs, `LoadSheddingLatencyFilter`
  as early as possible, `UserSessionFilter` before session-dependent filters). A `filter("/*")` in any
  other `ServletModule` is appended with **no ordering guarantee** relative to these.
- **Jersey filters (monolith)**: any `JerseyFiltersModule` subclass, anywhere. They are collected in a
  Guice `Multibinder` set and handed to `GuiceContainer`, so **there is no defined order between Jersey
  filters from different modules**. `ResourceFilterFactory.create(method)` runs **once per resource
  method at startup**, not per request.
- **Misk interceptors**: `misk-core/src/main/kotlin/com/faire/misk/web/FaireMiskCommonWebModule.kt`
  binds the common set, in order, with comments mirroring the monolith file. `NetworkInterceptor`s run
  in multibind order; ones bound with the `BeforeContentEncoding` qualifier run before Misk's own
  tracing and gunzip interceptors. Auth (`UserSessionAuthorizationInterceptor`) is installed later by
  `FaireAuthModule`, and `RequiresMfaInterceptor` right after it by `RequiresMfaModule` (both from
  `FaireMiskServiceModule`). `ApplicationInterceptor`s run after all network interceptors and after
  unmarshalling. Any other module (`web-proxy`, `shop-integration`, `search`, `core-*`) may multibind
  more; those land after the common set in whatever order modules install.
- A `Factory.create(action)` returning `null` (misk) or `listOf()` (Jersey `ResourceFilterFactory`)
  means "not installed for this action". That is where annotation lookups belong.

### Exception paths differ per layer

- **Jetty filter throws**: the exception does **not** pass through Jersey `ExceptionMapper`s. It bubbles
  to `UncaughtExceptionFilter`, which handles a fixed list (`QuietException`, `InterruptedIOException`,
  `NotModifiedException`, `RuntimeTimeoutException`, `RejectedExecutionException`,
  `UriBuilderException`, `ApiException`) and logs everything else as `"uncaught exception in web
filter"` with a 500. `ServletException` wraps the real cause (`rootCause`). So in a Jetty filter,
  reject with `sendError` (and `return`) or throw an `ApiException`; anything else is a 500 + error log.
- **Jersey filter throws**: mapped by the Jersey `ExceptionMapper`s (`ApiException`,
  `WebApplicationException`, ...). This is the normal way to reject in Jersey.
- **Misk `NetworkInterceptor` throws**: caught by Misk's `ExceptionHandlingInterceptor`, which runs
  **after** our network interceptors. Only exception types with an installed `ExceptionMapperModule`
  (see `FaireMiskCommonWebModule`: `ApiException`, `TimeoutException`, `ServiceException`,
  `SessionException`, `IncorrectWriteModeException`, ...) or misk's own
  `UnauthenticatedException`/`UnauthorizedException` map to a specific status; others are 500.
- **Status after an exception (misk)**: because mapping happens later, `chain.httpCall.statusCode` in a
  `finally` block is still the pre-mapping value (usually 200) when `proceed` threw. The correct idiom,
  fixed in #158780 and #158801, is:

  ```kotlin
  var statusCodes: StatusCodes? = null
  try {
      chain.proceed(chain.httpCall)
  } catch (e: Exception) {
      statusCodes = e.toStatusCodes(exceptionMapperResolver)
      throw e
  } finally {
      val statusCode = statusCodes?.http ?: chain.httpCall.statusCode
      ...
  }
  ```

  The monolith equivalent (`AccessLoggingFilter`, `LatencyRecordingFilter`) is
  `val status = if (thrown != null) 500 else response.status`, unwrapping `ServletException.rootCause`
  for logging (#139759).

- `QuietExceptionInterceptor` (misk) and `UncaughtExceptionFilter` (monolith) already suppress
  `QuietException` (client went away). Individual filters should not re-implement that.

### Monolith ↔ Misk counterparts that must stay in sync

The doc comment on each side says "please keep them in sync". If a PR changes one column, check the
other.

| Monolith (Jetty / Jersey)                                                                  | Misk                                                                                              |
| ------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------- |
| `RequestContextFilter`                                                                     | `RequestContextInterceptor`                                                                       |
| `AccessLoggingFilter`                                                                      | `RequestLoggingInterceptor`                                                                       |
| `LatencyRecordingFilter`                                                                   | `RequestLatencyRecordingInterceptor`                                                              |
| `HttpMetricsFilter` / `ApdexFilter`                                                        | `HttpMetricsInterceptor` / `ApdexInterceptor`                                                     |
| `RequestSizeFilter` / `ResponseSizeFilter`                                                 | `RequestSizeInterceptor` / `ResponseSizeInterceptor`                                              |
| `DeadlineFilter`                                                                           | `DeadlineInterceptor`                                                                             |
| `LoadSheddingLatencyFilter` / `UrlConcurrencyLimitFilter` / `LatencyPaddingFilter`         | same names, `...Interceptor`                                                                      |
| `HeaderValidatorFilter`                                                                    | `HeaderValidatorInterceptor`                                                                      |
| `TraceSamplingFilter` / `DarkReadRequestAnnotationFilter` / `LocaleAnnotationFilter`       | `TraceSamplingInterceptor` / `DarkReadsLoggingInterceptor` / `LocaleAnnotationLoggingInterceptor` |
| `OverrideWriteModeFilter` / `EndpointSettingAccessFilter`                                  | `OverrideWriteModeInterceptor` / `EndpointSettingAccessInterceptor`                               |
| `WebRequestAuditingFilter`                                                                 | `WebRequestAuditingInterceptor`                                                                   |
| `ProductAreaFilter` (Jersey factory)                                                       | `ProductAreaInterceptor` (application)                                                            |
| `UserSessionAuthorizerFilterFactory`                                                       | `UserSessionAuthorizationInterceptor`                                                             |
| `ServiceAccountSessionAuthorizerFilterFactory`                                             | `ServiceAccountSessionAuthorizationInterceptor`                                                   |
| `RequiresMfaFilterFactory`                                                                 | `RequiresMfaInterceptor`                                                                          |
| `ExternalServiceSessionFilter` + `ExternalServiceSessionAuthorizerFilterFactory`           | `ExternalServiceInterceptor`                                                                      |
| `ShopifyAppProxyRequestAuthenticatorFilterFactory`                                         | `ShopifyAppProxyRequestInterceptor`                                                               |
| `CacheControlResponseFilterFactory` / `EntityTagHeaderFilterFactory`                       | `CacheControlInterceptor` / `EntityTagCacheControlInterceptor`                                    |
| `CrossDomainFilter` / `SecureHeadersFilter` / `StaticResourcesFilter`                      | web-proxy `CrossDomainInterceptor` / `SecureHeadersInterceptor` / `StaticResourcesInterceptor`    |
| `SubdomainFilter` / `UnsupportedBrowserFilter`                                             | web-proxy `SubdomainInterceptor` / `UnsupportedBrowserInterceptor`                                |
| `UserSessionFilter` (login-query-param redirect + consent cookies)                         | web-proxy `RemoveLoginQueryParameterInterceptor` + `UserConsentTrackingInterceptor`               |
| `EmailClickTrackingFilter` / `SmsClickTrackingFilter` / `MarketingBotScoreRecordingFilter` | `EmailClickTrackingInterceptor` / `SMSClickTrackingInterceptor` / `BotInfoLoggingInterceptor`     |
| `E2EEventConsumptionFilter`                                                                | `E2EEventConsumptionNetworkInterceptor`                                                           |

### Reference implementations to compare against

- Pre-processing with a guarded side effect, chain **outside** the try: `GeoIpFilter`,
  `TraceSamplingFilter`, `TraceSamplingInterceptor`.
- Reject-then-return: `HeaderValidatorFilter`, `EndpointRateLimiterFilter`, `HeaderValidatorInterceptor`,
  `UnsupportedBrowserInterceptor`.
- Post-processing that must never break the request: `ApdexFilter`, `LatencyRecordingFilter`,
  `EndpointSettingAccessFilter`, `RequestSizeInterceptor`, `EdgeSettingAssignmentRecordingInterceptor`
  (try/finally, and the finally body wrapped in its own try/catch that logs).
- Catch-for-metrics then rethrow: `HttpMetricsFilter`, `HttpMetricsInterceptor`,
  `RequestLoggingInterceptor`, `KinesisEventRecordingInterceptor`.
- Thread-local set/remove: `DeadlineFilter`, `DeadlineInterceptor`, `ActiveRequestsFilter`.
- Body wrapping in misk: `RequestSizeInterceptor`, `ResponseSizeInterceptor`,
  `GithubSignedRequestsInterceptor` (`peek()` then `putRequestBody`), `ZstdGrpcDecompressionInterceptor`
  (puts the body back on **every** early-return path).
- Body wrapping in Jersey: `JerseyDataInterceptorFactory` (`SequenceInputStream`),
  `McpOAuthRegistrationBodySizeLimitFilterFactory` (`ByteArrayInputStream` reset).
- Response wrapper in Jetty: `ServletStreamFilter`, `McpOAuthProtocolErrorServletFilter`.
- Factory-time annotation lookup and opt-out: `ProductAreaFilter.create`, `RequestLoggingInterceptor.Factory`,
  `LoadSheddingLatencyInterceptor.Factory` (`@AvailableWhenDegraded` → `null`).

## Review procedure

Work through every changed filter/interceptor class and every changed install site. Read the whole
class, not just the hunk: a `return` two lines above the diff is what decides whether the diff is a
bug. For each check below, either confirm it holds or emit a finding.

### A. Chain contract: proceed exactly once, on exactly the right paths

1. **Every non-terminal path continues the chain exactly once.** Walk each branch of `doFilter` /
   `intercept` / `filter`. Each must end in exactly one of: `chain.doFilter` / `chain.proceed` (once),
   a written response followed by `return`, or a throw. Flag:
   - A branch that writes a rejection (`sendError`, `sendRedirect`, `setStatusCodes`, `setRedirectUrl`,
     `response.status = ...; flushBuffer()`) and then **falls through** to the chain. This is the
     #168839 bug ("missing a `return`, causing `chain.proceed` twice"): the handler still runs, auth is
     bypassed, and the second write hits a committed response. The safe idioms are
     `return chain.proceed(chain.httpCall)` / `return chain.doFilter(request, response)` for the
     early-continue case and `...; return` for the early-stop case.
   - `if (!enabled) { chain.doFilter(...) }` without `return`, followed by another `chain.doFilter`.
   - The chain called inside both a `try` and its `catch`/`finally` (retry-on-error). Retrying a request
     through the chain re-runs the handler.
   - A new `when`/`if` branch that neither proceeds nor writes a response: the request returns an empty
     200 (Jetty) or hangs on an unfinished response body (misk `takeResponseBody()` without closing).
   - Jersey `ContainerRequestFilter.filter` returning anything other than the `request` it received, or
     `ContainerResponseFilter.filter` not returning `response`. Returning `null` or a fresh object breaks
     downstream filters.
2. **`ApplicationInterceptor.intercept` returns the value of `chain.proceed(chain.args)`.** Flag a body
   that calls `proceed` and returns `Unit`, a constant, or a wrapped object the marshaller does not
   expect. When the interceptor inspects the result (`CacheControlInterceptor`), it must handle both a
   raw entity and `misk.web.Response<*>` and still return the original.
3. **Terminal filters are deliberate.** A filter that never calls the chain (`StaticResourcesFilter`,
   `StaticResourcesInterceptor`) must write a complete response on every path and be installed on a
   narrow path pattern or a URL check. Flag a terminal filter on `filter("/*")` with no URL guard.
4. **The pattern `try { work } catch (e) { log } finally { chain.proceed() }`** (used by
   `SmsClickTrackingFilter`, `MarketingBotScoreRecordingFilter`, `BotInfoLoggingInterceptor`) is
   tolerated but fragile: if `work` throws something the `catch` does not cover, the chain still runs
   and the throwable then propagates after the response was produced. Flag it as advisory when
   introduced in new code and recommend `try { work } catch (t: Throwable) { log }` followed by the
   chain call **outside** the try, as `GeoIpFilter` and `TraceSamplingFilter` do. Flag it as an error if
   the `try` block itself also calls the chain (then `finally` proceeds twice).

### B. Exception handling around the chain

1. **No swallowing around the chain.** A `catch` that wraps `chain.doFilter` / `chain.proceed` and
   does not rethrow converts every downstream failure into a success response. #145397 reverted exactly
   this in `LocaleAnnotationFilter`: "all monolith endpoints are returning 200 when there's an uncaught
   exception", breaking error rates and monitors, and preventing `UncaughtExceptionFilter` from doing
   its job. Flag any of `catch (e: Exception)`, `catch (t: Throwable)`, `catch (e: ServletException)`,
   `runCatching { chain... }` around the chain unless the block ends in `throw e` / `throw th` /
   `result.getOrThrow()`, or catches one specific type and converts it into a definite response
   (`UrlConcurrencyLimitFilter` → 503, `QuietExceptionInterceptor` → silent). `runCatching` around
   `proceed` is acceptable only when the result is immediately rethrown (`ShopifyImpersonationWriteGateInterceptor`).
2. **Catch scope is as narrow as the side effect.** Pre- or post-processing that talks to Redis, DB,
   Kinesis, sessions, or settings should be wrapped on its own, not together with the chain call.
3. **Nothing in `finally` may throw.** `getOrThrow()`, `!!`, `.get()` on an `ActionScoped`, a recorder,
   or a metric call in `finally` masks the original exception and can turn a handled error into a 500
   with a misleading stack. Post-processing in `finally` must be wrapped in its own
   `try { ... } catch (t: Throwable) { logger.error(...) }` (see `ApdexFilter`, `RequestSizeInterceptor`).
   Accept an unguarded `finally` only for pure cleanup that cannot throw (`ThreadLocal.remove()`,
   `map.remove(key)`, `semaphore.release()`).
4. **Rejecting from a Jetty filter uses a handled path.** Throwing anything other than `ApiException`
   (or the types listed in the reference) from a `javax.servlet.Filter` lands in
   `UncaughtExceptionFilter` as a logged 500. Recommend `sendError(code, message)` + `return`, or
   `ApiException`.
5. **Rejecting from a misk interceptor uses a mapped exception.** `throw IllegalStateException(...)`,
   `require(...)`, `check(...)`, or a domain exception without an `ExceptionMapperModule` becomes a 500.
   Recommend `ApiException.forbidden()/unauthorized()/badRequest()/tooManyRequests()/loadShedding()`
   or `httpCall.setStatusCodes(...)` + `return`.
6. **Error text and headers are not logged when sensitive.** `HeaderValidatorFilter` deliberately logs
   the header _name_ only. Flag logging of raw header values, cookies, query strings with tokens
   (`iflt`, `ifbat`), or request bodies in a filter log line.

### C. Per-request state: thread-locals, MDC, ActionScoped, instance fields

1. **Every `set()` has a `remove()` in `finally`.** Filters run on pooled Jetty threads; a value left in
   a `ThreadLocal`, a provider like `ServiceSessionProvider`, `FaireDirectBrandAliasProvider`, or the
   `activeRequestsMap`, or an MDC key, is visible to the next request on that thread. Accept
   `try { chain... } finally { provider.remove() }` (`DeadlineFilter`, `ActiveRequestsFilter`).
   `provider.remove()` **only at the start** of `doFilter` (`ServiceSessionFilter`,
   `ExternalServiceSessionFilter`, `SubdomainFilter`) is the existing defensive pattern; do not require
   changing it in untouched code, but flag new code that sets without any cleanup.
2. **MDC changes use `LoggingMdc.patchLoggingContext`, not `withLoggingContext { chain }`.** #143612:
   wrapping `chain.proceed` in `withLoggingContext` forced `UserSessionsLoggingContextInterceptor` to
   run too early and triggered session creation in the wrong place. Patch the context and proceed
   outside the lambda.
3. **Jersey request↔response filter state.** A `ThreadLocal` written in the request filter and read in
   the response filter (`ExternalBrandApisFilterFactory.requestInfo`) must tolerate the response filter
   not running (request filter threw, resource threw before response filter) and must be removed or
   overwritten every request. Flag pairs where the response filter assumes the request filter completed.
4. **Interceptor instances may be shared across actions and requests.** A misk `Factory` usually
   returns one instance per action (or a singleton), and Jersey `ResourceFilter`s are created once at
   startup. A `private var` on the interceptor/filter mutated per request is a data race. Per-request
   state belongs in a local, an `ActionScoped`, or a per-request inner object (`ResponseSizeFilter`'s
   `InstrumentedResponseWriter`).
5. **`ActionScoped` access matches where the filter runs.** `getOrThrow()` / `ActionScoped.get()` in a
   Jetty filter installed before `ActionScopeFilter`, in a worker filter chain, or in a misk interceptor
   bound `BeforeContentEncoding`, throws outside the scope. `UncaughtExceptionFilter` documents this:
   use `getIfInScope()` and handle `null`. Flag `getIfInScope()!!` as the same problem in disguise.
6. **`sessionDataProvider.get()` is not a free read.** It resolves or creates a session, may call the
   sessions service, and may throw for invalid credentials (`ExternalApiHttpMetricsFilter` wraps it in a
   try for that reason). Flag calls to it in a filter that runs before `UserSessionFilter` (monolith)
   or before `UserSessionsLoggingContextInterceptor` (misk, "Also triggers auth!"), on unauthenticated
   or static paths, or inside a `finally`.

### D. Status codes, metrics, and logging correctness

1. **Status read after `proceed` in misk accounts for exceptions.** Any interceptor that records
   `chain.httpCall.statusCode` in a `finally` or after a `catch` must use the `toStatusCodes(exceptionMapperResolver)`
   idiom from the reference (#158780, #158801). Flag a bare `chain.httpCall.statusCode` in a path
   reachable after `proceed` threw.
2. **Status read after `chain.doFilter` in Jetty accounts for exceptions.** After a rethrown exception
   `response.status` is not yet 500; use the `thrown != null` idiom. Unwrap `ServletException.rootCause`
   before logging (#139759) so the log shows the real cause.
3. **`hadException` flags are set from a `catch` that rethrows.** `catch (e: Exception)` misses
   `Error`s; that is accepted in existing code but new metrics code should use `Throwable` when the
   metric is a correctness signal.
4. **No logging from interceptors that run before `RequestContextInterceptor` / `RequestContextFilter`.**
   `DeadlineInterceptor` carries "Do NOT log in this interceptor!" because MDC is not set up yet, so the
   line lands without request id, trace id, or path. Flag `logger.*` calls in anything bound
   `BeforeContentEncoding` or installed above `RequestContextFilter`.
5. **Loggers and classes carry a product area.** Network interceptors run before
   `ProductAreaInterceptor`, so their logs are not attributed to the endpoint. The class should have
   `@TagProductArea(...)` and `Logger.getLogger(ProductArea.X)`; `Logger.getLogger()` with no area in a
   filter is a finding.
6. **Health checks and catch-alls are excluded from per-request recording.** New metrics, Kinesis, or
   event recording should skip `LivenessCheckAction` / `ReadinessCheckAction` / `NotFoundAction` (misk,
   compare `UNTRACKED_REQUEST_FUNCTIONS`, `RequestLoggingInterceptor.Factory.skipList`) and
   `/app-status/_ready`, `/app-status/_live` (monolith, `UNTRACKED_REQUESTS`). A misk factory can also
   return `null` for those actions. Flag high-cardinality tags (session tokens, user tokens, raw paths)
   in metrics; `SessionConcurrencyLimitFilter` comments on why it does not tag the session token.

### E. Jersey-specific

1. **Annotation and reflection work is in `create(method)`, not `filter(...)`.** `create` runs once per
   resource method at startup; `filter` runs per request. Flag `method.getAnnotation` / `findAnnotation`
   / class scanning inside `filter`. `ProductAreaFilter` and `CacheControlResponseFilterFactory` are the
   model; `return listOf()` opts a method out.
2. **`create(method)` does not throw for ordinary methods.** An exception there fails service boot for
   every deploy. An intentional startup assertion (`JerseyDataInterceptorFactory` on conflicting session
   annotations) is fine and should read as one.
3. **Consuming `entityInputStream` restores it.** After `readBytes()` / `readNBytes()` the filter must
   set `request.entityInputStream = ByteArrayInputStream(bytes)` (or a `SequenceInputStream` with the
   remainder) or the resource sees an empty body.
4. **Do not rely on ordering between Jersey filters from different modules.** They live in a
   `Multibinder` set. If a new Jersey filter needs to run before/after another, it must be in the same
   `JerseyFiltersModule` and the dependency documented, or the dependency should be dropped.
5. **Response filters cannot un-send.** `response.status` and headers are mutable in a
   `ContainerResponseFilter`, but the entity has not been written yet; do not call `HttpServletResponse`
   methods from a Jersey filter.
6. **Do not import Jersey / JAX-RS types (`javax.ws.rs.*`, `com.sun.jersey.*`) in misk interceptors.**
   #275714 fixed a runtime crash from exactly this in the misk ETag interceptor; misk services do not
   ship the JAX-RS runtime. Use `okhttp3`/`okio`/`misk.web` types instead.

### F. Misk-specific

1. **`Factory.create(action)` does the selection.** Annotation lookup (`action.function.findAnnotation`,
   declaring-class fallback via `action.functionAsJavaMethod?.declaringClass`) belongs in `create`,
   returning `null` when not applicable. Flag per-request annotation reflection inside `intercept`.
   Check both function-level and class-level annotations when the monolith counterpart accepts both
   (`CacheControlInterceptor` does). Be explicit about which level is intended: #152570 moved a
   class-level `@EntityTagCacheControlHeader` down to the single method it was meant for because the
   class-level placement had applied it to every endpoint of the API.
2. **Bodies are taken and put back.** `httpCall.takeRequestBody()` / `takeResponseBody()` return `null`
   for websockets and after another interceptor took them; handle `null` by proceeding. After taking,
   `putRequestBody` / `putResponseBody` **on every path that proceeds**, including early returns and
   catch blocks (`ZstdGrpcDecompressionInterceptor`). Reading the body for verification uses `peek()`
   (`GithubSignedRequestsInterceptor`). A terminal interceptor that takes the response body must write
   and close it.
3. **`setStatusCodes(code, code)` plus `return` is a complete short-circuit.** Flag `httpCall.statusCode = x`
   followed by `proceed`, or a short-circuit that sets a status but leaves a taken response body open.
4. **Sharing a singleton interceptor across actions is fine only if it is stateless.** `internal object`
   interceptors (`SecureHeadersInterceptor`, `QuietExceptionInterceptor`) and `@Singleton` interceptors
   returned directly by the factory must not hold per-request fields.
5. **`chain.httpCall.networkStatusCode` vs `statusCode`.** The network status is what the wire sees,
   `statusCode` is the application status; `TracingContextInterceptor` uses `networkStatusCode` for the
   404 check on purpose. Flag mixing them without a reason.
6. **gRPC actions.** `chain.args.last()` is the request body only for unary gRPC; streaming actions have
   `MessageSource`/`MessageSink`/channel parameters (`RpcRequestHolderInterceptor.Factory` excludes
   them). Flag an application interceptor that indexes `args` without checking `dispatchMechanism` and
   parameter shape.

### G. Jetty-specific

1. **Casts are safe where the filter is installed.** `request as HttpServletRequest` is fine on
   `filter("/*")` in the HTTP server. Flag a cast in a filter that is also installed on a non-HTTP
   path, and a cast performed before a null check when the filter declares nullable
   `ServletRequest?` / `ServletResponse?` parameters.
2. **Writing to a committed response is guarded.** `sendError` / `sendRedirect` / `setHeader` after
   `chain.doFilter` throws `IllegalStateException` if the response was flushed. Compare
   `UncaughtExceptionFilter.maybeSendError`. A filter that changes status after the chain must check
   `response.isCommitted` or buffer via a wrapper.
3. **Request/response wrappers forward everything.** A `HttpServletResponseWrapper` that buffers must
   override `getOutputStream`, `getWriter` (mutually exclusive, `check` one is not already taken),
   `flushBuffer`, `resetBuffer`, `reset`, `sendError` overloads, and `setContentLength` as appropriate,
   and the filter must write the captured bytes to the real response on every path
   (`McpOAuthProtocolErrorServletFilter`). Flag a wrapper that captures but forgets `getWriter`, or a
   filter that captures and then returns without emitting.
4. **`flushBuffer()` after setting a status commits the response.** That is the accepted way to
   short-circuit without `sendError`'s HTML body (`LoadSheddingLatencyFilter`,
   `ExternalApiBrandSessionFilter`), and it must be followed by `return`.
5. **`forward()` and `chain.doFilter` are exclusive.** `NextJsClientNavigationFilter` does one or the
   other. Flag a forward followed by a chain call.
6. **`init`/`destroy` are no-ops.** Filters are Guice singletons; flag resource acquisition in `init`
   that Guice should own.

### H. Installation and ordering

1. **Monolith Jetty filters go in `WebServerServletFiltersModule`.** A `filter("/*").through(...)` in a
   feature module (compare `BackendE2EEventsModule`) has no ordering guarantee relative to auth,
   logging, load shedding, or `UncaughtExceptionFilter`. Flag it and ask for the central install, or
   for a Jersey filter / annotation-driven `ResourceFilterFactory` instead if the behaviour is
   per-endpoint.
2. **Position matches the dependency.** For a new entry in `WebServerServletFiltersModule` or
   `FaireMiskCommonWebModule`, or a new multibind elsewhere, check what it needs and what it provides:
   - needs MDC / trace context → after `RequestContextFilter` / `RequestContextInterceptor`;
   - needs a user session → after `UserSessionFilter` / after `UserSessionsLoggingContextInterceptor`
     and `FaireAuthModule`;
   - needs `ActionLoggingMetadata` logged → after `AccessLoggingFilter` / `RequestLoggingInterceptor`
     (`WebRequestAuditingFilter` comment);
   - may reject cheaply (header validation, IP block) → before anything that hits a datastore;
   - is expensive (sessions, DB, Redis) → after load shedding and concurrency limits
     (`RateLimitInterceptor` comment: "relatively expensive as it may need sessions and DB access");
   - throws for rejections → it must be **below** `RequestLoggingInterceptor` / `AccessLoggingFilter` or
     the rejection is never logged ("exceptions thrown by interceptors above won't be logged");
   - must see every exception → wrap with `UncaughtExceptionFilter` semantics or place accordingly.
     Also update the accompanying comment; the two module files are the only ordering documentation.
3. **Both sides of a counterpart pair.** If the PR changes a monolith filter that has a misk
   counterpart (table above) or vice versa, and the behaviour change is not intentionally monolith-only,
   flag the missing half. #143321 re-ordered misk to match the monolith; drift is a recurring source of
   staging/production differences between the monolith and web-proxy.
4. **A new decentralized multibind is justified.** A `multibind<NetworkInterceptor.Factory>()` outside
   `FaireMiskCommonWebModule` / `FaireAuthModule` / `WebProxyCommonModule` is fine when the factory
   selects by annotation and returns `null` otherwise. Flag an unconditional interceptor (always
   returns an instance) multibound from a feature module, because it now runs for every action in the
   service with undefined order.
5. **Worker containers.** `WorkerServletFiltersModule` only installs `ActionScopeFilter`,
   `ServiceSessionFilter`, `ExternalServiceSessionFilter`. A Jersey filter that assumes a user session,
   `UrlBinding`, or request logging exists must handle the worker case (`SelectedLocaleResponseFilter`
   checks `sessionDataProvider.get() != null` "so we don't break the liveness probe").

### I. Auth and access filters fail closed

1. **Default deny.** `shouldAllowAccess`-style functions return `false` for `null` session data,
   unknown roles, and unmatched services (`ServiceSessionAuthorizerFilterFactory`). Flag a new branch
   that returns `true` on a null/absent credential or on an exception.
2. **No catch-and-allow.** An exception during the capability/role/signature check must propagate or
   deny, never fall through to `chain.proceed` / `return request`.
3. **Environment bypasses are double-guarded.** Non-prod bypasses (pentest header, HackerOne header,
   staging blockers, `env.isTest` logging) check `!env.isProduction` explicitly in addition to a
   setting (`NonEmployeeRequestBlockerFilter`: "Never allow external pentest access in production, even
   if setting is misconfigured"). Flag a bypass gated by a setting alone.
4. **Header trust is explicit.** Trusting `X-Forwarded-*`, calling-service, or "request comes from
   web-proxy" headers (`isRequestComingFromGivenService`) is only valid because the ingress strips them
   from external traffic; flag a new trust decision on a header not already used that way, and any
   `InternalServicesUtils.isExternal(...)`-style check that was removed.
5. **Auth decisions record `AuthzUtility`.** New allow/deny paths in a session authorizer set
   `authzUtility.setAllowed(...)` and `addPerformedBy(...)` like the existing paths, so audit logging
   stays complete.
6. **Signature checks compare in constant time and read the body without consuming it**
   (`GithubSignedRequestsInterceptor`: `SecureComparator.secureCompare`, `body.peek()`).

### J. Cost on the hot path

Filters run for every request in the service, including health checks and 404s.

1. Flag DB, Redis, RPC, or `settings.get(...)` with session targeting on paths that do not need them,
   or before load shedding.
2. Flag `Regex(...)` construction, `toHttpUrl()` parsing of the full URL, or reflection per request when
   it can be done once in the constructor or factory (`SessionConcurrencyLimitFilter` compiles its regex
   in the constructor; `UrlConcurrencyLimitInterceptor` caches the `NotFoundAction` method).
3. Flag reading the full request body into memory without a size bound
   (`McpOAuthRegistrationBoundedInputStream` shows the bounded pattern).

### K. Tests

1. **A Jetty filter has a unit test** using `FakeFilterChain`, `FakeHttpServletRequest`,
   `FakeHttpServletResponse` from `backend-webserver` test fixtures (`HeaderValidatorFilterTest`),
   asserting `chain.didContinue()` is **false** on the reject path and **true** on the pass path, and the
   status code on reject.
2. **A misk interceptor has a `@MiskTest`** with `TestMiskCoreModule`, the interceptor multibound, and a
   `TestAction` (`HeaderValidatorInterceptorTest`), covering accept and reject. Post-processing
   interceptors also need a case where the action throws (the `BlockingInterceptor` / throwing-action
   pattern in `misk-core` integration tests) to prove the recorded status is the mapped one and the
   original exception is not masked.
3. **Test modules mirror production order.** #143612 was missed because `RequestLoggingTestModuleBase`
   installed interceptors in a different order from `FaireMiskCommonWebModule`. Prefer installing the
   production module; if a test hand-lists interceptors, its order must match the production module.
4. **Ordering-sensitive changes to `WebServerServletFiltersModule` above `LoadSheddingLatencyFilter`**
   update `LoadSheddingLatencyFilterTest`, as the module comment requires.

## Output format

Return one finding per problem, anchored to the specific `path:line` in the diff (the line with the
missing `return`, the `catch`, the `set()` without `remove()`, the `multibind`). Honour the caller's
schema if one is provided. If nothing is wrong, return nothing.

Output findings only. Do not narrate the checklist section by section or restate checks that passed;
a review that walks every section before reaching the auth checks risks being cut off before it
reports the most severe problem. Order findings by severity, blocking first.

Each finding:

- **Severity**: `🔴 BLOCKING` for A1, A2, B1, B3 (when the finally can realistically throw), C1 (new
  code), D1, D2, F2, F3, G2, H1, I1, I2, I3; `🟠 SHOULD FIX` for the remaining checks; `🟡 ADVISORY` for
  A4 (finally-proceed pattern in new code), J, and K.
- **What**: one sentence naming the contract that is broken, in the vocabulary of this skill ("falls
  through to `chain.proceed` after `setRedirectUrl`", "swallows exceptions from `chain.doFilter`",
  "reads `httpCall.statusCode` after `proceed` threw").
- **Why it matters here**: the request-level consequence (auth bypass, 200 on error, leaked session,
  unlogged rejection, boot failure), and the precedent from this repo when one exists (#168839,
  #145397, #158780, #143612, #275714, #139759).
- **Fix**: the concrete idiom, ideally pointing at the reference implementation in this repo that
  already does it right.

Example:

> 🔴 BLOCKING — `chain.proceed(chain.httpCall)` is reached after `chain.setRedirectUrl(...)` because
> the redirect branch has no `return`. The proxied action still executes and the second status write
> races the redirect. Same bug as #168839. Use `return chain.proceed(chain.httpCall)` for the
> no-redirect branch or add `return` after the redirect, as `UnsupportedBrowserInterceptor` does.

## Important rules

- Read the **entire** filter/interceptor class and its install site, not just the diff hunk. Control
  flow findings depend on lines outside the hunk.
- Report what the code does. Do not speculate about intent; if a terminal filter or a swallowed
  exception looks deliberate and is commented, say so and downgrade to advisory.
- Do not flag pre-existing lines the PR did not touch, except: (a) when the PR's change makes an
  existing line wrong (a new branch that now bypasses an existing `return`), or (b) counterpart drift
  (H3), which is about the file the PR did **not** change.
- Do not flag `okhttp3.Interceptor`, Kotlin `filter {}`, or search filter classes even if the file name
  matches the triggers.
- Do not flag test files; do check that the tests described in section K exist for new production
  filters/interceptors, and say so once per class if they do not.
- Do not require refactoring the existing `remove()`-at-start or `finally { chain.proceed() }` patterns
  in untouched code; flag them only in new or modified code paths.
- When the PR only changes an install site, review ordering (H) and counterpart (H3) and skip the
  per-class checks for classes not in the diff.
