package com.faire.layout.replication

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerPosLinkTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class RetailerPosLinkEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `upserting retailer pos links works correctly`() {
        val retailer = testSetupHelper.createRetailer()
        val retailerToken = retailer.token
        val linkToken = "rposl_test".toToken<TokenType.RETAILER_POS_RETAILER_LINK>()

        val originalEvent = RetailerPosLinkEvent(
            token = linkToken,
            retailerToken = retailerToken,
            posType = RetailerPosType.SQUARE,
            status = RetailerPosLinkEvent.Status.UNLINKED,
            relinkRequired = false,
            volatile = false,
            version = 0L,
        )
        eventBus.simulatePublish(originalEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbLink = session.createYawnCriteria(DbRetailerPosLinkTable) { row ->
                addEq(row.retailerLinkToken, linkToken)
            }.uniqueResult()!!

            assertThat(dbLink.retailer!!.token).isEqualTo(retailerToken)
            assertThat(dbLink.posType).isEqualTo(RetailerPosType.SQUARE)
            assertThat(dbLink.status).isEqualTo(RetailerPosLinkEvent.Status.UNLINKED)
            assertThat(dbLink.relinkRequired).isFalse()
            assertThat(dbLink.version).isEqualTo(0L)
        }

        val updatedEvent = originalEvent.copy(status = RetailerPosLinkEvent.Status.LINKED)
        eventBus.simulatePublish(updatedEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbLink = session.createYawnCriteria(DbRetailerPosLinkTable) { row ->
                addEq(row.retailerLinkToken, linkToken)
            }.uniqueResult()!!

            assertThat(dbLink.status).isEqualTo(RetailerPosLinkEvent.Status.LINKED)
            assertThat(dbLink.version).isEqualTo(1L)
        }
    }

    @Test
    fun `volatile events are not consumed`() {
        val retailer = testSetupHelper.createRetailer()
        val retailerToken = retailer.token
        val linkToken = "rposl_test".toToken<TokenType.RETAILER_POS_RETAILER_LINK>()

        val volatileEvent = RetailerPosLinkEvent(
            token = linkToken,
            retailerToken = retailerToken,
            posType = RetailerPosType.SQUARE,
            status = RetailerPosLinkEvent.Status.UNLINKED,
            relinkRequired = false,
            volatile = true,
            version = 0L,
        )
        eventBus.simulatePublish(volatileEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbLink = session.createYawnCriteria(DbRetailerPosLinkTable) { row ->
                addEq(row.retailerLinkToken, linkToken)
            }.uniqueResult()

            assertThat(dbLink).isNull()
        }
    }
}
