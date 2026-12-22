package com.faire.carts.producers

import com.faire.brand.promos.AbandonedCartExpiryProvider
import com.faire.carts.BrandCartDetails
import com.faire.carts.BrandCartFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Program.ABANDONED_CART_AUTOMATION
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILERS
import com.faire.proto.data.BrandPromoCollection.Type.PRODUCT
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.CartItem
import com.faire.proto.data.ItemPromoPrice
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ComputedBrandCartDetailsProducerTest {
    private val abandonedCartExpiryProvider = mockk<AbandonedCartExpiryProvider>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
            bind<AbandonedCartExpiryProvider>().toInstance(abandonedCartExpiryProvider)
        }
    }

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var producer: ComputedBrandCartDetailsProducer

    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()
    private val cartRetailer = CartRetailerFixture.create()

    @Test
    fun `containsSale is false when brand has no promos and no item level sales`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create()

        val result = produce(validatedGetCartRequest = validatedGetCartRequest)

        assertThat(result.getValue(brandCartToken)).isEqualTo(
            BrandCartDetails(
                brandCartToken = brandCartToken,
                cartToken = validatedGetCartRequest.cartToken,
                brandToken = brandToken,
                containsSale = false,
                lastComputedAt = clock.currentDateTime(),
            ),
        )
    }

    @Test
    fun `containsSale is true when brand has a catalog promo collection`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create()

        val result = produce(
            validatedGetCartRequest = validatedGetCartRequest,
            brandCatalogPromoCollectionsByBrandToken = mapOf(
                brandToken to listOf(BrandPromoCollection()),
            ),
        )

        assertThat(result.getValue(brandCartToken).containsSale).isTrue()
    }

    @Test
    fun `computes tiered promo bounds across multiple shopwide promos`() {
        val now = clock.currentDateTime()
        val promo1 = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(5).millis,
            endAt = now.plusDays(2).millis,
        )
        val promo2 = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = now.plusDays(10).millis,
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(promo1, promo2)),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isTrue()
        assertThat(result.hasOpenEndedPromo).isFalse()
        assertThat(result.earliestPromoEndAt).isEqualTo(now.plusDays(2))
        assertThat(result.latestPromoEndAt).isEqualTo(now.plusDays(10))
        assertThat(result.latestPromoStartAt).isEqualTo(now.minusDays(1))
    }

    @Test
    fun `sets hasOpenEndedPromo for open-ended tiered promo`() {
        val now = clock.currentDateTime()
        val openEndedPromo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = SPECIFIC_RETAILERS,
            startAt = now.minusDays(2).millis,
            endAt = null,
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(openEndedPromo)),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isTrue()
        assertThat(result.hasOpenEndedPromo).isTrue()
        assertThat(result.earliestPromoEndAt).isNull()
        assertThat(result.latestPromoEndAt).isNull()
        assertThat(result.latestPromoStartAt).isEqualTo(now.minusDays(2))
    }

    @Test
    fun `keeps open-ended non-abandoned-cart tiered promos active and ignores non-tiered promos`() {
        val now = clock.currentDateTime()
        val existingRetailersTiered = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = EXISTING_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = null,
        )
        val openEndedFdr = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = FAIRE_DIRECT_REWARDS,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = null,
        )
        val openEndedProduct = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = PRODUCT,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = null,
        )

        val existingResult = produce(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(existingRetailersTiered)),
        ).getValue(brandCartToken)
        assertThat(existingResult.hasActiveTieredPromo).isTrue()
        assertThat(existingResult.hasOpenEndedPromo).isTrue()

        val fdrResult = produce(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(openEndedFdr)),
        ).getValue(brandCartToken)
        assertThat(fdrResult.hasActiveTieredPromo).isTrue()
        assertThat(fdrResult.hasOpenEndedPromo).isTrue()

        val productResult = produce(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(openEndedProduct)),
        ).getValue(brandCartToken)
        assertThat(productResult.containsSale).isTrue()
        assertThat(productResult.hasActiveTieredPromo).isFalse()
        assertThat(productResult.hasOpenEndedPromo).isFalse()
    }

    @Test
    fun `keeps containsSale true for event promo without populating tiered promo timing fields`() {
        val now = clock.currentDateTime()
        val eventPromo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            promotionalEventType = PromotionalEventType.entries.last(),
            startAt = now.minusDays(1).millis,
            endAt = now.plusDays(3).millis,
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(eventPromo)),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isFalse()
        assertThat(result.hasOpenEndedPromo).isFalse()
        assertThat(result.earliestPromoEndAt).isNull()
        assertThat(result.latestPromoEndAt).isNull()
        assertThat(result.latestPromoStartAt).isNull()
    }

    @Test
    fun `keeps containsSale true for item-level sale without populating tiered promo timing fields`() {
        val itemLevelSaleCart = BrandCartFixture.create(
            token = brandCartToken,
            brandToken = brandToken,
            items = listOf(
                CartItem(
                    totalPromoPrice = ItemPromoPrice(
                        discountAmount = moneyOf(5_00L, "USD"),
                    ),
                ),
            ),
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(itemLevelSaleCart),
            brandCatalogPromoCollectionsByBrandToken = mapOf(),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isFalse()
        assertThat(result.hasOpenEndedPromo).isFalse()
        assertThat(result.earliestPromoEndAt).isNull()
        assertThat(result.latestPromoEndAt).isNull()
        assertThat(result.latestPromoStartAt).isNull()
    }

    @Test
    fun `scopes promo expiry bounds to tiered promos when non-tiered sales also exist`() {
        val now = clock.currentDateTime()
        val tieredPromo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(2).millis,
            endAt = now.plusDays(2).millis,
        )
        val laterEventPromo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            promotionalEventType = PromotionalEventType.entries.last(),
            startAt = now.minusDays(1).millis,
            endAt = now.plusDays(14).millis,
        )
        val itemLevelSaleCart = BrandCartFixture.create(
            token = brandCartToken,
            brandToken = brandToken,
            items = listOf(
                CartItem(
                    totalPromoPrice = ItemPromoPrice(
                        discountAmount = moneyOf(5_00L, "USD"),
                    ),
                ),
            ),
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(itemLevelSaleCart),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(tieredPromo, laterEventPromo)),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isTrue()
        assertThat(result.hasOpenEndedPromo).isFalse()
        assertThat(result.earliestPromoEndAt).isEqualTo(now.plusDays(2))
        assertThat(result.latestPromoEndAt).isEqualTo(now.plusDays(2))
        assertThat(result.latestPromoStartAt).isEqualTo(now.minusDays(2))
    }

    @Test
    fun `resolves per-retailer expiry for abandoned cart promo`() {
        val now = clock.currentDateTime()
        val collectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
        val perRetailerExpiry = now.plusDays(4)
        every { abandonedCartExpiryProvider.getExpiry(cartRetailer.token, collectionToken) } returns perRetailerExpiry

        val abandonedCartPromo = BrandPromoCollection(
            token = collectionToken.id,
            type = TIERED,
            program = ABANDONED_CART_AUTOMATION,
            retailerAudience = SPECIFIC_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = null,
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(abandonedCartPromo)),
        ).getValue(brandCartToken)

        assertThat(result.containsSale).isTrue()
        assertThat(result.hasActiveTieredPromo).isTrue()
        assertThat(result.hasOpenEndedPromo).isFalse()
        assertThat(result.earliestPromoEndAt).isEqualTo(perRetailerExpiry.withMillisOfSecond(0))
        assertThat(result.latestPromoEndAt).isEqualTo(perRetailerExpiry.withMillisOfSecond(0))
        assertThat(result.latestPromoStartAt).isEqualTo(now.minusDays(1).withMillisOfSecond(0))
    }

    @Test
    fun `excludes future-scheduled promos and unresolved display expiries`() {
        val now = clock.currentDateTime()
        val futurePromo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.plusDays(1).millis,
            endAt = now.plusDays(5).millis,
        )
        val unresolvedCollectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
        every { abandonedCartExpiryProvider.getExpiry(cartRetailer.token, unresolvedCollectionToken) } returns null
        val unresolvedPromo = BrandPromoCollection(
            token = unresolvedCollectionToken.id,
            type = TIERED,
            program = ABANDONED_CART_AUTOMATION,
            retailerAudience = SPECIFIC_RETAILERS,
            startAt = now.minusDays(1).millis,
            endAt = null,
        )

        val futureResult = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(futurePromo)),
        ).getValue(brandCartToken)

        assertThat(futureResult.containsSale).isFalse()
        assertThat(futureResult.hasActiveTieredPromo).isFalse()
        assertThat(futureResult.hasOpenEndedPromo).isFalse()
        assertThat(futureResult.earliestPromoEndAt).isNull()
        assertThat(futureResult.latestPromoEndAt).isNull()
        assertThat(futureResult.latestPromoStartAt).isNull()

        val unresolvedResult = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(unresolvedPromo)),
        ).getValue(brandCartToken)

        assertThat(unresolvedResult.hasActiveTieredPromo).isFalse()
        assertThat(unresolvedResult.hasOpenEndedPromo).isFalse()
        assertThat(unresolvedResult.earliestPromoEndAt).isNull()
        assertThat(unresolvedResult.latestPromoEndAt).isNull()
        assertThat(unresolvedResult.latestPromoStartAt).isNull()
    }

    @Test
    fun `truncates promo timestamps to whole seconds for TIMESTAMP(0) parity`() {
        val now = clock.currentDateTime().withMillisOfSecond(0)
        val promo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = TIERED,
            program = BRAND_PROMOTION,
            retailerAudience = ALL_RETAILERS,
            startAt = now.minusDays(1).withMillisOfSecond(789).millis,
            endAt = now.plusDays(3).withMillisOfSecond(456).millis,
        )

        val result = producer.produces(
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(),
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = mapOf(brandToken to listOf(promo)),
        ).getValue(brandCartToken)

        assertThat(result.earliestPromoEndAt).isEqualTo(now.plusDays(3))
        assertThat(result.latestPromoEndAt).isEqualTo(now.plusDays(3))
        assertThat(result.latestPromoStartAt).isEqualTo(now.minusDays(1))
    }

    private fun produce(
        validatedGetCartRequest: ValidatedGetCartRequest,
        brandCatalogPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
    ): Map<Token<BRAND_CART>, BrandCartDetails> {
        return producer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken, brandToken = brandToken)),
            brandCatalogPromoCollectionsByBrandToken = brandCatalogPromoCollectionsByBrandToken,
        )
    }
}
