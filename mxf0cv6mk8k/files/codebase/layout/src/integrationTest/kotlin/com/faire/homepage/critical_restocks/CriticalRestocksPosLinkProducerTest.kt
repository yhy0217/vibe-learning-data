package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val NOT_REQUESTED: Result<CriticalRestocksDueScoreGateResult> =
    Result.success(CriticalRestocksDueScoreGateResult.NotRequested)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksPosLinkProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var producer: CriticalRestocksPosLinkProducer

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `no request is not linked`() {
        assertThat(producer.produces(null, NOT_REQUESTED)).isEqualTo(CriticalRestocksPosLink.NOT_LINKED)
    }

    @Test
    fun `a retailer without a pos link is not linked`() {
        testSetupHelper.createRetailer(token = retailerToken)

        assertThat(producer.produces(request(), NOT_REQUESTED)).isEqualTo(CriticalRestocksPosLink.NOT_LINKED)
    }

    @Test
    fun `a retailer with an active pos link is linked`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE)

        assertThat(producer.produces(request(), NOT_REQUESTED)).isEqualTo(CriticalRestocksPosLink(linked = true))
    }

    @Test
    fun `a retailer whose pos link is unlinked is not linked`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE, RetailerPosLinkEvent.Status.UNLINKED)

        assertThat(producer.produces(request(), NOT_REQUESTED)).isEqualTo(CriticalRestocksPosLink.NOT_LINKED)
    }

    @Test
    fun `a disabled feature skips the lookup even for a linked retailer`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE)

        val result = producer.produces(request(), Result.success(CriticalRestocksDueScoreGateResult.Suppressed(DISABLED)))

        assertThat(result).isEqualTo(CriticalRestocksPosLink.NOT_LINKED)
    }

    @Test
    fun `other due-score suppressions and failures still look up the link`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE)
        val linked = CriticalRestocksPosLink(linked = true)

        assertThat(producer.produces(request(), Result.success(CriticalRestocksDueScoreGateResult.Suppressed(BELOW_GATE))))
            .isEqualTo(linked)
        assertThat(producer.produces(request(), Result.failure(IllegalStateException("dynamo")))).isEqualTo(linked)
    }

    private fun request(): CriticalRestocksRequest = CriticalRestocksRequest(
        retailerSessionData = FakeRetailerSessionData(retailerToken = retailerToken),
        uncapped = false,
        startedAtNanos = 0L,
    )
}
