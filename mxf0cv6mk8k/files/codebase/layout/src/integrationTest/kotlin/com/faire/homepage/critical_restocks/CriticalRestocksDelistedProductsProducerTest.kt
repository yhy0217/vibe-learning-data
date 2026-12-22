package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDelistedProductsProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var producer: CriticalRestocksDelistedProductsProducer

    @Test
    fun `only products delisted and not relisted are returned`() {
        val brandToken = testSetupHelper.createBrand().token
        val listed = testSetupHelper.createProductForBrand(brandToken).token
        val delisted = testSetupHelper.createProductForBrand(brandToken).token
        val relisted = testSetupHelper.createProductForBrand(brandToken).token
        delist(brandToken, delisted, relistedAt = null)
        delist(brandToken, relisted, relistedAt = clock.currentDateTime().minusHours(1))

        val result = producer.produces(scored(listOf(listed, delisted, relisted)))

        assertThat(result.productTokens).containsExactly(delisted)
    }

    @Test
    fun `a failed or stopped due-score gate reads nothing`() {
        val stopped = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(NO_SCORES))
        val failed = Result.failure<CriticalRestocksDueScoreGateResult>(IllegalStateException("dynamo"))

        assertThat(producer.produces(stopped)).isEqualTo(CriticalRestocksDelistedProducts(setOf()))
        assertThat(producer.produces(failed)).isEqualTo(CriticalRestocksDelistedProducts(setOf()))
    }

    private fun scored(products: List<Token<PRODUCT>>): Result<CriticalRestocksDueScoreGateResult> =
        Result.success(
            CriticalRestocksDueScoreGateResult.Passed(
                request = CriticalRestocksRequest(
                    retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate()),
                    uncapped = false,
                    startedAtNanos = clock.nanoTime(),
                ),
                thresholds = CriticalRestocksThresholds(),
                computedAt = clock.currentDateTime().minusHours(6),
                candidateScores = products.associateWith { 0.2 },
                candidateBrands = products.associateWith { Token.generate<BRAND>() },
            ),
        )

    private fun delist(brandToken: Token<BRAND>, productToken: Token<PRODUCT>, relistedAt: DateTime?) {
        eventBus.simulatePublish(
            AdminDelistedProductEvent(
                version = 0L,
                brandToken = brandToken,
                productToken = productToken,
                delistedAt = clock.currentDateTime().minusDays(1),
                relistedAt = relistedAt,
                delistReason = MISPRICED_RESOLD_PRODUCT,
                delistComment = null,
                relistComment = null,
                delistedByUserToken = Token.generate(),
                relistedByUserToken = null,
                reportingPartyToken = null,
            ),
        )
    }
}
