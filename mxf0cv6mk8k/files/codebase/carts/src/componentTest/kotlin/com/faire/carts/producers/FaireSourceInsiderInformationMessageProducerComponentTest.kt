package com.faire.carts.producers

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.carts.v2.InsiderInformationMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason as ServiceFreeShippingReason

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceInsiderInformationMessageProducerComponentTest {
    private val insiderInformationMessageGenerator = mockk<InsiderInformationMessageGenerator>()
    private val freeShippingChecker = mockk<FreeShippingChecker>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val faireFundedGuaranteedShippingEligibilityChecker =
        mockk<FaireFundedGuaranteedShippingEligibilityChecker>()
    private val freeShippingService = mockk<FreeShippingService>()

    private val producer = FaireSourceInsiderInformationMessageProducer(
        insiderInformationMessageGenerator = insiderInformationMessageGenerator,
        freeShippingChecker = freeShippingChecker,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
        freeShippingService = freeShippingService,
    )

    private val retailer = CartRetailerFixture.create()
    private val retailerProto = Retailer(token = "r_test", country = "USA")
    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()
    private val faireSourceMinimumUsd = moneyOf(50_00L, CurrencyUnit.USD)
    private val upsellMessage = InformationMessage(
        text = "Join Insider",
        label = "Insider benefits",
        type = INSIDER_UPSELL,
    )

    @BeforeEach
    fun setUp() {
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns faireSourceMinimumUsd
        every {
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(retailer.token)
        } returns false
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf()
    }

    @Test
    fun `returns empty messaging when brands map is empty`() {
        val result = produce(brands = mapOf(), ddpAdjustedBenefitsByBrand = mapOf(), brandStats = mapOf())

        assertThat(result.insiderInformationMessage).isNull()
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `returns empty messaging for flat-rate Faire funded guaranteed shipping retailer`() {
        every {
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(retailer.token)
        } returns true

        val result = produce(
            brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1)),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to ApplicableMembershipBenefitsFixture.create()),
            brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1)),
        )

        assertThat(result.insiderInformationMessage).isNull()
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `returns empty messaging when a selected brand is missing from applicableBenefitsByBrand`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        val result = produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits), // brand2 missing
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(result.insiderInformationMessage).isNull()
        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `delegates to generator and returns its message plus derived label`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns mapOf(brandToken1 to false)
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } returns upsellMessage

        val result = produce(
            brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1)),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits),
            brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(75_00L, "USD"))),
        )

        assertThat(result.insiderInformationMessage).isEqualTo(upsellMessage)
        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Insider benefits", hasWaivedThreshold = null))
    }

    @Test
    fun `suppresses insiderInformationMessage for active insider but keeps label`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns mapOf(brandToken1 to false)
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } returns upsellMessage

        val result = produce(
            brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1)),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits),
            brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1)),
            isEligibleForInsiderTracking = true,
        )

        assertThat(result.insiderInformationMessage).isNull()
        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Insider benefits", hasWaivedThreshold = null))
    }

    @Test
    fun `suppresses upsell for non-member when dedup on and all brands already have non-insider free shipping`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns
            mapOf(brandToken1 to false, brandToken2 to false)
        stubGeneratorReturnsUpsell()
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
            brandToken2 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
        )

        val result = produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits, brandToken2 to benefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(result.insiderInformationMessage).isNull()
        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Insider benefits", hasWaivedThreshold = null))
    }

    @Test
    fun `keeps upsell for non-member when dedup on but a brand has insider free shipping`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns
            mapOf(brandToken1 to false, brandToken2 to false)
        stubGeneratorReturnsUpsell()
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
            brandToken2 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
        )

        val result = produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits, brandToken2 to benefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(result.insiderInformationMessage).isEqualTo(upsellMessage)
    }

    @Test
    fun `keeps upsell for non-member when dedup on but a brand has no free shipping`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns
            mapOf(brandToken1 to false, brandToken2 to false)
        stubGeneratorReturnsUpsell()
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
            brandToken2 to null,
        )

        val result = produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits, brandToken2 to benefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(result.insiderInformationMessage).isEqualTo(upsellMessage)
    }

    @Test
    fun `aggregates itemTotal from all brandStats`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns
            mapOf(brandToken1 to false, brandToken2 to false)

        var capturedTotal: FaireMoney? = null
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } answers {
            capturedTotal = invocation.args[3] as FaireMoney
            upsellMessage
        }

        produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits, brandToken2 to benefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(30_00L, "USD")),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = moneyOf(45_00L, "USD")),
            ),
        )

        assertThat(capturedTotal).isEqualTo(moneyOf(75_00L, "USD"))
    }

    @Test
    fun `forwards FD per-brand status to generator`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        val fdMap = mapOf(brandToken1 to true, brandToken2 to false)
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns fdMap

        var capturedFd: Map<Token<BRAND>, Boolean>? = null
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } answers {
            capturedFd = invocation.args[2] as Map<Token<BRAND>, Boolean>
            upsellMessage
        }

        produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits, brandToken2 to benefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(capturedFd).isEqualTo(fdMap)
    }

    @Test
    fun `forwards hasInsiderWaivedThresholdOffer to generator`() {
        val benefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns mapOf(brandToken1 to false)
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = true,
            )
        } returns upsellMessage

        val result = produce(
            brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1)),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to benefits),
            brandStats = mapOf(brandToken1 to BrandStatsFixture.create(brandToken = brandToken1)),
            hasInsiderWaivedThresholdOffer = true,
        )

        assertThat(result.insiderInformationMessage).isEqualTo(upsellMessage)
        verify {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = true,
            )
        }
    }

    @Test
    fun `forwards ddp-adjusted benefits to the generator unchanged`() {
        // DdpAdjustedApplicableBenefitsByBrandProducer is responsible for stripping DDP-whitelisted
        // brands' insider duties benefits; this producer only forwards its output.
        val strippedBenefits = ApplicableMembershipBenefitsFixture.create(benefits = listOf())
        val fullBenefits = ApplicableMembershipBenefitsFixture.create()
        every { freeShippingChecker.hasFaireDirectFreeShippingForBrands(any(), any()) } returns
            mapOf(brandToken1 to false, brandToken2 to false)

        var capturedBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>? = null
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } answers {
            capturedBenefits = invocation.args[1] as Map<Token<BRAND>, ApplicableMembershipBenefits>
            upsellMessage
        }

        produce(
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken2 to CartBrandFixture.create(token = brandToken2),
            ),
            ddpAdjustedBenefitsByBrand = mapOf(brandToken1 to strippedBenefits, brandToken2 to fullBenefits),
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
                brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(capturedBenefits?.getValue(brandToken1)?.benefits).doesNotContain(INSIDER_FREE_SHIPPING)
        assertThat(capturedBenefits?.getValue(brandToken2)?.benefits).contains(INSIDER_FREE_SHIPPING)
    }

    private fun stubGeneratorReturnsUpsell() {
        every {
            insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
                retailer = any(),
                applicableBenefitsByBrand = any(),
                brandDirectFreeShipping = any(),
                aggregateTotal = any(),
                faireSourceMinimumOrderAmount = any(),
                currencyUnit = any(),
                hasInsiderWaivedThresholdOffer = any(),
            )
        } returns upsellMessage
    }

    private fun produce(
        brands: Map<Token<BRAND>, CartBrand>,
        ddpAdjustedBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        hasInsiderWaivedThresholdOffer: Boolean = false,
        isEligibleForInsiderTracking: Boolean = false,
    ): FaireSourceInsiderMessaging {
        return producer.produce(
            cartRetailer = retailer,
            retailer = retailerProto,
            brands = brands,
            brandStats = brandStats,
            currencyUnit = CurrencyUnit.USD,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            isEligibleForInsiderTracking = isEligibleForInsiderTracking,
            ddpAdjustedBenefitsByBrand = ddpAdjustedBenefitsByBrand,
        )
    }
}
