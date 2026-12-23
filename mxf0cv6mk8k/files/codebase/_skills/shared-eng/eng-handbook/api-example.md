# Building Your First API

This walkthrough demonstrates creating a new API endpoint from scratch. Work through each step to
practice the concepts from the API guides.

For more complex real-world examples, see the service projects in the codebase
(e.g., [`catalogs/`](https://github.com/Faire/backend/tree/main/catalogs),
[`retailers/`](https://github.com/Faire/backend/tree/main/retailers)).

## 1. Define the Proto Messages

```proto
// protos/protos-ping/src/main/proto/faire/ping/ping_service.proto
syntax = "proto2";
package faire.ping;

import "faire/protobuf/validation.proto";

message PingRequest {
  // The message to echo back
  optional string message = 1;

  // Optional: specify response delay for testing (0-5000ms)
  optional int32 delay_ms = 2 [
    (.faire.protobuf.validation.int32Rules).gte = 0,
    (.faire.protobuf.validation.int32Rules).lte = 5000
  ];
}

message PongResponse {
  // The echoed message
  optional string message = 1;

  // Server timestamp when request was processed
  optional int64 processed_at_ms = 2;
}
```

## 2. Build the Proto

```bash
./gradlew buildProtos
```

## 3. Implement the WebAction

```kotlin
// ping/src/main/kotlin/com/faire/ping/actions/PingAction.kt
package com.faire.ping.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.ping.PingRequest
import com.faire.ping.PongResponse
import com.faire.ping.service.PingService
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON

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

## 4. Write Tests

For user-facing HTTP endpoints, integration tests typically use user testers. Test clients are more
common for RPC-focused tests.

```kotlin
// ping/src/integrationTest/kotlin/com/faire/ping/actions/PingActionTest.kt
@Test
fun `returns pong with echoed message`() {
    val response = retailerUserTester.post(
        "/api/ping",
        body = PingRequest(message = "hello"),
    )

    assertThat(response.status).isEqualTo(200)
    val body = response.body<PongResponse>()
    assertThat(body.message).isEqualTo("hello")
    assertThat(body.processedAtMs).isNotNull()
}

@Test
fun `returns 401 for unauthenticated request`() {
    val response = anonymousUserTester.post(
        "/api/ping",
        body = PingRequest(message = "hello"),
    )

    assertThat(response.status).isEqualTo(401)
}

@Test
fun `respects delay parameter`() {
    val startTime = System.currentTimeMillis()

    val response = retailerUserTester.post(
        "/api/ping",
        body = PingRequest(message = "hello", delayMs = 100),
    )

    val elapsed = System.currentTimeMillis() - startTime
    assertThat(response.status).isEqualTo(200)
    assertThat(elapsed).isGreaterThanOrEqualTo(100)
}
```

## 5. Run Tests and Lint

Tests that make HTTP requests to WebActions are **integration tests** (they test the full request
pipeline). Unit tests would mock the service layer directly.

```bash
# Run integration tests for the ping project
./gradlew :ping:integrationTest --tests "*PingActionTest"

# Lint the code
./gradlew :ping:detekt
```
