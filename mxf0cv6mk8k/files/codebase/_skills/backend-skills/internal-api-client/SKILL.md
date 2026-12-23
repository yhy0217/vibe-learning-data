---
name: internal-api-client
description: Create an internal HTTP API in the backend monolith and a corresponding Retrofit client for use by another service. Use when creating internal APIs, Retrofit clients for the monolith, or when the user mentions "internal API", "internal client", "BackendCallingRetrofitBuilder", or "ServiceSession".
paths:
  - backend/**/internal_service/**
  - backend/**/Internal*Api.kt
  - core/core-http/**/BackendCallingRetrofitBuilder*
metadata:
  id: b13aeb49-7055-4cf5-8d61-6bf406305081
  version: 6
  product_area: INTERNAL_API
---

# Internal API Client

## When to Use

- A Misk service needs to call the backend monolith over HTTP
- Creating a new internal endpoint in a `backend/backend-*` module
- Adding a Retrofit client for an existing internal endpoint

## Architecture

```text
Calling Service                          Backend Monolith
┌──────────────────────┐                 ┌──────────────────────────┐
│ Business Logic       │                 │ InternalFooApi (JAX-RS)  │
│   ↓                  │   HTTP/2        │   @ServiceSession        │
│ RetrofitInterface    │ ──────────────► │   @Path("/internal/...")  │
│   (via Retrofit)     │  protobuf       │   delegates to service   │
│   ↓                  │                 └──────────────────────────┘
│ BackendCallingRetro- │
│   fitBuilder         │
└──────────────────────┘
```

Four artifacts are needed:

1. **Server-side JAX-RS endpoint** in a `backend/backend-*` module
2. **Retrofit interface** in the calling service
3. **Real Guice module** providing the Retrofit interface via `BackendCallingRetrofitBuilder`
4. **Fake implementation** for tests using `FakeCall`

## Step-by-step Workflow

### Step 1: Define Request/Response Protos

Create or update a proto file in `protos/protos-*`. Build only that proto project:

```bash
bazel build //protos/{proto-project}/... --config=remote_cache
```

### Step 2: Create the Server-side JAX-RS Endpoint

Place the endpoint in the appropriate `backend/backend-*` module (or `backend/backend-monolith`).

Key conventions:

- Class is `internal`, `@Singleton`, constructor-injected
- `@Path("/internal/...")` prefix
- `@ServiceSession(allowedServices = ["calling-service-name"])` on each method
- `@Consumes` / `@Produces` with `ExtraMediaTypes.APPLICATION_PROTOBUF`
- `@TagProductArea` for observability

**Reference**: `backend/backend-monolith/src/main/kotlin/com/faire/internal_service/InternalBrandApi.kt`

```kotlin
@Singleton
@Path("/internal/brand")
@TagProductArea(ProductArea.FAIRESYNC)
internal class InternalBrandApi @Inject constructor(
    private val internalBrandService: InternalBrandService,
) {
    @GET
    @Path("/{brand_token}/info")
    @Produces(ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ServiceSession(allowedServices = ["shop-integration"])
    fun getBrandInfo(
        @PathParam("brand_token") brandToken: String,
    ): InternalGetBrandInfoResponse {
        val internalBrandInfo = internalBrandService.getBrandInfo(brandToken.toToken())
        return InternalGetBrandInfoResponse(
            primaryCategory = internalBrandInfo.primaryCategory,
            shopCurrency = internalBrandInfo.shopCurrency,
        )
    }
}
```

### Step 3: Register the Server Endpoint

Register via `JerseyResourceModule` in the appropriate Guice module:

```kotlin
install(
    object : JerseyResourceModule() {
        override fun configure() {
            bindResource<InternalBrandApi>()
        }
    },
)
```

**Reference**: `backend/backend-monolith/src/main/kotlin/com/faire/internal_service/InternalServiceModule.kt`

### Step 3.5: Authorize the Caller in `platform-configs` (human handoff)

`@ServiceSession(allowedServices = [...])` is an **application-level** allowlist only. The
service mesh (Linkerd) enforces a **separate, infrastructure-level** allowlist: the calling
service must be listed in the downstream service's `upstream_services` in the **`platform-configs`**
repo, at `infra/terraform/**/<downstream-service>/app.tf`. Without this, calls fail at the
network layer (403 / connection refused / `fetch failed`), even though `allowedServices`
matches and the code looks correct.

**Only relevant the first time this service pair talks to each other**: if the calling service
already has any other existing RPC or internal API call to this same downstream service, it's
already listed in `upstream_services` and this step is a no-op — skip it. Check for an existing
Retrofit client / proto service client from the caller to this downstream service before
assuming a `platform-configs` change is needed.

Ask a human to add the calling service's name to `upstream_services` (and
`upstream_ingress_services` if the caller is a web/SSR-facing app) in the downstream service's
`app.tf`, and apply via Spacelift, **before** the calling code goes live. Add both
`mirror_to_other_regions` and a region-specific `<SERVICE>_URL` override when the caller
serves traffic from a region the callee isn't deployed to (e.g. callee not in
`eu-central-1`), so the caller's other regions route to the primary region instead of
failing.

Examples: [platform-configs#42674](https://github.com/Faire/platform-configs/pull/42674),
[platform-configs#44261](https://github.com/Faire/platform-configs/pull/44261).

### Step 4: Create the Retrofit Client Interface

Place this in a `client` subpackage within the calling service's project (e.g.,
`brands/brands-stories/src/main/kotlin/.../client/`).

The interface mirrors the server endpoint paths and returns `Call<ResponseProto>`:

```kotlin
interface InternalBrandClient {
    @GET("/internal/brand/{brand_token}/info")
    fun getBrandInfo(
        @Path("brand_token") brandToken: String,
    ): Call<InternalGetBrandInfoResponse>
}
```

Required imports: `retrofit2.Call`, `retrofit2.http.*`.

### Step 5: Create the Real Client Guice Module

Use `BackendCallingRetrofitBuilder` to provide the Retrofit interface as a singleton.
The builder targets `http://backend-web` by default.

```kotlin
object RealInternalBrandClientModule : InstallOnceModule() {
    @Singleton
    @Provides
    internal fun provideInternalBrandClient(
        backendCallingRetrofitBuilder: BackendCallingRetrofitBuilder,
    ): InternalBrandClient = backendCallingRetrofitBuilder.build(
        timeout = Duration.standardSeconds(5),
        callType = BackendCallingRetrofitBuilder.CallType.PROTOBUF,
    ).create()
}
```

Required imports:

- `com.faire.core.http.BackendCallingRetrofitBuilder`
- `com.faire.core.misk.inject.InstallOnceModule`
- `com.google.inject.Provides`
- `jakarta.inject.Singleton`
- `org.joda.time.Duration`
- `retrofit2.create`

**CallType**: Use `PROTOBUF` when both sides use `ExtraMediaTypes.APPLICATION_PROTOBUF`.
Use `JSON` (default) when the server uses `MediaType.APPLICATION_JSON`.

Install this module in the calling service's main module (e.g., `BrandsModule`).

### Step 6: Create the Fake Implementation

Place the fake in `testFixtures` of the module that owns the client interface (the calling service
from Step 4, or its parent service project). Do not nest it in a test file.
Use `FakeCall.mockSuccess` to return canned responses:

```kotlin
@Singleton
class FakeInternalBrandClient @Inject constructor() : InternalBrandClient {
    override fun getBrandInfo(brandToken: String): Call<InternalGetBrandInfoResponse> {
        return FakeCall.mockSuccess {
            InternalGetBrandInfoResponse(
                primaryCategory = "Home Decor",
                shopCurrency = "USD",
            )
        }
    }
}

object FakeInternalBrandClientModule : KAbstractModule() {
    override fun configure() {
        bind<InternalBrandClient>().to<FakeInternalBrandClient>()
    }
}
```

Required imports:

- `com.faire.retrofit.FakeCall` (from `//core/core-fakes/src/main/kotlin/com/faire/retrofit:com_faire_retrofit`)
- `com.faire.core.misk.inject.KAbstractModule`

Install this module in the test app module (e.g., `TestBrandsAppModule`).

### Step 7: Add Bazel Dependencies

**Calling service main `BUILD.bazel`** (where the Retrofit interface and real module live), in
the library target's `deps`:

```python
"//core/core-http/src/main/kotlin:core_http",                       # BackendCallingRetrofitBuilder
"//protos/protos-your-proto/src/main/proto:your_proto_target_jar",  # request/response protos
```

**Owning module testFixtures `BUILD.bazel`** (where the fake lives):

```python
"//core/core-fakes/src/main/kotlin/com/faire/retrofit:com_faire_retrofit",  # FakeCall
```

## Calling the Client

Execute Retrofit calls with `.execute().body()`:

```kotlin
val response = internalBrandClient.getBrandInfo(brandToken.id).execute().body()
    ?: throw ApiException.serverError("Failed to get brand info")
```

## Checklist

- [ ] Proto request/response defined and built
- [ ] Server-side JAX-RS endpoint created with `@ServiceSession`
- [ ] Server endpoint registered in a `JerseyResourceModule`
- [ ] Caller added to the downstream service's `upstream_services` in platform-configs and applied via Spacelift (skip if the pair already has an existing RPC/internal API call)
- [ ] Retrofit client interface created in calling service
- [ ] `RealInternal*ClientModule` created with `BackendCallingRetrofitBuilder`
- [ ] Real module installed in the calling service's main module
- [ ] `FakeInternal*Api` / `FakeInternal*ClientModule` created in testFixtures
- [ ] Fake module installed in the test app module
- [ ] Bazel dependencies added (`core_http`, protos, `core-fakes` `com_faire_retrofit`)
