package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksForSaleProductsProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var producer: CriticalRestocksForSaleProductsProducer

    @Test
    fun `only published products that are for sale are returned`() {
        val brandToken = testSetupHelper.createBrand().token
        val forSale = testSetupHelper.createProductForBrand(brandToken).token
        val draft = testSetupHelper.createProductForBrand(
            brandToken,
            lifecycleState = Product.LifecycleState.DRAFT,
        ).token
        val salesPaused = testSetupHelper.createProductForBrand(brandToken, state = Product.State.SALES_PAUSED).token

        val result = producer.produces(scored(listOf(forSale, draft, salesPaused)))

        assertThat(result.productTokens).containsExactly(forSale)
    }

    @Test
    fun `a failed or stopped due-score gate reads nothing`() {
        val stopped = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(NO_SCORES))
        val failed = Result.failure<CriticalRestocksDueScoreGateResult>(IllegalStateException("dynamo"))

        assertThat(producer.produces(stopped)).isEqualTo(CriticalRestocksForSaleProducts(setOf()))
        assertThat(producer.produces(failed)).isEqualTo(CriticalRestocksForSaleProducts(setOf()))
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
}
