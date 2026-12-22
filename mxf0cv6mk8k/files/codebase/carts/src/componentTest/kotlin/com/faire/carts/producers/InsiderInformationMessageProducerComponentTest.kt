package com.faire.carts.producers

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.carts.BrandCartV2Fixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.InsiderInformationMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position.DEFAULT
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.shipments.cost.ShippingCostExplainer
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InsiderInformationMessageProducerComponentTest {

    private val moneyChanger = mockk<MoneyChanger>()
    private val shippingCostExplainer = ShippingCostExplainer()
    private val actionScopedShippingCostExplainer = mockk<ActionScoped<ShippingCostExplainer>>()
    private val insiderInformationMessageGenerator = mockk<InsiderInformationMessageGenerator>()

    private val producer = InsiderInformationMessageProducer(
        moneyChanger = moneyChanger,
        shippingCostExplainerProvider = actionScopedShippingCostExplainer,
        insiderInformationMessageGenerator = insiderInformationMessageGenerator,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailer = CartRetailerFixture.create()
    private val brandCartV2 = BrandCartV2Fixture.create(brandToken = brandToken)
    private val cartBrands = mapOf(brandToken to CartBrandFixture.create(token = brandToken))
    private val applicableBenefitsByBrand = mapOf(
        brandToken to ApplicableMembershipBenefitsFixture.create(),
    )
    private val upsellMessage = InformationMessage(
        type = INSIDER_UPSELL,
        position = DEFAULT,
    )

    @BeforeEach
    fun setUp() {
        every { actionScopedShippingCostExplainer.get() } returns shippingCostExplainer
        every { insiderInformationMessageGenerator.getInsiderStatusBadges(any(), any()) } returns mapOf()
    }

    @Test
    fun `when brand has non-insider guaranteed free shipping, insider upsell banner is hidden`() {
        shippingCostExplainer.addFreeShippingExplanation(
            brandToken = brandToken,
            freeShippingThreshold = moneyOf(0L, CurrencyUnit.USD),
            shipmentTotal = moneyOf(100_00L, CurrencyUnit.USD),
        )

        every {
            insiderInformationMessageGenerator.buildCartInformationMessages(
                retailer = any(),
                brandToCartTotal = any(),
                applicableInsiderBenefits = any(),
                freeShippingStatusesByBrand = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
                faireSourceBrandTokens = any(),
            )
        } answers {
            val capturedBenefits = thirdArg<Map<Token<BRAND>, ApplicableMembershipBenefits>>()
            if (capturedBenefits.containsKey(brandToken)) {
                mapOf(brandToken to listOf(upsellMessage))
            } else {
                mapOf()
            }
        }

        val result = producer.produces(
            brandCartsV2 = listOf(brandCartV2),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = false,
            insiderFreeShippingReasons = mapOf(),
            ddpAdjustedBenefitsByBrand = applicableBenefitsByBrand,
        )

        val messaging = result.getValue(brandToken)
        assertThat(messaging.belowCheckInsiderInformationMessage).isNull()
        assertThat(messaging.insiderBenefits).isNull()
    }

    @Test
    fun `when brand has insider free shipping, insider upsell banner is shown`() {
        shippingCostExplainer.addFreeShippingExplanation(
            brandToken = brandToken,
            freeShippingThreshold = moneyOf(0L, CurrencyUnit.USD),
            shipmentTotal = moneyOf(100_00L, CurrencyUnit.USD),
        )

        every {
            insiderInformationMessageGenerator.buildCartInformationMessages(
                retailer = any(),
                brandToCartTotal = any(),
                applicableInsiderBenefits = any(),
                freeShippingStatusesByBrand = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
                faireSourceBrandTokens = any(),
            )
        } answers {
            val capturedBenefits = thirdArg<Map<Token<BRAND>, ApplicableMembershipBenefits>>()
            if (capturedBenefits.containsKey(brandToken)) {
                mapOf(brandToken to listOf(upsellMessage))
            } else {
                mapOf()
            }
        }

        val result = producer.produces(
            brandCartsV2 = listOf(brandCartV2),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = false,
            insiderFreeShippingReasons = mapOf(brandToken to FreeShippingReason.SELECT_FREE_SHIPPING),
            ddpAdjustedBenefitsByBrand = applicableBenefitsByBrand,
        )

        val messaging = result.getValue(brandToken)
        assertThat(messaging.belowCheckInsiderInformationMessage).isEqualTo(upsellMessage)
        assertThat(messaging.insiderBenefits).isNotNull()
    }

    @Test
    fun `when brand has no guaranteed free shipping, insider upsell banner is shown`() {
        // shippingCostExplainer has no entries — brand is NOT in brandsWithGuaranteedFreeShipping
        every {
            insiderInformationMessageGenerator.buildCartInformationMessages(
                retailer = any(),
                brandToCartTotal = any(),
                applicableInsiderBenefits = any(),
                freeShippingStatusesByBrand = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
                faireSourceBrandTokens = any(),
            )
        } answers {
            val capturedBenefits = thirdArg<Map<Token<BRAND>, ApplicableMembershipBenefits>>()
            if (capturedBenefits.containsKey(brandToken)) {
                mapOf(brandToken to listOf(upsellMessage))
            } else {
                mapOf()
            }
        }

        val result = producer.produces(
            brandCartsV2 = listOf(brandCartV2),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = false,
            insiderFreeShippingReasons = mapOf(),
            ddpAdjustedBenefitsByBrand = applicableBenefitsByBrand,
        )

        // brand has no guaranteed free shipping so !hasGuaranteedFreeShipping=true, include regardless
        val messaging = result.getValue(brandToken)
        assertThat(messaging.belowCheckInsiderInformationMessage).isEqualTo(upsellMessage)
        assertThat(messaging.insiderBenefits).isNotNull()
    }

    @Test
    fun `when isEligibleForInsiderTracking is true, brand with non-insider free shipping has insiderBenefits null`() {
        shippingCostExplainer.addFreeShippingExplanation(
            brandToken = brandToken,
            freeShippingThreshold = moneyOf(0L, CurrencyUnit.USD),
            shipmentTotal = moneyOf(100_00L, CurrencyUnit.USD),
        )

        every {
            insiderInformationMessageGenerator.buildCartRedesignMessages(
                retailer = any(),
                applicableInsiderBenefits = any(),
                brandToItemTotal = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
            )
        } returns mapOf()

        val result = producer.produces(
            brandCartsV2 = listOf(brandCartV2),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = true,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = false,
            insiderFreeShippingReasons = mapOf(),
            ddpAdjustedBenefitsByBrand = applicableBenefitsByBrand,
        )

        // brand excluded from applicableBrands because it has non-insider guaranteed free shipping
        val messaging = result.getValue(brandToken)
        assertThat(messaging.belowCheckInsiderInformationMessage).isNull()
        assertThat(messaging.insiderBenefits).isNull()
    }

    @Test
    fun `when ddp-adjusted benefits have no free shipping, upsell banner is suppressed`() {
        // Simulates a brand with no insider free shipping left in the benefits this producer receives.
        val ddpAdjustedBenefitsByBrand = mapOf(brandToken to ApplicableMembershipBenefitsFixture.create(benefits = listOf()))

        every {
            insiderInformationMessageGenerator.buildCartInformationMessages(
                retailer = any(),
                brandToCartTotal = any(),
                applicableInsiderBenefits = any(),
                freeShippingStatusesByBrand = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
                faireSourceBrandTokens = any(),
            )
        } answers {
            val capturedBenefits = thirdArg<Map<Token<BRAND>, ApplicableMembershipBenefits>>()
            val stillHasFreeShipping = capturedBenefits[brandToken]?.benefits?.contains(INSIDER_FREE_SHIPPING) == true
            if (stillHasFreeShipping) mapOf(brandToken to listOf(upsellMessage)) else mapOf()
        }

        val result = producer.produces(
            brandCartsV2 = listOf(brandCartV2),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = false,
            insiderFreeShippingReasons = mapOf(),
            ddpAdjustedBenefitsByBrand = ddpAdjustedBenefitsByBrand,
        )

        val messaging = result.getValue(brandToken)
        assertThat(messaging.belowCheckInsiderInformationMessage).isNull()
    }

    @Test
    fun `Faire Source brand cart for a Faire Source eligible retailer shows the Faire Source upsell message`() {
        val faireSourceUpsellMessage = upsellMessage.copy(text = "Faire Source upsell")
        every {
            insiderInformationMessageGenerator.buildCartInformationMessages(
                retailer = any(),
                brandToCartTotal = any(),
                applicableInsiderBenefits = any(),
                freeShippingStatusesByBrand = any(),
                hasInsiderWaivedThresholdOffer = any(),
                brandsWithStaticInsiderThreshold = any(),
                faireSourceBrandTokens = setOf(brandToken),
            )
        } returns mapOf(brandToken to listOf(faireSourceUpsellMessage))

        val result = producer.produces(
            brandCartsV2 = listOf(
                BrandCartV2Fixture.create(
                    brandToken = brandToken,
                    fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                ),
            ),
            retailer = retailer,
            cartBrands = cartBrands,
            brandPromoCollectionsByBrandToken = mapOf(),
            freeShippingStatusesByBrand = mapOf(),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
            isFaireSourceEligibleRetailer = true,
            insiderFreeShippingReasons = mapOf(),
            ddpAdjustedBenefitsByBrand = applicableBenefitsByBrand,
        )

        with(result.getValue(brandToken).belowCheckInsiderInformationMessage!!) {
            assertThat(text).isEqualTo("Faire Source upsell")
            assertThat(type).isEqualTo(INSIDER_UPSELL)
        }
    }
}
