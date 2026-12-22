package com.faire.catalogs.web_bridge.persistence

import com.faire.catalogs.web_bridge.WebBridgeTestModule
import com.faire.catalogs.web_bridge.createWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.persistence.queries.WebBridgeSkippedProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.web_bridge.DismissReason
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeSkippedProductEventConsumerTest {
    @MiskTestModule
    private val module = WebBridgeTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncs dismiss reason and notes from event`() {
        val brandToken = Token.generate<BRAND>()

        val event = serviceEventFixture.createWebBridgeSkippedProduct(
            brandToken = brandToken,
            pageOptionToken = "option1",
            dismissReason = DismissReason.OTHER,
            dismissReasonNotes = "custom notes",
        )

        transactor.callPrimaryReadOnly { session ->
            val skipped = WebBridgeSkippedProductQueries.findByIdOrNull(session, event.skippedProductId)
            assertThat(skipped).isNotNull()
            assertThat(skipped!!.dismissReason).isEqualTo(DismissReason.OTHER)
            assertThat(skipped.dismissReasonNotes).isEqualTo("custom notes")
        }
    }

    @Test
    fun `syncs null dismiss reason and notes from event`() {
        val brandToken = Token.generate<BRAND>()

        val event = serviceEventFixture.createWebBridgeSkippedProduct(
            brandToken = brandToken,
            pageOptionToken = "option1",
        )

        transactor.callPrimaryReadOnly { session ->
            val skipped = WebBridgeSkippedProductQueries.findByIdOrNull(session, event.skippedProductId)
            assertThat(skipped).isNotNull()
            assertThat(skipped!!.dismissReason).isNull()
            assertThat(skipped.dismissReasonNotes).isNull()
        }
    }
}
