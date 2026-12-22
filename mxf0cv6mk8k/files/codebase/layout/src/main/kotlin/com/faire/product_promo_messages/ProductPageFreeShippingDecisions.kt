package com.faire.product_promo_messages

import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import com.faire.shipments.InsiderFreeShippingDedupResolver.BrandDedup
import com.faire.shipments.PrefetchedFreeShippingInputs
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPageFreeShippingDecisions @Inject constructor(
    private val freeShippingService: FreeShippingService,
    private val settings: Settings,
    private val brandLowestTierFreeShippingPromoFetcher: BrandLowestTierFreeShippingPromoFetcher,
) {
    fun <T : Any> insiderMessageAfterDedup(retailer: Retailer, brand: Brand, insiderMessage: T): T? {
        return insiderMessage.takeUnless {
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(retailer, brand, freeShippingService)
        }
    }

    fun dedupByBrand(
        retailer: Retailer,
        brands: Set<Brand>,
        prefetchedInputs: PrefetchedFreeShippingInputs,
    ): Map<Token<BRAND>, BrandDedup> {
        return InsiderFreeShippingDedupResolver.dedupByBrand(
            retailer = retailer,
            brands = brands,
            freeShippingService = freeShippingService,
            prefetchedInputs = prefetchedInputs,
        )
    }

    fun <T : Any> insiderMessageAfterDedup(insiderMessage: T, dedup: BrandDedup?): T? {
        return insiderMessage.takeUnless { InsiderFreeShippingDedupResolver.shouldSuppressInsider(dedup) }
    }

    /**
     * Insider PDP banners use style to distinguish two builder paths in `CoreInsiderBrandLabelBuilder`:
     * REGULAR = universal framework banner, PROMO = verbose label. Only the universal banner suppresses the
     * international shipping and duties messages.
     */
    fun <T> visibleShippingAndDutiesMessages(shippingAndDutiesMessages: List<T>, insiderBannerStyle: Style?): List<T> {
        return if (insiderBannerStyle == Style.REGULAR) listOf() else shippingAndDutiesMessages
    }

    fun shouldHideGuaranteedFreeShipping(retailer: Retailer?, brand: Brand, hasInsiderPdpBanner: Boolean): Boolean {
        return retailer != null &&
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = retailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = hasInsiderPdpBanner,
                settings = settings,
            )
    }

    fun shouldHideGuaranteedFreeShipping(retailer: Retailer, dedup: BrandDedup?, hasInsiderPdpBanner: Boolean): Boolean {
        return InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
            retailer = retailer,
            dedup = dedup,
            hasInsiderPdpBanner = hasInsiderPdpBanner,
            settings = settings,
        )
    }

    fun shouldGenerateGuaranteedFreeShippingMessage(
        hasFreeShippingMessages: Boolean,
        faireFundedPromo: FaireFundedPromo?,
        hideGuaranteedFreeShipping: Boolean,
    ): Boolean {
        return !hasFreeShippingMessages && faireFundedPromo?.freeShipping != true && !hideGuaranteedFreeShipping
    }

    /**
     * Null when the brand offers promo free shipping below [guaranteedFreeShippingThreshold], so the page shows no
     * guaranteed free-shipping message.
     */
    fun guaranteedFreeShippingThresholdToShow(
        guaranteedFreeShippingThreshold: FaireMoney?,
        brandPromoFreeShippingMinimums: List<FaireMoney>,
    ): FaireMoney? {
        return guaranteedFreeShippingThreshold?.takeUnless { threshold ->
            brandLowestTierFreeShippingPromoFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(
                freeShippingMinimums = brandPromoFreeShippingMinimums,
                brandGuaranteedFreeShippingThresholdAmount = threshold,
            )
        }
    }

    fun freeShippingMinimum(brandPromos: List<BrandPromo>): FaireMoney? {
        return brandPromos
            .mapNotNull { promo -> promo.minimumAmount?.takeIf { promo.freeShipping == true && it.amountCents != null } }
            .minWithOrNull(compareBy { it.amountCents })
    }
}
