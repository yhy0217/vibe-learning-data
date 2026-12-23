# Dark Reads for Service Extraction

Dark reads compare results between the monolith (system of truth) and the new service by making
parallel requests and logging differences, without affecting user-facing behavior. The monolith
result is always returned to the caller; the service result is compared asynchronously.

## Prerequisites

Before starting, ensure:

- The migrated service has RPC endpoints defined (protos compiled)
- The monolith code path still exists (will be system of truth)
- The feature is behind a settings gate
- Product area is identified for metrics/logging
- **The operation is a READ, not a WRITE.** Dark reads execute both monolith and service
  paths simultaneously. For write operations this causes double-writes. Mutations must
  skip dark reads and go directly to RPC with percentage-based rollout (starting at 10%).
- **The code path does not call external vendor APIs** (EasyPost, Stripe, payment processors,
  etc.). Dark reads would invoke the vendor API from both monolith and service, causing
  duplicate side effects (e.g., double-uploading shipping documents, double-purchasing insurance).

## Step-by-Step Implementation

### Step 1: Set Up RPC Client Module (skip if already exists)

Create in `{service}-migrating/{service}-migrating-client/`.

**File**: `{service}-migrating-client/src/main/kotlin/com/faire/{service}/client/{Service}ClientModule.kt`

```kotlin
package com.faire.{service}.client

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.{service}.proto.Grpc{Service}RPCServiceClient
import com.faire.{service}.proto.{Service}RPCServiceClient
import com.google.inject.Provides
import jakarta.inject.Singleton

object {Service}ClientModule : InstallOnceModule() {
    @Singleton
    @Provides
    internal fun provides{Service}Client(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): {Service}RPCServiceClient {
        val serviceBaseUrl = configVars.getString(BackendConfigKey.{SERVICE}_BASE_URL)
        return Grpc{Service}RPCServiceClient(s2sGrpcClientFactory.create(serviceBaseUrl))
    }
}
```

- Use `S2sGrpcClientFactory` for service-to-service gRPC clients
- Get base URL from `BackendConfigKey` configuration
- Mark provider as `@Singleton`
- Generate protos if needed: `bazel build //{service}/{service}-migrating/{service}-migrating-proto/...`

### Step 2: Install Client Module in Monolith

```kotlin
// In backend-{area}/src/main/kotlin/com/faire/{area}/{Area}Module.kt
install({Service}ClientModule)
```

Add the `BUILD.bazel` target that contains `{Service}ClientModule` to `deps` in
`backend-{area}/src/main/kotlin/BUILD.bazel`.

### Step 3: Create Settings (skip if already exist)

Two `FeatureToggleSetting`s are needed: one for dark reads (comparison phase) and one for
full migration (cutover phase).

**File**: `{service}-migrating-settings/src/main/kotlin/com/faire/{service}/{Service}Setting.kt`

```kotlin
package com.faire.{service}

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object {Service}Setting : ObjectSettingsCollectionDefinition(ProductArea.{PRODUCT_AREA}) {
    val ENABLE_{FEATURE}_DARK_READS: FeatureToggleSetting<Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Enable dark reads for {feature} to compare monolith vs {service} service results",
        defaultValue = false,
        defaultTestValue = false,
    )

    val ENABLE_{FEATURE}_MIGRATION: FeatureToggleSetting<Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = "Enable full migration for {feature} — routes all reads to {service} service",
        defaultValue = false,
        defaultTestValue = false,
    )
}
```

Register in configuration module:

```kotlin
// {service}-migrating-settings/src/settingsValues/kotlin/com/faire/{service}/{Service}SettingConfigurationModule.kt
package com.faire.{service}

import com.faire.settings.definitions.SettingsCollectionDefinitionModule

object {Service}SettingConfigurationModule :
    SettingsCollectionDefinitionModule({Service}Setting)
```

### Step 4: Implement Dark Read Service

The core wrapper uses `ShadowReadExecutor` with a 3-phase pattern:

- **Phase 1** (disabled): Monolith only
- **Phase 2** (dark reads): Both called, monolith returned, compared async
- **Phase 3** (migration): Service only

**File**: `backend-{area}/src/main/kotlin/com/faire/{area}/{Feature}DarkReadService.kt`

```kotlin
package com.faire.{area}

import com.faire.core.env.ServiceName
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ReadSession
import com.faire.multi_services.ShadowComparator
import com.faire.multi_services.ShadowReadExecutor
import com.faire.{service}.{Service}Setting.ENABLE_{FEATURE}_DARK_READS
import com.faire.{service}.{Service}Setting.ENABLE_{FEATURE}_MIGRATION
import com.faire.{service}.proto.{Service}RPCServiceClient
import com.faire.{service}.proto.{FeatureRequest}
import com.faire.{service}.proto.{FeatureResponse}
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KFunction

@Singleton
internal class {Feature}DarkReadService @Inject constructor(
    private val shadowReadExecutorFactory: ShadowReadExecutor.Factory,
    private val serviceName: ServiceName,
    private val settings: Settings,
    private val {service}Client: {Service}RPCServiceClient,
    private val monolith{Feature}Service: {Feature}Service,
) {
    private val shadowReadExecutor by lazy {
        shadowReadExecutorFactory.create(
            remoteServiceName = ServiceName("{service}"),
            productArea = ProductArea.{PRODUCT_AREA},
            threadPoolSize = 3,
            maxThreadPoolQueueSize = 10,
        )
    }

    fun get{Feature}WithDarkReads(
        session: ReadSession,
        request: {FeatureRequest},
    ): {FeatureResponse} {
        // Phase 3: Full migration — route all reads to service
        if (settings.get(ENABLE_{FEATURE}_MIGRATION)) {
            return {service}Client.get{Feature}(request)
        }

        // Phase 1: Dark reads disabled — monolith only
        if (!settings.get(ENABLE_{FEATURE}_DARK_READS)) {
            return monolith{Feature}Service.get{Feature}(session, request)
        }

        // Phase 2: Dark reads enabled — call both, return monolith, compare async
        return executeWithShadowRead(
            callingMethod = ::get{Feature}WithDarkReads,
            comparator = {Feature}ResponseComparator,
            realReadAction = {
                monolith{Feature}Service.get{Feature}(session, request)
            },
            shadowReadAction = {
                {service}Client.get{Feature}(request)
            },
        )
    }

    private fun <R : C, C : Any> executeWithShadowRead(
        callingMethod: KFunction<R>,
        comparator: ShadowComparator<C>,
        realReadAction: () -> R,
        shadowReadAction: () -> R,
    ): R {
        return shadowReadExecutor
            .shadowRead(
                callingMethod = callingMethod,
                comparator = comparator,
                systemOfTruth = serviceName,
                realReadAction = realReadAction,
                shadowReadAction = shadowReadAction,
                logStacktrace = false,
            )
            .getOrElse { throwable -> throw throwable }
    }
}
```

**Critical implementation details:**

- `shadowReadExecutor` uses `by lazy` — only created when dark reads are actually enabled
- `systemOfTruth = serviceName` — monolith is source of truth during migration
- Start with `ShadowComparators.DefaultProtoComparator()` and refine as needed
- Thread pool: start conservative (3 threads, queue 10) — increase only if seeing silently discarded requests
- `logStacktrace = false` unless actively debugging specific mismatches

### Step 5: Create Response Comparator

Start with `ShadowComparators.DefaultProtoComparator()` if the response is a proto message
and you don't need to ignore specific fields. Create a custom comparator only when you need to:

- Ignore expected differences (timestamps, generated IDs, ordering)
- Use tolerance for floating point comparisons
- Provide field-level diff messages for debugging

**File**: `backend-{area}/src/main/kotlin/com/faire/{area}/{Feature}ResponseComparator.kt`

```kotlin
package com.faire.{area}

import com.faire.multi_services.ShadowComparator
import com.faire.multi_services.ShadowResult
import com.faire.{service}.proto.{FeatureResponse}

internal object {Feature}ResponseComparator : ShadowComparator<{FeatureResponse}> {
    override fun compare(
        localResult: Result<{FeatureResponse}>,
        remoteResult: Result<{FeatureResponse}>,
    ): ShadowResult {
        // Both failed — no diff
        if (localResult.isFailure && remoteResult.isFailure) {
            return ShadowResult(
                hasDiffs = false,
                diffs = emptyList(),
                localException = localResult.exceptionOrNull(),
                remoteException = remoteResult.exceptionOrNull(),
            )
        }

        // One failed, one succeeded — always a diff
        if (localResult.isFailure || remoteResult.isFailure) {
            return ShadowResult(
                hasDiffs = true,
                diffs = listOf("One implementation failed while the other succeeded"),
                localException = localResult.exceptionOrNull(),
                remoteException = remoteResult.exceptionOrNull(),
            )
        }

        val local = localResult.getOrThrow()
        val remote = remoteResult.getOrThrow()
        val diffs = mutableListOf<String>()

        // Compare specific fields — customize per response type
        if (local.fieldName != remote.fieldName) {
            diffs.add("fieldName mismatch: local=${local.fieldName}, remote=${remote.fieldName}")
        }

        // For lists, compare sizes first then contents
        if (local.items?.size != remote.items?.size) {
            diffs.add("items size mismatch: local=${local.items?.size}, remote=${remote.items?.size}")
        } else if (local.items != remote.items) {
            diffs.add("items content mismatch")
        }

        return ShadowResult(
            hasDiffs = diffs.isNotEmpty(),
            diffs = diffs,
            localException = null,
            remoteException = null,
        )
    }
}
```

**Comparator best practices:**

- Handle both success and failure cases
- Return `hasDiffs = false` when both implementations fail the same way
- Provide detailed diff messages for debugging
- For floating point comparisons, use tolerance (avoid strict equality)
- For lists, check size first, then contents
- For proto messages, can use `equals()` if order-independent

### Step 6: Update API/Service Layer

Replace the direct monolith call with the dark read service:

```kotlin
// Before
fun get{Feature}(request: {FeatureRequest}): {FeatureResponse} {
    return monolith{Feature}Service.get{Feature}(session, request)
}

// After
fun get{Feature}(request: {FeatureRequest}): {FeatureResponse} {
    return {feature}DarkReadService.get{Feature}WithDarkReads(
        session = session,
        request = request,
    )
}
```

### Step 7: Write Unit Tests

Use `RealShadowReadExecutor` in tests by creating a `ShadowReadExecutor.Factory` that wires
`FaireExecutors`, `TestActionScoper`, and `Provider { null }` for `actionScopedRequestInformation`.
See `backend/backend-search/src/integrationTest/kotlin/com/faire/search/DarkReadsImpressionBlockingTest.kt`
for a real-world example.

**Required test coverage** (5 scenarios):

1. Dark reads disabled — only monolith called, service never invoked
2. Dark reads enabled — both called, monolith result returned to caller
3. Migration complete — only service called, monolith bypassed
4. Service fails during dark reads — monolith result still returned (no user impact)
5. Comparator catches differences — differences logged (check logs)

### Step 8: Write Comparator Tests (only if custom comparator)

Skip if using `ShadowComparators.DefaultProtoComparator()`.

## Commit Structure

Break implementation into logical, reviewable commits:

| Commit       | Contents                                          | Subject                                               |
| ------------ | ------------------------------------------------- | ----------------------------------------------------- |
| 1            | RPC client module + monolith install + proto deps | `Add {Service} RPC client module for dark reads`      |
| 2            | Settings definitions + configuration module       | `Add settings for {feature} dark reads and migration` |
| 3 (optional) | Custom comparator + comparator tests              | `Add {Feature}ResponseComparator with tests`          |
| 4            | Dark read service + unit tests                    | `Add {Feature}DarkReadService with dark read logic`   |
| 5            | API layer integration                             | `Integrate {feature} dark reads into API layer`       |

## Common Pitfalls

1. **Not blocking side effects**: Ensure dark read header prevents impressions, events, writes
2. **Comparator too strict**: Allow for acceptable differences (timestamps, ordering)
3. **Thread pool too small**: Increase if seeing silently discarded requests
4. **Missing error handling**: Service failures should not break monolith path
5. **Settings not gated**: Always use settings to control rollout
6. **Comparing wrong system of truth**: During migration, monolith is truth; after, service is truth
7. **Test mocks and localization**: Define and use consistent test data for both implementations; avoid adding localization data outside test scope

## Files to Create/Modify

**New files:**

- `{service}-migrating-client/src/main/kotlin/com/faire/{service}/client/{Service}ClientModule.kt`
- `{service}-migrating-settings/src/main/kotlin/com/faire/{service}/{Service}Setting.kt`
- `backend-{area}/src/main/kotlin/com/faire/{area}/{Feature}DarkReadService.kt`
- `backend-{area}/src/main/kotlin/com/faire/{area}/{Feature}ResponseComparator.kt` (optional)
- `backend-{area}/src/test/kotlin/com/faire/{area}/{Feature}DarkReadServiceTest.kt`
- `backend-{area}/src/test/kotlin/com/faire/{area}/{Feature}ResponseComparatorTest.kt` (optional)

**Modified files:**

- `backend-{area}/src/main/kotlin/com/faire/{area}/{Area}Module.kt` (install client module)
- `backend-{area}/src/main/kotlin/com/faire/{area}/{Feature}Api.kt` (use dark read service)
- `backend-{area}/src/main/kotlin/BUILD.bazel` (add dependencies)

## Reference Examples

- RPC client module: `brands/brands-payouts/brands-payouts-migrating/src/main/kotlin/com/faire/brands/BrandsServiceLegalEntityMigratingApisClientModule.kt`
- Shadow read executor: `core/core-service-extraction/src/main/kotlin/com/faire/multi_services/RealShadowReadExecutor.kt`
- Dark read annotation: `core/core-endpoints/src/main/kotlin/com/faire/api/DarkReads.kt`
- Dark read test: `backend/backend-search/src/integrationTest/kotlin/com/faire/search/DarkReadsImpressionBlockingTest.kt`

## Related Playbooks and Skills

- `settings` — Creating feature toggle settings for dark read gates
- [plan-refactor playbook](plan-refactor.md) — Planning the overall service extraction
- `create-rpc-endpoint` — Creating the RPC endpoint the dark read calls
- `internal-api-client` — Creating internal API clients
