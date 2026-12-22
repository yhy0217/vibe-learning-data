package com.faire.carts.producers

import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartPromoDescriptionProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: BrandCartPromoDescriptionProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cartRetailerLoader: CartRetailerLoader

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var cartRetailer: CartRetailer

    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        cartRetailer = cartRetailerLoader.loadCartRetailer(retailerUserTester.retailerToken)
    }

    @Test
    fun `returns up to promo description for tiered discount with minimum amount`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off")
        }
    }

    @Test
    fun `returns promo description without up to when no minimum amount`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "10% off")
        }
    }

    @Test
    fun `returns empty map when brand has no promo collections`() {
        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `handles multiple brands with mixed promo availability`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 15_00L,
            minimumAmount = moneyOf(200_00L, "USD"),
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1, brandToken2),
                brandPromoCollectionsByBrandToken = mapOf(
                    brandToken1 to listOf(promoCollection),
                ),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 15% off")
            assertThat(result).doesNotContainKey(brandToken2)
        }
    }

    @Test
    fun `includes free shipping in description when promo has free shipping`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
            freeShipping = true,
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off & free shipping")
        }
    }

    @Test
    fun `includes free shipping in description even with insider benefits`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
            freeShipping = true,
        )

        val insiderBenefits = ApplicableMembershipBenefits(
            benefits = listOf(
                ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING,
            ),
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(brandToken1 to insiderBenefits),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off & free shipping")
        }
    }

    @Test
    fun `strips brand promo free shipping when insider wins free shipping dedup`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
            freeShipping = true,
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(brandToken1 to FreeShippingReason.SELECT_FREE_SHIPPING),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off")
        }
    }

    @Test
    fun `keeps brand promo free shipping when insider does not win dedup`() {
        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
            freeShipping = true,
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off & free shipping")
        }
    }

    @Test
    fun `returns empty map when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, false)

        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `returns promo descriptions when filter setting is disabled and promo setting is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val promoCollection = createPromoCollection(
            brandToken = brandToken1,
            discountBps = 10_00L,
            minimumAmount = moneyOf(100_00L, "USD"),
        )

        retailerUserTester.inSession {
            val result = producer.produces(
                brandTokens = setOf(brandToken1),
                brandPromoCollectionsByBrandToken = mapOf(brandToken1 to listOf(promoCollection)),
                insiderBenefitsByBrandToken = mapOf(),
                brandPromoDescriptionsRetailer = cartRetailer.toBrandPromoDescriptionsRetailer(),
                freeShippingReasonsByBrandToken = mapOf(),
                sessionData = sessionDataProvider.getOrThrow(),
            )

            assertThat(result).containsEntry(brandToken1, "Up to 10% off")
        }
    }

    private fun createPromoCollection(
        brandToken: Token<BRAND>,
        discountBps: Long,
        minimumAmount: FaireMoney? = null,
        freeShipping: Boolean = false,
    ): BrandPromoCollection {
        return BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            brandToken = brandToken.id,
            type = TIERED,
            program = BRAND_PROMOTION,
            state = ACTIVE,
            code = "PROMO",
            retailerAudience = ALL_RETAILERS,
            promos = listOf(
                BrandPromo(
                    token = Token.generate<BRAND_PROMO>().id,
                    brandToken = brandToken.id,
                    discountBps = discountBps,
                    minimumCents = minimumAmount?.amountCents,
                    minimumAmount = minimumAmount,
                    freeShipping = freeShipping,
                    type = TIERED,
                    program = BRAND_PROMOTION,
                    shipAvailability = ALL_PRODUCTS,
                    audience = ALL_RETAILERS,
                ),
            ),
        )
    }
}
