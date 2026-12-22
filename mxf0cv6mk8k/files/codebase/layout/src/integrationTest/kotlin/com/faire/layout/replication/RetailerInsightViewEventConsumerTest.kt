package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerInsightView
import com.faire.layout.persistence.DbRetailerInsightViewTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerInsightViewEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerInsightViewEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var insightToken: Token<RETAILER_BRAND_INSIGHT>
    private lateinit var originalEvent: RetailerInsightViewEvent

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        insightToken = Token.generate()

        originalEvent = RetailerInsightViewEvent(
            retailerToken = retailerToken,
            insightToken = insightToken,
            createdAt = clock.currentDateTime(),
            version = 0L,
        )

        eventBus.simulatePublish(originalEvent)
    }

    @Test
    fun `retailer insight view rows are created`() {
        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerInsightView(session, retailerToken, insightToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.retailerToken).isEqualTo(retailerToken)
            assertThat(dbRow.insightToken).isEqualTo(insightToken)
            assertThat(dbRow.sourceVersion).isEqualTo(0L)
        }
    }

    @Test
    fun `retailer insight view rows are updated`() {
        eventBus.simulatePublish(originalEvent.copy(version = 1L))

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerInsightView(session, retailerToken, insightToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.sourceVersion).isEqualTo(1L)
        }
    }

    private fun getRetailerInsightView(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        insightToken: Token<RETAILER_BRAND_INSIGHT>,
    ): DbRetailerInsightView? {
        return session.createYawnCriteria(DbRetailerInsightViewTable) { row ->
            addEq(row.cid.retailerToken, retailerToken)
            addEq(row.cid.insightToken, insightToken)
        }.uniqueResult()
    }
}
