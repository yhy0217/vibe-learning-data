|     | [Table of Contents](./index.md#api-documentation) | [Implementing APIs →](./api-server.md) |
| :-- | :-----------------------------------------------: | -------------------------------------: |

---

# API Design at Faire

This guide provides a comprehensive overview of Faire's API patterns. It covers how requests flow
through the system, common conventions, and links to detailed guides for implementing and calling
APIs.

> [!NOTE]
> Shared terminology used across API docs:
>
> - **edge routing**: path-based request routing at nginx + edge-router before backend handlers
> - **web-proxy**: a backend proxy layer that handles/forwards selected web traffic and consumes
>   edge-routing headers
> - **monolith**: `backend/backend-*` projects
> - **service projects**: Misk/WebAction services outside the monolith (for example `retailers/`,
>   `catalogs/`)
>
> See [Frontend Traffic](./api-server.md#frontend-traffic) for runtime routing details.

## How to Use This Guide

**Implementing an API?**

See [Implementing APIs](./api-server.md) for:

- Choosing the right pattern (WebAction vs JAX-RS)
- Server authentication and authorization
- Complete implementation examples

**Calling an API?**

See [Calling APIs](./api-client.md) for:

- Frontend (TypeScript) - generated hooks and types
- Kotlin callers - gRPC for service APIs, Retrofit/HTTP for monolith APIs
- Client authentication and error handling

**New to Faire's backend?**

Start here with [How Requests Are Handled](#how-requests-are-handled), then continue to the guide that matches your task.

> [!NOTE]
> You should have basic familiarity with Kotlin, HTTP methods, and REST API concepts.
> [Protocol Buffers](https://protobuf.dev/) knowledge is helpful but explained as needed.

## Architectural Direction

> [!WARNING]
> Faire is actively transitioning from a monolithic architecture to a service-oriented architecture. **New API
> development should occur in dedicated service projects** rather than in the `backend/backend-*` monolith. This
> architectural direction influences API pattern selection and project placement.

When building new APIs, prefer creating them in dedicated service projects (e.g.,
[`retailers/`](https://github.com/Faire/backend/tree/main/retailers),
[`catalogs/`](https://github.com/Faire/backend/tree/main/catalogs),
[`messenger/`](https://github.com/Faire/backend/tree/main/messenger)) rather than adding to the monolith.
The monolith ([`backend/backend-*`](https://github.com/Faire/backend/tree/main/backend)) is reserved for:

- Maintaining existing endpoints that cannot yet be migrated
- Core shared functionality that genuinely belongs in the monolith
- Endpoints that will be migrated to services in the near term

For new feature development, work with your team to determine the appropriate service boundary and create or
extend a service project.

## How Requests Are Handled

Before diving into specific API patterns, here's how an HTTP request flows through Faire's backend.

### The Journey of a Request

When a client calls your API, the request passes through several layers:

1. **Edge routing** - Receives the raw request and routes by path
2. **Owning API service** - Matches the URL pattern to a handler class/method
3. **Authentication** - Validates credentials and establishes identity (user or service)
4. **Deserialization** - Converts the request body (JSON or protobuf) into typed objects
5. **Your Code** - Executes business logic and returns a response
6. **Serialization** - Converts your response object back to JSON or protobuf

```mermaid
sequenceDiagram
    participant Client
    participant Edge routing
    participant API service
    participant Auth
    participant Handler

    Client->>Edge routing: POST /api/ping
    Edge routing->>API service: Forward request
    API service->>Auth: Validate credentials
    Auth->>Handler: Call ping(request)
    Handler->>Client: Return response
```

### Example: A Simple Ping Endpoint

Throughout these guides, we use a simple ping/pong API as our running example. A client sends:

```http
POST /api/ping HTTP/1.1
Content-Type: application/json
Authorization: Bearer <token>

{"message": "hello"}
```

The server:

1. Routes `POST /api/ping` to the `PingAction` handler
2. Validates the JWT token and checks user roles
3. Deserializes the JSON body into a `PingRequest` object
4. Calls your `ping(request)` method
5. Serializes the `PongResponse` to JSON and returns it

See [Implementing APIs](./api-server.md) for how to build this endpoint, or
[Calling APIs](./api-client.md) for how to call it.

## Common Tasks & Recipes

### I just want to find where this API is implemented

Given a route like `/api/orders/{order_token}/shipments`, here are strategies to locate the implementation:

**Search by route path:**

```bash
# Search the entire codebase (recommended starting point)
rg '@Path.*orders.*shipments'
rg '@Get.*api/orders'
rg '@Post.*api/orders'

# Narrow to specific areas if you know where to look
rg '@Path.*orders.*shipments' backend/           # JAX-RS in monolith
rg '@Get.*api/orders' retailers/                 # WebAction in a service
```

**Search by class name patterns:**

```bash
# Search by naming conventions
rg 'class.*Shipment.*Api'        # Api suffix = JAX-RS
rg 'class.*Shipment.*Action'     # Action suffix = WebAction

# Or narrow to specific areas
rg 'class.*Shipment.*Api' backend/
rg 'class.*Shipment.*Action' retailers/
```

**Search in proto files first:**

```bash
# Find the proto definition, then search for the implementation
rg 'GetShipmentsRequest\|GetShipmentsResponse' protos/
# Then search for the proto type name in Kotlin files
rg 'GetShipmentsResponse' --type kotlin
```

### I just want to know which pattern to use

**Quick answer:**

- New development → Use [WebAction](./api-server.md#webaction-apis) in a service project
- Service-to-service → Use [gRPC](./api-server.md#grpc-services) (implemented via WebAction)
- Maintaining monolith → Use [JAX-RS](./api-server.md#jax-rs-apis-monolith) (only if migration not feasible)

See [Choosing the Right Pattern](./api-server.md#choosing-the-right-pattern) for the full decision tree.

---

|     | [Table of Contents](./index.md#api-documentation) | [Implementing APIs →](./api-server.md) |
| :-- | :-----------------------------------------------: | -------------------------------------: |
