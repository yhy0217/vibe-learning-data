package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.Passed
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_UNAVAILABLE
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RENDER_GATE = CriticalRestocksThresholds().renderGate

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksPurchaseGateProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var producer: CriticalRestocksPurchaseGateProducer

    private val retailerToken = Token.generate<RETAILER>()
    private val request = CriticalRestocksRequest(
        retailerSessionData = FakeRetailerSessionData(retailerToken = retailerToken),
        uncapped = false,
        startedAtNanos = 0L,
    )
    private lateinit var brandToken: Token<BRAND>
    private lateinit var now: DateTime

    @BeforeEach
    fun setUp() {
        brandToken = testSetupHelper.createBrand().token
        now = clock.currentDateTime()
    }

    @Test
    fun `a failed due-score read returns score_unavailable`() {
        assertThat(producer.produces(Result.failure(IllegalStateException("dynamo"))))
            .isEqualTo(Suppressed(SCORE_UNAVAILABLE))
    }

    @Test
    fun `an earlier stop passes through without reading purchases`() {
        assertThat(producer.produces(Result.success(CriticalRestocksDueScoreGateResult.NotRequested)))
            .isEqualTo(NotRequested)
        assertThat(producer.produces(Result.success(CriticalRestocksDueScoreGateResult.Suppressed(NO_SCORES))))
            .isEqualTo(Suppressed(NO_SCORES))
    }

    @Test
    fun `each candidate carries its score and last Faire order`() {
        val products = products(6)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusDays(10)) }

        val result = producer.produces(scored(products.associateWith { 0.2 })) as Passed

        assertThat(result.candidates.map { it.productToken }).containsExactlyInAnyOrderElementsOf(products)
        assertThat(result.candidates.map { it.dueFinal }.distinct()).containsExactly(0.2)
        assertThat(result.candidates.map { it.lastOrderedAt.millis }.distinct())
            .containsExactly(now.minusDays(10).millis)
    }

    @Test
    fun `each candidate keeps the brand of its own product`() {
        val products = products(RENDER_GATE)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusDays(10)) }
        val brandsByProduct = products.associateWith { Token.generate<BRAND>() }

        val result = producer.produces(scored(products.associateWith { 0.2 }, brands = brandsByProduct)) as Passed

        assertThat(result.candidates.associate { it.productToken to it.brandToken }).isEqualTo(brandsByProduct)
    }

    @Test
    fun `products not ordered by this retailer on Faire within twelve months are dropped`() {
        val products = products(9)
        products.drop(3).forEach { order(it, OrderItem.State.DELIVERED, now.minusDays(10)) }
        order(products[0], OrderItem.State.DELIVERED, now.minusMonths(13))
        order(products[1], OrderItem.State.WAITING_ON_ORDER, now.minusDays(2))
        order(products[2], OrderItem.State.DELIVERED, now.minusDays(10), orderedBy = Token.generate())

        val result = producer.produces(scored(products.associateWith { 0.2 })) as Passed

        assertThat(result.productTokens).isEqualTo(products.drop(3).toSet())
    }

    @Test
    fun `products last ordered between six and twelve months ago are kept`() {
        val products = products(RENDER_GATE)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusMonths(8)) }

        val result = producer.produces(scored(products.associateWith { 0.2 })) as Passed

        assertThat(result.productTokens).isEqualTo(products.toSet())
    }

    @Test
    fun `a product ordered inside the exclusion window is dropped and counts against the gate`() {
        val products = products(RENDER_GATE)
        products.drop(1).forEach { order(it, OrderItem.State.DELIVERED, now.minusDays(10)) }
        order(products[0], OrderItem.State.DELIVERED, now.minusDays(2))

        val result = producer.produces(scored(products.associateWith { 0.2 }))

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
    }

    @Test
    fun `a pending reorder inside the exclusion window drops the product even if the last completed order is older`() {
        val products = products(8)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusDays(10)) }
        order(products[0], OrderItem.State.WAITING_ON_ORDER, now.minusHours(29))

        val result = producer.produces(scored(products.associateWith { 0.2 })) as Passed

        assertThat(result.productTokens).isEqualTo(products.drop(1).toSet())
    }

    @Test
    fun `orders within the last seven days are dropped and older orders are kept`() {
        val products = products(8)
        products.drop(2).forEach { order(it, OrderItem.State.DELIVERED, now.minusDays(10)) }
        order(products[0], OrderItem.State.DELIVERED, now.minusDays(5))
        order(products[1], OrderItem.State.DELIVERED, now.minusDays(8))

        val result = producer.produces(scored(products.associateWith { 0.2 })) as Passed

        assertThat(result.productTokens).doesNotContain(products[0]).contains(products[1])
    }

    @Test
    fun `the exclusion window follows the configured hours`() {
        val products = products(RENDER_GATE)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusDays(3)) }

        val defaultWindow = producer.produces(scored(products.associateWith { 0.2 }))
        val shortWindow = producer.produces(
            scored(
                products.associateWith { 0.2 },
                thresholds = CriticalRestocksThresholds(recentOrderExclusionHours = 24),
            ),
        ) as Passed

        assertThat(defaultWindow).isEqualTo(Suppressed(BELOW_GATE))
        assertThat(shortWindow.productTokens).isEqualTo(products.toSet())
    }

    @Test
    fun `uncapped requests skip the gate`() {
        val products = products(RENDER_GATE - 1)
        for (product in products) { order(product, OrderItem.State.DELIVERED, now.minusDays(10)) }

        val result = producer.produces(
            scored(products.associateWith { 0.2 }, request = request.copy(uncapped = true)),
        ) as Passed

        assertThat(result.productTokens).isEqualTo(products.toSet())
    }

    private fun products(count: Int): List<Token<PRODUCT>> =
        List(count) { testSetupHelper.createProductForBrand(brandToken).token }

    private fun order(
        productToken: Token<PRODUCT>,
        state: OrderItem.State,
        createdAt: DateTime,
        orderedBy: Token<RETAILER> = retailerToken,
    ) {
        val option = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)
        testSetupHelper.createOrderItemEvent(
            retailerToken = orderedBy,
            productToken = productToken,
            productOptionToken = option.token,
            brandToken = brandToken,
            now = createdAt,
            state = state,
        )
    }

    private fun scored(
        scores: Map<Token<PRODUCT>, Double>,
        request: CriticalRestocksRequest = this.request,
        thresholds: CriticalRestocksThresholds = CriticalRestocksThresholds(),
        brands: Map<Token<PRODUCT>, Token<BRAND>> = scores.mapValues { Token.generate<BRAND>() },
    ): Result<CriticalRestocksDueScoreGateResult> = Result.success(
        CriticalRestocksDueScoreGateResult.Passed(
            request = request,
            thresholds = thresholds,
            computedAt = now.minusHours(6),
            candidateScores = scores,
            candidateBrands = brands,
        ),
    )
}
