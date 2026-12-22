package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.useragent.UserAgent
import com.faire.money.FakeMoneyChanger
import com.faire.product_promo_messages.BrandPromoFreeShippingSuppressionGate
import com.faire.product_promo_messages.ProductPageFreeShippingDecisions
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireFundedPromo.PromoType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Membership
import com.faire.proto.data.OperatingSystem
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.free_shipping.FirstOrderFreeShippingRule
import com.faire.retailers.free_shipping.InternationalFreeShippingChecker
import com.faire.retailers.free_shipping.InternationalFreeShippingChecker.InternationalFreeShippingCheckerRetailer
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.FreeShippingInputsLoader
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.PrefetchedFreeShippingInputs
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Named
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import com.faire.proto.data.FreeShippingReason as FreeShippingStatusReason

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class RetailerAssistantFreeShippingOffersResolverTest {
    private val insiderMembershipStateService = mockk<CoreInsiderMembershipStateService>()
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val freeShippingInputsLoader = mockk<FreeShippingInputsLoader>()
    private val internationalFreeShippingChecker = mockk<InternationalFreeShippingChecker>()
    private val firstOrderFreeShippingRule = mockk<FirstOrderFreeShippingRule>()
    private val brandLowestTierFreeShippingPromoFetcher = mockk<BrandLowestTierFreeShippingPromoFetcher>()
    private val freeShippingService = mockk<FreeShippingService>()
    private val moneyChanger = FakeMoneyChanger()
    private val settings = mockk<Settings>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val freeShippingDecisions = ProductPageFreeShippingDecisions(
        freeShippingService = freeShippingService,
        settings = settings,
        brandLowestTierFreeShippingPromoFetcher = brandLowestTierFreeShippingPromoFetcher,
    )

    private val resolver = RetailerAssistantFreeShippingOffersResolver(
        insiderMembershipStateService = insiderMembershipStateService,
        brandPromoDiscountMatcher = brandPromoDiscountMatcher,
        freeShippingInputsLoader = freeShippingInputsLoader,
        internationalFreeShippingChecker = internationalFreeShippingChecker,
        firstOrderFreeShippingRule = firstOrderFreeShippingRule,
        freeShippingDecisions = freeShippingDecisions,
        moneyChanger = moneyChanger,
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(
        token = retailerToken.id,
        country = "USA",
        currency = "USD",
        createdAt = 0L,
        activeCartToken = "c_cart",
    )
    private val internationalRetailer = retailer.copy(country = "GBR")
    private val activeInsiderRetailer = retailer.copy(
        memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
    )
    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private var insiderBenefitsByBrandToken = mapOf<Token<BRAND>, InsiderBrandBenefits>()

    @BeforeEach
    fun setUp() {
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(any<Retailer>()) } returns
            InsiderMembershipState.NOT_ELIGIBLE
        every { freeShippingInputsLoader.exposedBrandPromoCollections(any(), any()) } returns mapOf()
        every { brandPromoDiscountMatcher.match(any<BrandPromo>(), any(), any()) } answers { firstArg() }
        every { freeShippingInputsLoader.faireFundedPromos(any(), any()) } returns mapOf()
        every { internationalFreeShippingChecker.isEligible(any()) } returns false
        every { firstOrderFreeShippingRule.validate(any()) } returns null
        every { freeShippingInputsLoader.guaranteedFreeShippingThresholds(any(), any()) } returns mapOf()
        every {
            brandLowestTierFreeShippingPromoFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(any(), any())
        } returns false
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns mapOf()
        every { freeShippingService.getFreeShippingReason(any(), any(), any<PrefetchedFreeShippingInputs>()) } returns mapOf()
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns mapOf()
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                any(),
                any(),
                any<PrefetchedFreeShippingInputs>(),
            )
        } returns mapOf()
        givenWouldApplyDedup(false)
        every { settings.get(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020) } returns true
        every { actionScopedRequestInformation.getIfInScope() } returns null
    }

    @Test
    fun `returns an empty offer list for a brand with no free-shipping offer`() {
        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf<FreeShippingOffer>()))
    }

    @Test
    fun `returns an empty map without fetching when there are no brands`() {
        every { freeShippingInputsLoader.exposedBrandPromoCollections(any(), any()) } throws
            IllegalStateException("must not be called")
        every { freeShippingInputsLoader.faireFundedPromos(any(), any()) } throws
            IllegalStateException("must not be called")
        every { freeShippingInputsLoader.guaranteedFreeShippingThresholds(any(), any()) } throws
            IllegalStateException("must not be called")

        assertThat(resolve(brands = listOf())).isEmpty()
    }

    @Test
    fun `populates every PrefetchedFreeShippingInputs field and covers all active brands`() {
        val nonInsiderBrand = Brand(token = Token.generate<BRAND>().id, name = "Non-Insider Brand")
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING, usd(0))
        var capturedPrefetch: PrefetchedFreeShippingInputs? = null
        every {
            freeShippingService.wouldApplyFreeShippingDedupByBrand(any(), any(), any<PrefetchedFreeShippingInputs>())
        } answers {
            capturedPrefetch = thirdArg()
            mapOf(brandToken to false)
        }

        resolve(forRetailer = activeInsiderRetailer, brands = listOf(brand, nonInsiderBrand))

        val prefetched = checkNotNull(capturedPrefetch)
        assertThat(prefetched.retailerToken).isEqualTo(retailerToken)
        assertThat(prefetched.fetchedForBrands).containsExactlyInAnyOrder(
            brandToken,
            nonInsiderBrand.token!!.toToken<BRAND>(),
        )
        assertThat(prefetched.insiderBenefitsByBrand).isNotNull()
        assertThat(prefetched.faireFundedPromosByBrand).isNotNull()
        assertThat(prefetched.exposedBrandPromoCollectionsByBrand).isNotNull()
        assertThat(prefetched.guaranteedFreeShippingThresholdByBrand).isNotNull()
    }

    @Test
    fun `states a brand promo's free-shipping minimum regardless of the retailer's cart`() {
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `offers the free-shipping tier threshold even when the top discount tier needs a larger order`() {
        givenPromoCollection(
            listOf(
                promo(minimumCents = 200_00, freeShipping = true),
                promo(minimumCents = 500_00, freeShipping = true, discountBps = 20_00),
            ),
        )

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `skips a free-shipping promo without a minimum amount when stating the free-shipping minimum`() {
        givenPromoCollection(
            listOf(
                promo(minimumCents = 100_00, freeShipping = true).copy(minimumAmount = null),
                promo(minimumCents = 200_00, freeShipping = true),
                promo(minimumCents = 500_00, freeShipping = true, discountBps = 20_00),
            ),
        )

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `offers free shipping on any order when the tiered promo's free-shipping tier has no minimum`() {
        givenPromoCollection(
            listOf(
                promo(minimumCents = 0, freeShipping = true),
                promo(minimumCents = 500_00, freeShipping = true, discountBps = 20_00),
            ),
        )

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT))),
        )
    }

    @Test
    fun `drops the brand promo offer when the tiered promo's top tier does not give free shipping`() {
        givenPromoCollection(
            listOf(
                promo(minimumCents = 200_00, freeShipping = true),
                promo(minimumCents = 500_00, freeShipping = false, discountBps = 20_00),
            ),
        )

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf<FreeShippingOffer>()))
    }

    @Test
    fun `includes first-order free shipping for a retailer that qualifies`() {
        givenFirstOrderFreeShipping()

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING))),
        )
    }

    @Test
    fun `maps the Faire Direct sign-up incentive to Faire Direct free shipping and drops the zone threshold`() {
        givenFaireFundedPromo(PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE)
        givenZoneThreshold(usd(300_00))

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING))),
        )
    }

    @ParameterizedTest
    @EnumSource(
        value = PromoType::class,
        names = ["FAIRE_DIRECT_SIGN_UP_INCENTIVE", "NEW_ARRIVALS_FREE_SHIPPING"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `states a Faire-funded free-shipping promo type without a checkout reason as UNKNOWN`(promoType: PromoType) {
        givenFaireFundedPromo(promoType)
        givenZoneThreshold(usd(300_00))

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.UNKNOWN))),
        )
    }

    @Test
    fun `states the zone threshold instead of a higher brand promo tier`() {
        givenPromoCollection(listOf(promo(minimumCents = 400_00, freeShipping = true)))
        givenZoneThreshold(usd(300_00))

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `drops the zone threshold when a lower brand promo tier gives free shipping`() {
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        givenZoneThreshold(usd(300_00))
        givenLowerBrandPromoTier()

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `states an active Insider's offer before the zone threshold`() {
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD, usd(500_00))
        givenZoneThreshold(usd(300_00))

        assertThat(resolve(activeInsiderRetailer)).isEqualTo(
            mapOf(
                brandToken to listOf(
                    FreeShippingOffer(
                        reason = FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD,
                        threshold = usd(500_00),
                    ),
                    zoneOffer(usd(300_00)),
                ),
            ),
        )
    }

    @Test
    fun `converts the Insider, zone and brand promo thresholds to the requested currency`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.GBP, 0.5)
        val promoBrandToken = Token.generate<BRAND>()
        val promoBrand = Brand(token = promoBrandToken.id, name = "Promo Brand")
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD, usd(500_00))
        givenZoneThreshold(usd(300_00))
        every { freeShippingInputsLoader.exposedBrandPromoCollections(any(), any()) } returns
            mapOf(promoBrandToken to listOf(promoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))))

        val offers = resolve(
            forRetailer = activeInsiderRetailer,
            brands = listOf(brand, promoBrand),
            currency = CurrencyUnit.GBP,
        )

        assertThat(offers).isEqualTo(
            mapOf(
                brandToken to listOf(
                    FreeShippingOffer(
                        reason = FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD,
                        threshold = gbpFromUsd(250_00, usdAmountCents = 500_00),
                    ),
                    zoneOffer(gbpFromUsd(150_00, usdAmountCents = 300_00)),
                ),
                promoBrandToken to listOf(
                    FreeShippingOffer(
                        reason = FreeShippingReason.BRAND_DISCOUNT,
                        threshold = gbpFromUsd(100_00, usdAmountCents = 200_00),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `does not state an Insider offer to a retailer without an active membership`() {
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING, usd(0))

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf<FreeShippingOffer>()))
    }

    @Test
    fun `keeps the Insider offer and drops the brand promo when Insider wins ranking`() {
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING, usd(0))
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        givenRankingWinner(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING)

        assertThat(resolve(activeInsiderRetailer)).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))),
        )
    }

    @Test
    fun `keeps the brand promo and drops the Insider offer when the brand promo wins ranking`() {
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD, usd(500_00))
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        givenRankingWinner(FreeShippingReason.BRAND_DISCOUNT)

        assertThat(resolve(activeInsiderRetailer)).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `drops the zone threshold for a non-member when the PDP shows an Insider banner that keeps Insider`() {
        givenInsiderDedupKeepsInsider()
        givenZoneThreshold(usd(300_00))
        givenInsiderMembershipState(InsiderMembershipState.ELIGIBLE)
        givenApplicableInsiderBenefits(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf<FreeShippingOffer>()))
    }

    @Test
    fun `keeps the zone threshold for a non-member when the brand has no Insider free shipping for the PDP banner`() {
        givenInsiderDedupKeepsInsider()
        givenZoneThreshold(usd(300_00))
        givenInsiderMembershipState(InsiderMembershipState.ELIGIBLE)
        givenApplicableInsiderBenefits(ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS)

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `keeps the zone threshold for an unpaid retailer on mobile web, where the PDP shows no Insider banner`() {
        givenInsiderDedupKeepsInsider()
        givenZoneThreshold(usd(300_00))
        givenInsiderMembershipState(InsiderMembershipState.UNPAID)
        givenApplicableInsiderBenefits(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns false
            every { userAgent } returns mockk<UserAgent> {
                every { getMobileOperatingSystemIfExists() } returns OperatingSystem.IOS
            }
        }

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `hides international free shipping under the universal Insider banner and states the zone threshold instead`() {
        givenInternationalFreeShipping()
        givenZoneThreshold(usd(300_00))
        givenUniversalInsiderBanner()

        assertThat(resolve(forRetailer = internationalRetailer)).isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `hides brand promo free shipping from a non-member under the universal Insider banner`() {
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        givenUniversalInsiderBanner()

        assertThat(resolve()).isEqualTo(mapOf(brandToken to listOf<FreeShippingOffer>()))
    }

    @Test
    fun `keeps brand promo free shipping under the Insider verbose label`() {
        givenPromoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        givenUniversalInsiderBanner()
        insiderBenefitsByBrandToken = mapOf(
            brandToken to InsiderBrandBenefits(
                applicableMembershipBenefits = ApplicableMembershipBenefits(
                    benefits = listOf(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING),
                    openingOrderDiscountBps = 10_00,
                ),
            ),
        )

        assertThat(resolve()).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)))),
        )
    }

    @Test
    fun `skips the dedup check when no brand has an Insider free-shipping offer`() {
        givenInsiderDedupKeepsInsider()
        givenZoneThreshold(usd(300_00))
        every {
            freeShippingService.wouldApplyFreeShippingDedup(any(), any())
        } throws IllegalStateException("must not be called")
        every {
            freeShippingService.wouldApplyFreeShippingDedupByBrand(any(), any(), any())
        } throws IllegalStateException("must not be called")

        assertThat(resolve(activeInsiderRetailer)).isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `checks dedup and ranks the brands with an Insider free-shipping offer in one call each`() {
        val insiderBrands = List(3) { index -> Brand(token = Token.generate<BRAND>().id, name = "Insider Brand $index") }
        val insiderBrandTokens = insiderBrands.map { it.token!!.toToken<BRAND>() }
        val insiderReason = DetailedFreeShippingReason(reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING)
        insiderBenefitsByBrandToken = insiderBrandTokens.associateWith {
            InsiderBrandBenefits(detailedFreeShippingReason = insiderReason)
        }
        val promoCollection = promoCollection(listOf(promo(minimumCents = 200_00, freeShipping = true)))
        val faireFundedPromo = FaireFundedPromo(freeShipping = true, promoType = PromoType.NEW_ARRIVALS_FREE_SHIPPING)
        val threshold = usd(300_00)
        val promoCollectionsByBrand = mapOf(insiderBrandTokens.first() to listOf(promoCollection))
        val faireFundedPromosByBrand = mapOf(insiderBrandTokens[1] to faireFundedPromo)
        val guaranteedFreeShippingThresholdsByBrand = mapOf<Token<BRAND>, FaireMoney?>(insiderBrandTokens[2] to threshold)
        every { freeShippingInputsLoader.exposedBrandPromoCollections(any(), any()) } returns promoCollectionsByBrand
        every { freeShippingInputsLoader.faireFundedPromos(any(), any()) } returns faireFundedPromosByBrand
        every { freeShippingInputsLoader.guaranteedFreeShippingThresholds(any(), any()) } returns
            guaranteedFreeShippingThresholdsByBrand
        givenWouldApplyDedup(true)
        every { freeShippingService.getFreeShippingReason(any(), any(), any<PrefetchedFreeShippingInputs>()) } answers {
            secondArg<Set<Brand>>().associate {
                it.token!!.toToken<BRAND>() to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT)
            }
        }
        val expectedPrefetchedInputs = PrefetchedFreeShippingInputs(
            retailerToken = retailerToken,
            fetchedForBrands = (insiderBrandTokens + brandToken).toSet(),
            insiderBenefitsByBrand = insiderBenefitsByBrandToken,
            faireFundedPromosByBrand = faireFundedPromosByBrand,
            exposedBrandPromoCollectionsByBrand = promoCollectionsByBrand,
            guaranteedFreeShippingThresholdByBrand = guaranteedFreeShippingThresholdsByBrand,
        )

        val offers = resolve(forRetailer = activeInsiderRetailer, brands = insiderBrands + brand)

        assertThat(offers).isEqualTo(
            mapOf(
                insiderBrandTokens[0] to listOf(
                    FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)),
                ),
                insiderBrandTokens[1] to listOf(
                    FreeShippingOffer(reason = FreeShippingReason.NEW_ARRIVALS_FREE_SHIPPING),
                ),
                insiderBrandTokens[2] to listOf(zoneOffer(threshold)),
                brandToken to listOf(),
            ),
        )
        verify(exactly = 1) {
            freeShippingService.wouldApplyFreeShippingDedupByBrand(
                activeInsiderRetailer,
                insiderBrands.toSet(),
                expectedPrefetchedInputs,
            )
        }
        verify(exactly = 1) {
            freeShippingService.getFreeShippingReason(
                activeInsiderRetailer,
                insiderBrands.toSet(),
                expectedPrefetchedInputs,
            )
        }
        verify(exactly = 0) { freeShippingService.wouldApplyFreeShippingDedup(any(), any()) }
        verify(exactly = 0) { freeShippingService.wouldApplyFreeShippingDedupByBrand(any(), any()) }
        verify(exactly = 0) { freeShippingService.getFreeShippingReason(any(), any()) }
        verify(exactly = 0) { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) }
        verify(exactly = 0) {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                any(),
                any(),
                any<PrefetchedFreeShippingInputs>(),
            )
        }
    }

    @Test
    fun `does not rank brands when dedup applies to none of them`() {
        givenInsiderBenefits(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING, usd(0))
        every { freeShippingService.getFreeShippingReason(any(), any(), any<PrefetchedFreeShippingInputs>()) } throws
            IllegalStateException("must not be called")
        val expectedPrefetchedInputs = PrefetchedFreeShippingInputs(
            retailerToken = retailerToken,
            fetchedForBrands = setOf(brandToken),
            insiderBenefitsByBrand = insiderBenefitsByBrandToken,
            faireFundedPromosByBrand = mapOf(),
            exposedBrandPromoCollectionsByBrand = mapOf(),
            guaranteedFreeShippingThresholdByBrand = mapOf(),
        )

        assertThat(resolve(activeInsiderRetailer)).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))),
        )
        verify(exactly = 1) {
            freeShippingService.wouldApplyFreeShippingDedupByBrand(
                activeInsiderRetailer,
                setOf(brand),
                expectedPrefetchedInputs,
            )
        }
    }

    @Test
    fun `reads each brand's Insider benefits from the prefetched benefits`() {
        val otherBrandToken = Token.generate<BRAND>()
        val otherBrand = Brand(token = otherBrandToken.id, name = "Other Brand")
        givenInsiderDedupKeepsInsider()
        givenInsiderMembershipState(InsiderMembershipState.ELIGIBLE)
        givenApplicableInsiderBenefits(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)
        every { freeShippingInputsLoader.guaranteedFreeShippingThresholds(any(), any()) } returns
            listOf(brandToken, otherBrandToken).associateWith { usd(300_00) }

        val offers = resolve(brands = listOf(brand, otherBrand))

        assertThat(offers).isEqualTo(mapOf(brandToken to listOf(), otherBrandToken to listOf(zoneOffer(usd(300_00)))))
    }

    @Test
    fun `states international free shipping for an eligible retailer`() {
        givenInternationalFreeShipping()
        givenZoneThreshold(usd(300_00))

        assertThat(resolve(forRetailer = internationalRetailer)).isEqualTo(
            mapOf(brandToken to listOf(FreeShippingOffer(reason = FreeShippingReason.INTERNATIONAL_WELCOME_FREE_SHIPPING))),
        )
        verify(exactly = 1) {
            internationalFreeShippingChecker.isEligible(
                InternationalFreeShippingCheckerRetailer(retailerToken = retailerToken, retailerCountry = Country.GBR),
            )
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["USA", "CAN"])
    fun `keeps the zone threshold and states no international free shipping for a US or Canadian retailer`(
        country: String,
    ) {
        givenInternationalFreeShipping()
        givenZoneThreshold(usd(300_00))

        assertThat(resolve(forRetailer = retailer.copy(country = country)))
            .isEqualTo(mapOf(brandToken to listOf(zoneOffer(usd(300_00)))))
        verify(exactly = 0) { internationalFreeShippingChecker.isEligible(any()) }
    }

    @ParameterizedTest
    @MethodSource("parityScenarios")
    fun `makes the product page's free-shipping decisions`(scenario: ParityScenario) {
        givenZoneThreshold(usd(300_00))
        givenPromoCollection(listOf(promo(minimumCents = scenario.brandPromoMinimumCents, freeShipping = true)))
        if (scenario.universalInsiderBanner) givenUniversalInsiderBanner()
        if (scenario.internationalFreeShipping) givenInternationalFreeShipping()
        if (scenario.faireFundedFreeShipping) givenFaireFundedPromo(PromoType.NEW_ARRIVALS_FREE_SHIPPING)
        if (scenario.lowerBrandPromoTier) givenLowerBrandPromoTier()
        if (scenario.firstOrderFreeShipping) givenFirstOrderFreeShipping()

        val retailerAssistantOffers = resolve(
            forRetailer = if (scenario.internationalFreeShipping) internationalRetailer else retailer,
        ).getValue(brandToken)

        assertThat(productPageDecisions(scenario)).isEqualTo(scenario.expectedDecisions)
        assertThat(retailerAssistantDecisions(retailerAssistantOffers)).isEqualTo(scenario.expectedDecisions)
        assertThat(retailerAssistantOffers.any { it.reason == FreeShippingReason.FIRST_ORDER_FREE_SHIPPING })
            .isEqualTo(scenario.firstOrderFreeShipping)
    }

    private fun productPageDecisions(scenario: ParityScenario): FreeShippingDecisions {
        val productPageInsiderBanner = InformationMessage(style = Style.REGULAR, type = InformationMessage.Type.INSIDER_UPSELL)
            .takeIf { scenario.universalInsiderBanner }
            ?.let { banner -> freeShippingDecisions.insiderMessageAfterDedup(retailer, brand, banner) }
        val shippingAndDutiesMessages = freeShippingDecisions.visibleShippingAndDutiesMessages(
            shippingAndDutiesMessages = listOfNotNull(
                InformationMessage(type = InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO)
                    .takeIf { scenario.internationalFreeShipping },
            ),
            insiderBannerStyle = productPageInsiderBanner?.style,
        )
        val faireFundedPromo = FaireFundedPromo(freeShipping = true, promoType = PromoType.NEW_ARRIVALS_FREE_SHIPPING)
            .takeIf { scenario.faireFundedFreeShipping }
        val hideGuaranteedFreeShipping = freeShippingDecisions.shouldHideGuaranteedFreeShipping(
            retailer = retailer,
            brand = brand,
            hasInsiderPdpBanner = productPageInsiderBanner != null,
        )
        val showsGuaranteedFreeShipping = freeShippingDecisions.shouldGenerateGuaranteedFreeShippingMessage(
            hasFreeShippingMessages = shippingAndDutiesMessages.any { it.type != InformationMessage.Type.INSIDER_UPSELL },
            faireFundedPromo = faireFundedPromo,
            hideGuaranteedFreeShipping = hideGuaranteedFreeShipping,
        ) && freeShippingDecisions.guaranteedFreeShippingThresholdToShow(
            guaranteedFreeShippingThreshold = usd(300_00),
            brandPromoFreeShippingMinimums = listOfNotNull(
                freeShippingDecisions.freeShippingMinimum(
                    listOf(promo(minimumCents = scenario.brandPromoMinimumCents, freeShipping = true)),
                ),
            ),
        ) != null
        return FreeShippingDecisions(
            showsInternationalFreeShipping = shippingAndDutiesMessages.isNotEmpty(),
            showsGuaranteedFreeShipping = showsGuaranteedFreeShipping,
            hidesBrandPromoFreeShipping = BrandPromoFreeShippingSuppressionGate.shouldHide(
                hideBrandPromoFreeShippingRequested = false,
                hasEffectiveFreeShippingMessages = shippingAndDutiesMessages.isNotEmpty(),
                hasGuaranteedFreeShippingMessage = showsGuaranteedFreeShipping,
                retailer = retailer,
                brand = brand,
                insiderBanner = productPageInsiderBanner,
                freeShippingService = freeShippingService,
            ),
        )
    }

    private fun retailerAssistantDecisions(offers: List<FreeShippingOffer>): FreeShippingDecisions {
        val reasons = offers.mapNotNull { it.reason }
        return FreeShippingDecisions(
            showsInternationalFreeShipping = FreeShippingReason.INTERNATIONAL_WELCOME_FREE_SHIPPING in reasons,
            showsGuaranteedFreeShipping = FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD in reasons,
            hidesBrandPromoFreeShipping = FreeShippingReason.BRAND_DISCOUNT !in reasons &&
                FreeShippingReason.NEW_ARRIVALS_FREE_SHIPPING !in reasons,
        )
    }

    private fun resolve(
        forRetailer: Retailer = retailer,
        brands: List<Brand> = listOf(brand),
        currency: CurrencyUnit = CurrencyUnit.USD,
    ): Map<Token<BRAND>, List<FreeShippingOffer>> {
        val brandTokens = brands.mapToSet { it.token!!.toToken<BRAND>() }
        return resolver.resolve(
            retailerContext = resolver.retailerContext(forRetailer, currency),
            brands = brands,
            lookups = RetailerAssistantFreeShippingOffersResolver.Lookups(
                promoCollectionsByBrand = resolver.promoCollectionsByBrand(forRetailer, brandTokens),
                faireFundedPromosByBrand = resolver.faireFundedPromosByBrand(forRetailer, brandTokens),
                guaranteedFreeShippingThresholdsByBrand = resolver.guaranteedFreeShippingThresholdsByBrand(
                    forRetailer,
                    brandTokens,
                ),
                insiderBrandBenefitsByBrandToken = insiderBenefitsByBrandToken,
            ),
        )
    }

    private fun givenPromoCollection(promos: List<BrandPromo>) {
        every { freeShippingInputsLoader.exposedBrandPromoCollections(any(), any()) } returns
            mapOf(brandToken to listOf(promoCollection(promos)))
    }

    private fun promoCollection(promos: List<BrandPromo>): BrandPromoCollection {
        return BrandPromoCollection(token = "bpc_collection", type = BrandPromoCollection.Type.TIERED, promos = promos)
    }

    private fun givenZoneThreshold(threshold: FaireMoney) {
        every { freeShippingInputsLoader.guaranteedFreeShippingThresholds(any(), any()) } returns
            mapOf(brandToken to threshold)
    }

    private fun zoneOffer(threshold: FaireMoney): FreeShippingOffer {
        return FreeShippingOffer(reason = FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD, threshold = threshold)
    }

    private fun givenFaireFundedPromo(promoType: PromoType) {
        every { freeShippingInputsLoader.faireFundedPromos(any(), any()) } returns
            mapOf(brandToken to FaireFundedPromo(freeShipping = true, promoType = promoType))
    }

    private fun givenInternationalFreeShipping() {
        every { internationalFreeShippingChecker.isEligible(any()) } returns true
    }

    private fun givenFirstOrderFreeShipping() {
        every { firstOrderFreeShippingRule.validate(any()) } returns
            FreeShippingStatus(reason = FreeShippingStatusReason.FIRST_ORDER_FREE_SHIPPING)
    }

    private fun givenLowerBrandPromoTier() {
        every {
            brandLowestTierFreeShippingPromoFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(any(), any())
        } answers {
            firstArg<List<FaireMoney>>().any { it.amountCents!! < secondArg<FaireMoney>().amountCents!! }
        }
    }

    private fun givenInsiderBenefits(reason: FreeShippingReason, minimumOrderAmount: FaireMoney) {
        insiderBenefitsByBrandToken = mapOf(
            brandToken to InsiderBrandBenefits(
                detailedFreeShippingReason = DetailedFreeShippingReason(
                    reason = reason,
                    minimumOrderAmount = minimumOrderAmount,
                ),
            ),
        )
    }

    private fun givenInsiderMembershipState(state: InsiderMembershipState) {
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(any<Retailer>()) } returns state
    }

    private fun givenApplicableInsiderBenefits(benefit: ApplicableMembershipBenefitType) {
        insiderBenefitsByBrandToken = mapOf(
            brandToken to InsiderBrandBenefits(applicableMembershipBenefits = ApplicableMembershipBenefits(benefits = listOf(benefit))),
        )
    }

    private fun givenRankingWinner(reason: FreeShippingReason) {
        givenWouldApplyDedup(true)
        every { freeShippingService.getFreeShippingReason(any(), any()) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(reason))
        every { freeShippingService.getFreeShippingReason(any(), any(), any<PrefetchedFreeShippingInputs>()) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(reason))
    }

    private fun givenInsiderDedupKeepsInsider() {
        every { settings.get(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020) } returns false
        givenWouldApplyDedup(true)
        every { freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(any(), any()) } returns
            mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(
                any(),
                any(),
                any<PrefetchedFreeShippingInputs>(),
            )
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))
    }

    private fun givenUniversalInsiderBanner() {
        givenInsiderMembershipState(InsiderMembershipState.ELIGIBLE)
        givenApplicableInsiderBenefits(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)
        givenWouldApplyDedup(true)
    }

    private fun givenWouldApplyDedup(wouldApply: Boolean) {
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any()) } returns wouldApply
        every { freeShippingService.wouldApplyFreeShippingDedupByBrand(any(), any(), any()) } answers {
            secondArg<Set<Brand>>().associate { it.token!!.toToken<BRAND>() to wouldApply }
        }
    }

    private fun promo(minimumCents: Long, freeShipping: Boolean, discountBps: Long = 10_00): BrandPromo {
        return BrandPromo(
            token = "bp_$minimumCents",
            minimumCents = minimumCents,
            minimumAmount = usd(minimumCents),
            freeShipping = freeShipping,
            discountBps = discountBps,
            brandToken = brandToken.id,
        )
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")

    private fun gbpFromUsd(amountCents: Long, usdAmountCents: Long): FaireMoney {
        return FaireMoney(
            amountCents = amountCents,
            currency = "GBP",
            originalAmountCents = usdAmountCents,
            originalCurrency = "USD",
        )
    }

    data class FreeShippingDecisions(
        val showsInternationalFreeShipping: Boolean,
        val showsGuaranteedFreeShipping: Boolean,
        val hidesBrandPromoFreeShipping: Boolean,
    )

    data class ParityScenario(
        val name: String,
        val expectedDecisions: FreeShippingDecisions,
        val universalInsiderBanner: Boolean = false,
        val internationalFreeShipping: Boolean = false,
        val faireFundedFreeShipping: Boolean = false,
        val lowerBrandPromoTier: Boolean = false,
        val firstOrderFreeShipping: Boolean = false,
        val brandPromoMinimumCents: Long = if (lowerBrandPromoTier) 200_00 else 400_00,
    )

    companion object {
        @JvmStatic
        fun parityScenarios(): List<Named<ParityScenario>> = listOf(
            ParityScenario(
                name = "universal Insider banner over international free shipping",
                universalInsiderBanner = true,
                internationalFreeShipping = true,
                expectedDecisions = FreeShippingDecisions(
                    showsInternationalFreeShipping = false,
                    showsGuaranteedFreeShipping = true,
                    hidesBrandPromoFreeShipping = true,
                ),
            ),
            ParityScenario(
                name = "international free shipping",
                internationalFreeShipping = true,
                expectedDecisions = FreeShippingDecisions(
                    showsInternationalFreeShipping = true,
                    showsGuaranteedFreeShipping = false,
                    hidesBrandPromoFreeShipping = true,
                ),
            ),
            ParityScenario(
                name = "Faire-funded free shipping",
                faireFundedFreeShipping = true,
                expectedDecisions = FreeShippingDecisions(
                    showsInternationalFreeShipping = false,
                    showsGuaranteedFreeShipping = false,
                    hidesBrandPromoFreeShipping = false,
                ),
            ),
            ParityScenario(
                name = "lower brand promo tier",
                lowerBrandPromoTier = true,
                expectedDecisions = FreeShippingDecisions(
                    showsInternationalFreeShipping = false,
                    showsGuaranteedFreeShipping = false,
                    hidesBrandPromoFreeShipping = false,
                ),
            ),
            ParityScenario(
                name = "first order",
                firstOrderFreeShipping = true,
                expectedDecisions = FreeShippingDecisions(
                    showsInternationalFreeShipping = false,
                    showsGuaranteedFreeShipping = true,
                    hidesBrandPromoFreeShipping = true,
                ),
            ),
        ).map { Named.of(it.name, it) }
    }
}
