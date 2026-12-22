package com.faire.carts

import com.faire.brand.promos.FaireFundedPromo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartPromoDescriptionsWithCartPromoImprovementsTest :
    CartPromoDescriptionsUnitTest(enableCartPromoImprovements = true)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartPromoDescriptionsWithoutCartPromoImprovementsTest :
    CartPromoDescriptionsUnitTest(enableCartPromoImprovements = false)

@TagProductArea(ProductArea.CART)
internal abstract class CartPromoDescriptionsUnitTest(
    private val enableCartPromoImprovements: Boolean,
) {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var subject: CartPromoDescriptions

    private val promoCollection = promoCollection(
        promoBps(60_00, 10_00),
        promoBps(100_00, 20_00),
        promo(150_00, 30_00),
        promo(200_00, 30_00, freeShipping = true),
    )

    @BeforeEach
    fun setup() {
        conversionRateRetriever.configureRate(GBP, USD, 2.00)
    }

    @Test
    fun `cart amount matches promos with opening order discount`() {
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 30_00L,
            promoCollection = promoCollection,
            openingOrderDiscountBps = 10_00,
            // 100 USD - 30 GBP = 100 USD - 60 USD = 40 USD = 20 GBP
            expectedActionMessage = if (enableCartPromoImprovements) {
                "Add £20 for 30% off"
            } else {
                "£20 away from 30% off"
            },
            expectedEarnedMessage = "You got 20% off!", // 10% + 10% opening order discount
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 50_00L,
            promoCollection = promoCollection,
            openingOrderDiscountBps = 10_00,
            // 150 USD - 50 GBP = 150 USD - 100 USD = 50 USD = 25 GBP
            expectedActionMessage = if (enableCartPromoImprovements) {
                "Add £25 for 10% + £15 off"
            } else {
                "£25 away from 10% + £15 off"
            },
            expectedEarnedMessage = "You got 30% off!", // 20% + 10% opening order discount
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 75_00L,
            promoCollection = promoCollection,
            openingOrderDiscountBps = 10_00,
            // 200 USD - 75 GBP = 200 USD - 150 USD = 50 USD = 25 GBP
            expectedActionMessage = if (enableCartPromoImprovements) {
                "Add £25 for 10% + £15 off & free shipping"
            } else {
                "£25 away from 10% + £15 off & free shipping"
            },
            expectedEarnedMessage = "You got 10% + £15 off!",
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 100_00L,
            promoCollection = promoCollection,
            openingOrderDiscountBps = 10_00,
            expectedActionMessage = null,
            expectedEarnedMessage = "You got 10% + £15 off & free shipping!",
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 200_00L,
            promoCollection = promoCollection,
            openingOrderDiscountBps = 10_00,
            expectedActionMessage = null,
            expectedEarnedMessage = "You got 10% + £15 off & free shipping!",
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 75_00L,
            promoCollection = promoCollection,
            alreadyHasFreeShipping = true,
            openingOrderDiscountBps = 10_00,
            expectedActionMessage = if (enableCartPromoImprovements) {
                "Add £25 for 10% + £15 off"
            } else {
                "£25 away from 10% + £15 off"
            },
            expectedEarnedMessage = "You got 10% + £15 off!",
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 200_00L,
            promoCollection = promoCollection,
            alreadyHasFreeShipping = true,
            openingOrderDiscountBps = 10_00,
            expectedActionMessage = null,
            expectedEarnedMessage = "You got 10% + £15 off & free shipping!",
        )

        val freeShippingOnlyPromoCollection = promoCollection(
            BrandPromo(
                minimumCents = 100_00,
                minimumAmount = moneyOf(100_00, USD),
                freeShipping = true,
            ),
        )
        assertCartActionAndEarnedMessages(
            cartAmountMinorGbp = 75_00L,
            promoCollection = freeShippingOnlyPromoCollection,
            alreadyHasFreeShipping = true,
            openingOrderDiscountBps = 10_00,
            expectedActionMessage = null,
            expectedEarnedMessage = "You got 10% off & free shipping!",
        )
    }

    @Test
    fun `earned promo text drops free shipping copy when insider free shipping is deduped`() {
        val faireFundedPromo = FaireFundedPromo(percentBps = 10_00, promoType = OPENING_ORDER_DISCOUNT)

        val earnedWithFreeShipping = subject.getEarnedPromoText(
            cartAmount = moneyOf(200_00L, GBP),
            promoCollections = listOf(promoCollection),
            faireFundedPromo = faireFundedPromo,
        )
        assertThat(earnedWithFreeShipping).isEqualTo("You got 10% + £15 off & free shipping!")

        val earnedDeduped = subject.getEarnedPromoText(
            cartAmount = moneyOf(200_00L, GBP),
            promoCollections = listOf(promoCollection),
            faireFundedPromo = faireFundedPromo,
            hasInsiderFreeShipping = true,
        )
        assertThat(earnedDeduped).isEqualTo("You got 10% + £15 off!")
    }

    @Test
    fun `earned promo text with only free shipping becomes null when insider free shipping is deduped`() {
        val freeShippingOnlyPromoCollection = promoCollection(
            BrandPromo(
                minimumCents = 100_00,
                minimumAmount = moneyOf(100_00, USD),
                freeShipping = true,
            ),
        )

        val deduped = subject.getEarnedPromoText(
            cartAmount = moneyOf(200_00L, GBP),
            promoCollections = listOf(freeShippingOnlyPromoCollection),
            faireFundedPromo = null,
            hasInsiderFreeShipping = true,
        )
        assertThat(deduped).isNull()
    }

    @Test
    fun `insider free shipping dedup flag is a no-op for a discount-only earned promo`() {
        val discountOnlyPromoCollection = promoCollection(promoBps(60_00, 10_00))

        val withoutFlag = subject.getEarnedPromoText(
            cartAmount = moneyOf(100_00L, GBP),
            promoCollections = listOf(discountOnlyPromoCollection),
            faireFundedPromo = null,
        )
        val withFlag = subject.getEarnedPromoText(
            cartAmount = moneyOf(100_00L, GBP),
            promoCollections = listOf(discountOnlyPromoCollection),
            faireFundedPromo = null,
            hasInsiderFreeShipping = true,
        )

        assertThat(withoutFlag).isEqualTo("You got 10% off!")
        assertThat(withFlag).isEqualTo(withoutFlag)
    }

    private fun assertCartActionAndEarnedMessages(
        cartAmountMinorGbp: Long,
        promoCollection: BrandPromoCollection = BrandPromoCollection(),
        alreadyHasFreeShipping: Boolean = false,
        expectedActionMessage: String? = null,
        expectedEarnedMessage: String? = null,
        openingOrderDiscountBps: Long? = null,
    ) {
        val faireFundedPromo = if (openingOrderDiscountBps != null) {
            FaireFundedPromo(
                percentBps = openingOrderDiscountBps,
                promoType = OPENING_ORDER_DISCOUNT,
            )
        } else {
            null
        }
        val actionPromoOrMinimumText = subject.getActionablePromoText(
            cartAmount = moneyOf(cartAmountMinorGbp, GBP),
            promoCollection = promoCollection,
            alreadyHasFreeShipping = alreadyHasFreeShipping,
            faireFundedPromo = faireFundedPromo,
            shouldUpdateActionablePromoCopy = enableCartPromoImprovements,
        )
        assertThat(actionPromoOrMinimumText).isEqualTo(expectedActionMessage)

        val earnedPromoOrMinimum = subject.getEarnedPromoText(
            cartAmount = moneyOf(cartAmountMinorGbp, GBP),
            promoCollections = listOf(promoCollection),
            faireFundedPromo = faireFundedPromo,
        )
        assertThat(earnedPromoOrMinimum).isEqualTo(expectedEarnedMessage)
    }

    private fun promoCollection(vararg promos: BrandPromo): BrandPromoCollection {
        return BrandPromoCollection(
            promos = promos.asList(),
        )
    }

    private fun promo(minimumMinor: Long, discountMinor: Long, freeShipping: Boolean? = null): BrandPromo {
        return BrandPromo(
            minimumCents = minimumMinor,
            minimumAmount = moneyOf(minimumMinor, USD),
            discountCents = discountMinor,
            discountAmount = moneyOf(discountMinor, USD),
            freeShipping = freeShipping,
        )
    }

    private fun promoBps(minimumMinor: Long, discountBps: Long, freeShipping: Boolean? = null): BrandPromo {
        return BrandPromo(
            minimumCents = minimumMinor,
            minimumAmount = moneyOf(minimumMinor, USD),
            discountBps = discountBps,
            freeShipping = freeShipping,
        )
    }
}
