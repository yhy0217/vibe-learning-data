package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PersistedBrandCartDetailsProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: PersistedBrandCartDetailsProducer

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `returns persisted brand cart details keyed by brand cart token`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = listOf(brandToken))
        val brandCartToken = paginatedBrandCartsData.brandCarts.single().brandCart?.token?.toToken<BRAND_CART>()!!
        val now = clock.currentDateTime()

        val details = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = true,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = false,
            earliestPromoEndAt = now.plusDays(2),
            latestPromoEndAt = now.plusDays(5),
            latestPromoStartAt = now.minusDays(1),
            lastComputedAt = now,
        )
        transactor.callPrimary { session ->
            dbBrandCartDetailsFactory.create(session, details)
        }

        val result = producer.produces(
            paginatedBrandCartsData = paginatedBrandCartsData,
        )

        assertThat(result).containsOnlyKeys(brandCartToken)
        assertThat(result[brandCartToken]).isEqualTo(details)
    }

    @Test
    fun `returns empty map when no brand carts provided`() {
        val result = producer.produces(PaginatedBrandCartsDataFixture.create(brandTokens = listOf()))

        assertThat(result).isEmpty()
    }
}
