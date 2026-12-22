package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerGoogleSearchKnowledgeGraphMetadataTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.knowledge_graph.RetailerGoogleSearchKnowledgeGraphMetadataEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerGoogleSearchKnowledgeGraphMetadataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `inserting works correctly`() {
        val retailerToken = Token.generate<RETAILER>()
        var version = 0L
        eventBus.simulatePublish(
            RetailerGoogleSearchKnowledgeGraphMetadataEvent(
                retailerToken = retailerToken,
                lastSearchedAt = clock.currentDateTime(),
                type = "Tea store",
                version = version++,
            ),
        )

        val expectedRetailerToken = retailerToken
        transactor.callPrimaryReadOnly { session ->
            val dbMetadata = session.createYawnCriteria(DbRetailerGoogleSearchKnowledgeGraphMetadataTable) { metadata ->
                addEq(metadata.retailerToken, retailerToken)
            }.uniqueResult()!!
            with(dbMetadata) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(type).isEqualTo("Tea store")
                assertThat(lastSearchedAt).isEqualTo(clock.currentDateTime())
            }
        }

        clock.advance(1, TimeUnit.HOURS)
        val updatedTime = clock.currentDateTime()
        eventBus.simulatePublish(
            RetailerGoogleSearchKnowledgeGraphMetadataEvent(
                retailerToken = retailerToken,
                lastSearchedAt = updatedTime,
                type = "Coffee shop",
                version = version,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val updatedMetadata = session.createYawnCriteria(DbRetailerGoogleSearchKnowledgeGraphMetadataTable) { metadata ->
                addEq(metadata.retailerToken, retailerToken)
            }.uniqueResult()!!
            with(updatedMetadata) {
                assertThat(lastSearchedAt).isEqualTo(updatedTime)
                assertThat(type).isEqualTo("Coffee shop")
            }
        }
    }
}
