| [← Implementing APIs](./api-server.md) | [Table of Contents](./index.md#api-documentation) |     |
| :------------------------------------- | :-----------------------------------------------: | --: |

---

# Calling APIs

This guide covers how to call Faire APIs from frontend applications, Kotlin callers in service
projects and the monolith, and external integrations. For shared fundamentals like request flow
and HTTP status codes, see [API Design at Faire](./api.md). For how to implement APIs, see
[Implementing APIs](./api-server.md).

> [!NOTE]
> In this chapter, "monolith" refers to
> [`backend/backend-*`](https://github.com/Faire/backend/tree/main/backend). "Service projects"
> refers to Misk/WebAction services like
> [`catalogs/`](https://github.com/Faire/backend/tree/main/catalogs) and
> [`retailers/`](https://github.com/Faire/backend/tree/main/retailers).

## From Frontend (TypeScript)

Frontend applications interact with Faire's backend APIs through code-generated TypeScript clients.

### Code Generation Workflow

Faire uses a code generation pipeline to create type-safe TypeScript clients from backend API definitions:

```mermaid
graph LR
    A[Backend API Code] -->|gradle generateWebApiAll| B[endpoints.json]
    A -->|gradle generateWebApiAll| C[protos.json]
    B --> D[web-api-builder]
    C --> D
    D -->|generates| E[TypeScript Hooks & Types]
    F[Frontend App] -->|imports| E

    style A fill:#fff4e1
    style B fill:#f0f0f0
    style C fill:#f0f0f0
    style D fill:#e8f4f8
    style E fill:#e1f5e1
    style F fill:#e1f5ff
```

**Step-by-step process:**

1. **Monolith or service projects define APIs** - Engineers write JAX-RS endpoints in
   `backend/backend-*` or [WebAction](https://cashapp.github.io/misk/actions/#web-actions)
   endpoints in service projects
2. **Gradle generates metadata** - `./gradlew generateWebApiAll` scans the codebase and generates:
   - `out/endpoints.json` - Complete endpoint metadata (routes, methods, auth, params)
   - `out/protos.json` - Protocol Buffer definitions for request/response types
3. **Frontend builds client** - The `@faire/web-api-builder` package consumes these JSON files
4. **TypeScript code generation** - Generates type-safe hooks and client functions
5. **Frontend imports** - Developers import generated code in their applications

### Using Generated API Clients

Backend engineers mostly need to understand the contract coupling:

- Route, auth, and parameter changes affect generated hook paths/signatures.
- Proto field changes affect generated TypeScript request/response types.

Minimal mutation example:

```typescript
import { useMutation as useDeleteProductMutation } from "@faire/web-api--source/endpoints/www/api/catalogs/v2/product/productToken/delete-hooks";

const deleteProduct = useDeleteProductMutation();
await deleteProduct.mutateAsync({ productToken });
```

Minimal query-parameter example:

```typescript
import { QueryParameters } from "@faire/web-api--source/endpoints/www/api/retailer/find-businesses/get";
import { useQuery as useFindBusinessesQuery } from "@faire/web-api--source/endpoints/www/api/retailer/find-businesses/get-hooks";

const { data } = useFindBusinessesQuery(
  QueryParameters.build({ query, country: "USA" }),
);
```

### Generated Code Structure

`@faire/web-api` generates endpoint hook modules plus proto-derived types:

```typescript
import { useQuery as useGetOrderQuery } from "@faire/web-api--source/endpoints/www/api/orders/orderId/get-hooks";
import type {
  CreateOrderRequest,
  CreateOrderResponse,
} from "@faire/web-api/types";
```

### How Routes Are Exposed

Frontend clients call stable HTTP paths (for example, `/api/catalogs/...`) and the path usually
includes enough routing information to infer endpoint ownership.

**Frontend perspective:**

- Requests go through [edge routing infrastructure](./api-server.md#frontend-traffic) using
  `/api/*` paths
- Route prefixes (`/api/catalogs`, `/api/retailers`, etc.) often map to the owning domain
- Authentication is via JWT tokens in `Authorization` header
- Requests use JSON format (automatically handled by generated hooks)

**Standard flow (most endpoints):**

```mermaid
sequenceDiagram
    participant Frontend
    participant Edge routing
    participant Owning API Service

    Frontend->>Edge routing: HTTP /api/<domain>/... (with JWT token)
    Edge routing->>Owning API Service: Route by path
    Owning API Service->>Edge routing: JSON response
    Edge routing->>Frontend: JSON response
```

The owning service can be either the monolith (`backend/backend-*`) or a service project
(`catalogs/`, `retailers/`, etc.).

**Service extraction flow (transition state):**

```mermaid
sequenceDiagram
    participant Frontend
    participant Edge routing
    participant Backend Monolith
    participant Service

    Frontend->>Edge routing: POST /api/carts/add (with JWT token)
    Edge routing->>Backend Monolith: Forward request
    Backend Monolith->>Service: gRPC call
    Service->>Backend Monolith: gRPC response
    Backend Monolith->>Edge routing: Response
    Edge routing->>Frontend: JSON response
```

### Development Workflow

**When backend APIs change:**

1. Endpoint is updated in backend (adds field, changes route, etc.)
2. Backend CI runs `./gradlew generateWebApiAll` and uploads artifacts to S3
3. Frontend pulls updates using `yarn nx g web-api` (see below)
4. TypeScript compiler catches any breaking changes
5. Frontend code is updated to match new types

For details on how backend changes flow to S3, see
[Making APIs Available to Frontend Code](./api-server.md#making-apis-available-to-frontend-code).

**Pulling API updates:**

Use the interactive generator to pull and selectively update API definitions from S3:

```bash
yarn nx g web-api
```

**Testing with uncommitted backend changes:**

When developing backend APIs that haven't been merged yet, you can generate TypeScript clients
locally:

```bash
# In the backend repo: generate API artifacts locally
./gradlew generateWebApiAll

# In the frontend repo: build web-api from local backend output
yarn nx build web-api-builder \
  --endpointsFile /path/to/backend/out/endpoints.json \
  --protosFile /path/to/backend/out/protos.json
```

This bypasses S3 and uses your local backend output directly, enabling end-to-end testing before
merging backend changes.

#### Further Reading

- [Pulling in changes from the backend][pulling-changes] - Detailed guide including troubleshooting
  and advanced workflows like manual surgery

[pulling-changes]: https://www.notion.so/faire/Pulling-in-changes-from-the-backend-21d2efb5c25a80f2b760c5a91a89e533

## From Kotlin Callers (Service Projects and Monolith)

Kotlin callers use different client patterns based on destination:

- **Service project APIs** use gRPC clients.
- **Monolith APIs** use interface wrappers around Retrofit HTTP clients; the monolith does not implement gRPC services.

### Calling Service APIs (gRPC)

#### Setting Up a gRPC Client

Create a client module using `S2sGrpcClientFactory`:

```kotlin
object PingClientModule : InstallOnceModule() {
    @Singleton
    @Provides
    internal fun provideClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): PingRPCServiceClient {
        val baseUrl = configVars.getString(BackendConfigKey.PING_BASE_URL)
        return GrpcPingRPCServiceClient(s2sGrpcClientFactory.create(baseUrl))
    }
}
```

The `S2sGrpcClientFactory` handles service authentication automatically - credentials are managed by the service mesh infrastructure.

#### Injecting and Using the Client

Inject the client in your service and call methods directly:

```kotlin
@Singleton
internal class SomeService @Inject constructor(
    private val pingClient: PingRPCServiceClient,
) {
    fun checkPingService(): PongResponse {
        val request = PingRequest(message = "hello")
        return pingClient.Ping(request)
    }
}
```

### Calling Monolith APIs (HTTP)

When a Kotlin caller needs a monolith endpoint, use an interface wrapper around a Retrofit HTTP
client for that endpoint contract.

### Further Reading

- [Implementing gRPC Services](./api-server.md#grpc-services) - How gRPC APIs are defined and implemented at Faire
- [gRPC](https://grpc.io/) - Service-to-service communication protocol

## From External Applications

External applications (such as Shopify apps) call Faire APIs using standard HTTP clients over REST-style endpoints.

These endpoints:

- Use HTTP/JSON (not gRPC)
- Authenticate via app-specific mechanisms (e.g., Shopify JWT tokens)
- Are documented for external developers through separate channels

For how these endpoints are implemented on the server side, see [External App Integrations](./api-server.md#external-app-integrations).

## Client Authentication

How you authenticate depends on where you're calling from.

### Frontend Token Handling

Generated TypeScript hooks handle authentication automatically:

1. User logs in via authentication endpoint
2. Backend returns JWT token
3. Frontend stores token securely
4. Generated hooks automatically include token in `Authorization` header
5. Server validates token and enforces `@UserSession` and `@RequiredCapabilities`

```typescript
const createOrder = useCreateOrderMutation();
await createOrder.mutateAsync({ items, brandToken });
// Generated hook automatically sends Authorization header.
```

### Service Credentials

For service-to-service calls, credentials are handled automatically by the infrastructure:

- `S2sGrpcClientFactory` injects service identity credentials
- The service mesh validates these credentials
- Server-side annotations (`@BackendAccess`, `@CatalogsAccess`, etc.) control which services can call which endpoints
- User-initiated RPC paths can additionally require `@UserSession` and `@RequiredCapabilities`
- Service-only access annotations are commonly used for jobs/background work without user context

You don't need to manually set credentials - just use the provided client factories.

To understand what access annotations an endpoint requires, see [Server Authentication and Authorization](./api-server.md#server-authentication-and-authorization).

## Error Handling

### Frontend Errors

Generated hooks provide structured error handling matching backend `ApiException` responses:

```typescript
const createOrder = useCreateOrderMutation();

try {
  await createOrder.mutateAsync(request);
} catch (error) {
  if (error.status === 401) {
    redirectToLogin();
  } else {
    showError(error.message ?? "Unexpected error");
  }
}
```

See [MDN HTTP Status Codes](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status) for a complete reference.

### Backend Service Errors

Wire gRPC clients throw `GrpcException` on failures.

For API handlers, the easiest path is usually to let the exception bubble - the framework unwraps
it and records metrics correctly.

```kotlin
fun getData(request: SomeRequest): SomeResponse {
    return downstreamClient.GetData(request)
}
```

When you need explicit mapping outside API handlers (for example, in jobs or lower-level service
logic), use `toApiException()` / `toApiError()` helpers.

**Common gRPC status codes:**

| gRPC Status         | HTTP Equivalent | Meaning                                      |
| ------------------- | --------------- | -------------------------------------------- |
| `OK`                | 200             | Success                                      |
| `INVALID_ARGUMENT`  | 400             | Bad request data                             |
| `UNAUTHENTICATED`   | 401             | Missing or invalid credentials               |
| `PERMISSION_DENIED` | 403             | Service not authorized to call this endpoint |
| `NOT_FOUND`         | 404             | Resource doesn't exist                       |
| `UNAVAILABLE`       | 503             | Service temporarily unavailable              |
| `DEADLINE_EXCEEDED` | 504             | Request timed out                            |

---

| [← Implementing APIs](./api-server.md) | [Table of Contents](./index.md#api-documentation) |     |
| :------------------------------------- | :-----------------------------------------------: | --: |
