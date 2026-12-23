---
name: create-rpc-endpoint
description: Create skeleton for a new service-to-service RPC endpoint including an empty request and response proto. Not for endpoints that web, iOS, Android, or admin clients call.
paths:
  - protos/src/main/proto/**/*_service*.proto
  - "**/*RPCAction.kt"
  - "**/*RpcAction.kt"
  - "**/*RPCServiceApisClient*.kt"
  - protos/**/*_service*.proto
  - protos/**/*_api*.proto
metadata:
  id: b22b6b5a-9a84-42ec-8bb8-d9149f27ccce
  version: 6
  product_area: INFRA
---

# Create RPC Endpoint Skill

## When to Use This Skill

Use this skill when you are adding a new RPC endpoint between services. This skill will help you
build out the initial framework for the RPC definition without populating any request or response
fields/logic.

Do not use it for an endpoint that only clients call (web, iOS, Android, admin tools), even in an
extracted service. Those are HTTP Actions: follow the `endpoints-backend` skill, which adds no `rpc`,
no `*-client` wrapper, and no request message for a GET. If clients and another service both need the
same data, add the HTTP Action for clients and use this skill only for the service-to-service call.

## Understanding RPCs at Faire

Faire uses RPCs for synchronous inter-service communication. Services are typically defined as
top-level modules, such as `catalogs/`, `shipping/`, `payments/` etc.

An RPC contract is defined via a `.proto` file definition such as `shipping_service.proto`
that contains a `service` definition along with `rpc` method definitions. The request and response
protos may be defined in the same file or added to and imported from other proto files if the
service file is large.

The service that is sending an RPC will have access to a client generated from the proto file,
while the service receiving the RPC will implement a `WebAction` that handles the incoming requests.

## Defining an RPC Endpoint

Follow these steps to create a new RPC endpoint

### 1. Identify the Services Involved

Determine which service will be the client (caller) and which will be the receiver (callee).

### 2. Identify the names of the RPC and Request/Response

Based on the user's instructions or current task, identify a reasonable name for the RPC
method. For example, the RPC to fetch insurance rates for a shipment is called
`GetShipmentInsuranceRateRPCAction`, with request/response
`GetShipmentInsuranceRateRpcRequest`/`GetShipmentInsuranceRateRpcResponse`

### 3. Create or Update the Proto File

Identify the `*service.proto` file where the RPC definition should be added based on the callee
service, or create a new one if one does not exist. `shipping_service.proto` is an example for
when the shipping service is a callee.

### 4. Define the RPC service and method

Add the RPC proto definition to the service proto file in an existing `service` definition
or new one. For example:

```proto
service ShippingRPCServiceApis {
  rpc GetShipmentInsuranceRate (GetShipmentInsuranceRateRpcRequest) returns (GetShipmentInsuranceRateRpcResponse);
}
```

Define the RPC request and response protos as empty messages for now:

```proto
message GetShipmentInsuranceRateRpcRequest {}
```

Don't add any fields to the request or response messages yet. An empty skeleton keeps the first
PR free of new cross-service dependencies; fields come in a follow-up.

Use `bazel build //protos/... --config=remote_cache` (or `./build-protos`) to build required kotlin files for the proto definitions, required
for the next steps.

### 5. Implement a skeleton action the RCP action in the callee service

In the callee service, implement a new `WebAction` that handles the incoming RPC requests.
The class should extend `WebAction` and `*BlockingServer`, where the `BlockingServer` name
is derived from the previously generated proto file for the new `rpc` definition.

For example:

```kotlin
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetShipmentInsuranceRateRPCAction
  : WebAction, ShippingRPCServiceApisGetShipmentInsuranceRateBlockingServer {

    @BackendAccess
    @UserSession
    @RequiredCapabilities()
    @LogResponse
    override fun GetShipmentInsuranceRate(
        request: GetShipmentInsuranceRateRpcRequest,
    ): GetShipmentInsuranceRateRpcResponse {
        return GetShipmentInsuranceRateRpcResponse()
    }
}
```

### 6. Register the WebAction

Install a `WebActionModule` in the callee service to register the new `WebAction`.

### 7. Add a test fake for the caller service

In the caller service, add a test fake implementation of the RPC call. Use `FakeShippingRPCServiceApisClient`
as an example.

### 8. Authorize the caller in `platform-configs` (human handoff)

RPC authorization at the code level (`@UserSession`/`@RequiredCapabilities` on the `WebAction`)
does not grant network access. The service mesh (Linkerd) enforces a separate,
infrastructure-level allowlist: the caller service must be listed in the callee's
`upstream_services` in the **`platform-configs`** repo, at
`infra/terraform/**/<callee-service>/app.tf`. Without this, calls fail at the network layer
(403 / connection refused / `fetch failed`) even though the RPC code is correct.

**Only relevant the first time this service pair talks to each other**: if the caller already
has any other existing RPC (or internal API) call to this same callee service, it's already
listed in `upstream_services` and this step is a no-op — skip it.

Otherwise, ask a human to add the caller service's name to `upstream_services` in the callee's
`app.tf` and apply via Spacelift, **before** the new RPC goes live. Add both
`mirror_to_other_regions` and a region-specific `<SERVICE>_URL` override when the caller
serves traffic from a region the callee isn't deployed to, so those regions route to the
primary region instead of failing.

Examples: [platform-configs#42674](https://github.com/Faire/platform-configs/pull/42674),
[platform-configs#44261](https://github.com/Faire/platform-configs/pull/44261).
