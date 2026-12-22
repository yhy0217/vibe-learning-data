package com.faire.layout.retailer_assistant

import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.getHighestTier
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.session.RequestInformation
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOfferSelector.BrandPromoBannerTier
import com.faire.layout.shipments.InternationalShippingAndDutiesCountries
import com.faire.money.MoneyChanger
import com.faire.product_promo_messages.BrandPromoFreeShippingSuppressionGate
import com.faire.product_promo_messages.ProductPageFreeShippingDecisions
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.free_shipping.FirstOrderFreeShippingRule
import com.faire.retailers.free_shipping.InternationalFreeShippingChecker
import com.faire.retailers.free_shipping.InternationalFreeShippingChecker.InternationalFreeShippingCheckerRetailer
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.shipments.FreeShippingInputsLoader
import com.faire.shipments.InsiderFreeShippingDedupResolver.BrandDedup
import com.faire.shipments.PrefetchedFreeShippingInputs
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class RetailerAssistantFreeShippingOffersResolver @Inject constructor(
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val freeShippingInputsLoader: FreeShippingInputsLoader,
    private val internationalFreeShippingChecker: InternationalFreeShippingChecker,
    private val firstOrderFreeShippingRule: FirstOrderFreeShippingRule,
    private val freeShippingDecisions: ProductPageFreeShippingDecisions,
    private val moneyChanger: MoneyChanger,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun retailerContext(retailer: Retailer, currency: CurrencyUnit): RetailerContext {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isMobileApp = requestInformation?.isMobileApp == true
        return RetailerContext(
            retailer = retailer,
            currency = currency,
            isInternationalFreeShippingEligible = isInternationalFreeShippingEligible(retailer),
            hasFirstOrderFreeShipping = firstOrderFreeShippingRule.validate(PromoCodeRetailer.fromRetailer(retailer)) != null,
            insiderMembershipState = insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer),
            isMobileApp = isMobileApp,
            isMobileWeb = !isMobileApp && requestInformation?.userAgent?.getMobileOperatingSystemIfExists() != null,
        )
    }

    fun promoCollectionsByBrand(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<BrandPromoCollection>> {
        if (brandTokens.isEmpty()) return mapOf()
        return freeShippingInputsLoader.exposedBrandPromoCollections(retailer, brandTokens)
    }

    fun faireFundedPromosByBrand(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FaireFundedPromo> {
        if (brandTokens.isEmpty()) return mapOf()
        return freeShippingInputsLoader.faireFundedPromos(retailer, brandTokens)
    }

    fun guaranteedFreeShippingThresholdsByBrand(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FaireMoney?> {
        if (brandTokens.isEmpty()) return mapOf()
        return freeShippingInputsLoader.guaranteedFreeShippingThresholds(retailer, brandTokens)
    }

    fun resolve(
        retailerContext: RetailerContext,
        brands: Collection<Brand>,
        lookups: Lookups,
    ): Map<Token<BRAND>, List<FreeShippingOffer>> {
        val insiderBrands = brands.filterTo(mutableSetOf()) { brand ->
            RetailerAssistantFreeShippingOfferSelector.hasInsiderFreeShippingOffer(
                lookups.insiderBrandBenefitsByBrandToken[brand.token!!.toToken<BRAND>()],
            )
        }
        val retailerToken = retailerContext.retailer.token?.toToken<RETAILER>()
        val dedupByBrand = if (insiderBrands.isEmpty() || retailerToken == null) {
            mapOf()
        } else {
            freeShippingDecisions.dedupByBrand(
                retailer = retailerContext.retailer,
                brands = insiderBrands,
                prefetchedInputs = PrefetchedFreeShippingInputs(
                    retailerToken = retailerToken,
                    fetchedForBrands = brands.mapToSet { it.token!!.toToken<BRAND>() },
                    insiderBenefitsByBrand = lookups.insiderBrandBenefitsByBrandToken,
                    faireFundedPromosByBrand = lookups.faireFundedPromosByBrand,
                    exposedBrandPromoCollectionsByBrand = lookups.promoCollectionsByBrand,
                    guaranteedFreeShippingThresholdByBrand = lookups.guaranteedFreeShippingThresholdsByBrand,
                ),
            )
        }
        return brands.associate { brand ->
            val brandToken = brand.token!!.toToken<BRAND>()
            brandToken to resolveBrandOffers(
                retailerContext = retailerContext,
                promoCollections = lookups.promoCollectionsByBrand[brandToken].orEmpty(),
                faireFundedPromo = lookups.faireFundedPromosByBrand[brandToken],
                zoneThreshold = lookups.guaranteedFreeShippingThresholdsByBrand[brandToken],
                insiderBenefits = lookups.insiderBrandBenefitsByBrandToken[brandToken],
                dedup = dedupByBrand[brandToken],
            )
        }
    }

    private fun resolveBrandOffers(
        retailerContext: RetailerContext,
        promoCollections: List<BrandPromoCollection>,
        faireFundedPromo: FaireFundedPromo?,
        zoneThreshold: FaireMoney?,
        insiderBenefits: InsiderBrandBenefits?,
        dedup: BrandDedup?,
    ): List<FreeShippingOffer> {
        val retailer = retailerContext.retailer
        val insiderBannerStyle = RetailerAssistantFreeShippingOfferSelector.insiderPdpBannerStyle(
            retailer = retailer,
            insiderMembershipState = retailerContext.insiderMembershipState,
            insiderBenefits = insiderBenefits?.applicableMembershipBenefits,
            isMobileApp = retailerContext.isMobileApp,
            isMobileWeb = retailerContext.isMobileWeb,
        )?.let { style -> freeShippingDecisions.insiderMessageAfterDedup(style, dedup) }
        val internationalOffer = freeShippingDecisions.visibleShippingAndDutiesMessages(
            shippingAndDutiesMessages = listOfNotNull(
                FreeShippingOffer(reason = FreeShippingReason.INTERNATIONAL_WELCOME_FREE_SHIPPING)
                    .takeIf { retailerContext.isInternationalFreeShippingEligible },
            ),
            insiderBannerStyle = insiderBannerStyle,
        ).firstOrNull()
        val hasInsiderFreeShippingOffer = RetailerAssistantFreeShippingOfferSelector.hasInsiderFreeShippingOffer(
            insiderBenefits,
        )
        val freeShippingMinimums = promoCollections.map { freeShippingDecisions.freeShippingMinimum(it.promos) }

        val zoneOffer = zoneThreshold?.takeIf {
            freeShippingDecisions.shouldGenerateGuaranteedFreeShippingMessage(
                hasFreeShippingMessages = internationalOffer != null,
                faireFundedPromo = faireFundedPromo,
                hideGuaranteedFreeShipping = hasInsiderFreeShippingOffer &&
                    freeShippingDecisions.shouldHideGuaranteedFreeShipping(
                        retailer = retailer,
                        dedup = dedup,
                        hasInsiderPdpBanner = insiderBannerStyle != null,
                    ),
            )
        }?.let { threshold ->
            freeShippingDecisions.guaranteedFreeShippingThresholdToShow(
                guaranteedFreeShippingThreshold = threshold,
                brandPromoFreeShippingMinimums = freeShippingMinimums.filterNotNull(),
            )
        }?.let { threshold ->
            RetailerAssistantFreeShippingOfferSelector.thresholdOffer(
                reason = FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD,
                threshold = moneyChanger.convert(threshold, retailerContext.currency),
            )
        }

        val promoCandidate = RetailerAssistantFreeShippingOfferSelector.faireFundedOffer(faireFundedPromo)
            ?: brandPromoOffer(promoCollections, freeShippingMinimums, retailerContext.currency)
        val promoOffer = promoCandidate?.takeUnless {
            BrandPromoFreeShippingSuppressionGate.shouldHide(
                hideBrandPromoFreeShippingRequested = false,
                hasEffectiveFreeShippingMessages = internationalOffer != null,
                hasGuaranteedFreeShippingMessage = zoneOffer != null,
                retailer = retailer,
                insiderBannerStyle = insiderBannerStyle,
                dedup = dedup,
            )
        }

        val firstOrderOffer = FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)
            .takeIf { retailerContext.hasFirstOrderFreeShipping }

        return listOfNotNull(
            firstOrderOffer,
            internationalOffer,
            promoOffer,
            insiderOffer(retailerContext, insiderBenefits, dedup),
            zoneOffer,
        )
    }

    private fun insiderOffer(
        retailerContext: RetailerContext,
        insiderBenefits: InsiderBrandBenefits?,
        dedup: BrandDedup?,
    ): FreeShippingOffer? {
        val retailer = retailerContext.retailer
        val detailedInsiderReason = insiderBenefits?.detailedFreeShippingReason ?: return null
        val insiderReason = detailedInsiderReason.reason ?: return null
        if (!RetailerAssistantFreeShippingOfferSelector.isInsiderFreeShippingReason(insiderReason)) return null
        if (!retailer.hasActiveInsiderMembership()) return null
        val offer = RetailerAssistantFreeShippingOfferSelector.thresholdOffer(
            reason = insiderReason,
            threshold = detailedInsiderReason.minimumOrderAmount
                ?.let { amount -> moneyChanger.convert(amount, retailerContext.currency) },
        )
        return freeShippingDecisions.insiderMessageAfterDedup(offer, dedup)
    }

    private fun brandPromoOffer(
        promoCollections: List<BrandPromoCollection>,
        freeShippingMinimums: List<FaireMoney?>,
        currency: CurrencyUnit,
    ): FreeShippingOffer? {
        val tiers = promoCollections.zip(freeShippingMinimums) { collection, freeShippingMinimum ->
            val maxPromoTierMatched = brandPromoDiscountMatcher.match(collection.getHighestTier())
            val freeShipping = maxPromoTierMatched.freeShipping == true
            BrandPromoBannerTier(
                freeShipping = freeShipping,
                freeShippingMinimum = freeShippingMinimum
                    ?.takeIf { freeShipping }
                    ?.let { moneyChanger.convert(it, currency) },
            )
        }
        return RetailerAssistantFreeShippingOfferSelector.brandPromoOffer(tiers)
    }

    private fun isInternationalFreeShippingEligible(retailer: Retailer): Boolean {
        val country = InternationalShippingAndDutiesCountries.messagingCountry(retailer) ?: return false
        return internationalFreeShippingChecker.isEligible(
            InternationalFreeShippingCheckerRetailer(
                retailerToken = retailer.token!!.toToken(),
                retailerCountry = country,
            ),
        )
    }

    class RetailerContext(
        val retailer: Retailer,
        val currency: CurrencyUnit,
        val isInternationalFreeShippingEligible: Boolean,
        val hasFirstOrderFreeShipping: Boolean,
        val insiderMembershipState: InsiderMembershipState,
        val isMobileApp: Boolean,
        val isMobileWeb: Boolean,
    )

    data class Lookups(
        val promoCollectionsByBrand: Map<Token<BRAND>, List<BrandPromoCollection>>,
        val faireFundedPromosByBrand: Map<Token<BRAND>, FaireFundedPromo>,
        val guaranteedFreeShippingThresholdsByBrand: Map<Token<BRAND>, FaireMoney?>,
        val insiderBrandBenefitsByBrandToken: Map<Token<BRAND>, InsiderBrandBenefits>,
    )
}
