# Integration test templates

## `@Post` variant test class

```kotlin
package com.faire.flare_host.dynamo

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.compass.proto.CompassPdpProductAspectsRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.data.provider.DataProviderTester
import com.faire.flare_host.TestFlareHostModule
import com.faire.flare_host.dynamo.CompassPdpProductAspectsDynamoBackedDataProvider.ProductAspectsRecord
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.compass.proto.ProductAspectsRecord as ProductAspectsRecordProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class CompassPdpProductAspectsActionTest {
    @MiskTestModule
    val module = TestFlareHostModule()

    @Inject
    private lateinit var action: CompassPdpProductAspectsAction

    @Inject
    private lateinit var provider: CompassPdpProductAspectsDynamoBackedDataProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @BeforeEach
    fun setUp() {
        sessionDataProvider.setServiceAccountUser(serviceAccountName = "AI_TOOLS")
    }

    @Test
    fun `returns empty entries when no data exists`() {
        val key = Token.generate<PRODUCT>()
        val response = action.lookup(
            CompassPdpProductAspectsRequest(productTokens = listOf(key.id)),
        )
        assertThat(response.productAspects).isEmpty()
    }

    @Test
    fun `returns matching entries for existing keys`() {
        val key1 = Token.generate<PRODUCT>()
        val key2 = Token.generate<PRODUCT>()

        val record1 = ProductAspectsRecord(
            token = key1,
            c1Category = "C1 Category 1",
            oneLineSummary = "One Line Summary 1",
            aspects = mapOf("key1" to "val1"),
            version = "Version 1",
        )
        val record2 = ProductAspectsRecord(
            token = key2,
            c1Category = "C1 Category 2",
            oneLineSummary = "One Line Summary 2",
            aspects = mapOf("key2" to "val2"),
            version = "Version 2",
        )

        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(key1 to record1, key2 to record2),
        )

        val response = action.lookup(
            CompassPdpProductAspectsRequest(productTokens = listOf(key1.id, key2.id)),
        )

        assertThat(response.productAspects).hasSize(2)
        assertThat(response.productAspects[key1.id]).isEqualTo(
            ProductAspectsRecordProto(
                token = key1.id,
                c1Category = "C1 Category 1",
                oneLineSummary = "One Line Summary 1",
                aspects = mapOf("key1" to "val1"),
                version = "Version 1",
            ),
        )
        assertThat(response.productAspects[key2.id]).isEqualTo(
            ProductAspectsRecordProto(
                token = key2.id,
                c1Category = "C1 Category 2",
                oneLineSummary = "One Line Summary 2",
                aspects = mapOf("key2" to "val2"),
                version = "Version 2",
            ),
        )
    }

    @Test
    fun `skips keys that have no data in dynamo`() {
        val existing = Token.generate<PRODUCT>()
        val missing = Token.generate<PRODUCT>()

        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(
                existing to ProductAspectsRecord(
                    token = existing,
                    c1Category = "C1 Category 1",
                    oneLineSummary = "One Line Summary 1",
                    aspects = mapOf("key1" to "val1"),
                    version = "Version 1",
                ),
            ),
        )

        val response = action.lookup(
            CompassPdpProductAspectsRequest(productTokens = listOf(existing.id, missing.id)),
        )

        assertThat(response.productAspects).hasSize(1)
        assertThat(response.productAspects).containsKey(existing.id)
        assertThat(response.productAspects).doesNotContainKey(missing.id)
    }
}
```

## Negative auth tests (no-parameter `@Get` endpoint)

A no-parameter `@Get` derives its key from the session, so both auth rejections in
`requireAiToolsRetailerSession` need coverage. Live example:
`flare-host/src/integrationTest/kotlin/com/faire/flare_host/dynamo/RetailerPreviouslyOrderedProductsActionTest.kt`.

```kotlin
@Test
fun `throws unauthorized when the session has no delegated retailer`() {
    setAiToolsRetailerSession(retailerToken = null)

    assertThatThrownBy {
        action.lookup()
    }.isUnauthorized("AI_TOOLS session must be delegated for a retailer")
}

@Test
fun `throws unauthorized when caller is not the AI_TOOLS service account`() {
    sessionDataProvider.setRetailerUser()

    assertThatThrownBy {
        action.lookup()
    }.isUnauthorized("Access only allowed to AI_TOOLS service accounts")
}
```
