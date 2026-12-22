package com.faire.product_promo_messages

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Retailer
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import com.faire.shipments.InsiderFreeShippingDedupResolver.BrandDedup

/**
 * Whether a brand's own free-shipping promo text should be hidden from the PDP brand-promo banner because some
 * other free-shipping message already covers it.
 */
internal object BrandPromoFreeShippingSuppressionGate {
    fun shouldHide(
        hideBrandPromoFreeShippingRequested: Boolean,
        hasEffectiveFreeShippingMessages: Boolean,
        hasGuaranteedFreeShippingMessage: Boolean,
        retailer: Retailer?,
        brand: Brand,
        insiderBanner: InformationMessage?,
        freeShippingService: FreeShippingService,
    ): Boolean = shouldHide(
        hideBrandPromoFreeShippingRequested = hideBrandPromoFreeShippingRequested,
        hasEffectiveFreeShippingMessages = hasEffectiveFreeShippingMessages,
        hasGuaranteedFreeShippingMessage = hasGuaranteedFreeShippingMessage,
        retailer = retailer,
        insiderBannerStyle = insiderBanner?.style,
        insiderWinsRanking = { messagingRetailer ->
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                retailer = messagingRetailer,
                brand = brand,
                freeShippingService = freeShippingService,
            )
        },
        suppressesInsider = { messagingRetailer ->
            InsiderFreeShippingDedupResolver.shouldSuppressInsider(messagingRetailer, brand, freeShippingService)
        },
    )

    /**
     * [shouldHide] from the brand's [dedup] inputs, read in one batch for many brands. A null [dedup] means the
     * retailer has no Insider free shipping at the brand, so Insider cannot win the ranking there.
     */
    fun shouldHide(
        hideBrandPromoFreeShippingRequested: Boolean,
        hasEffectiveFreeShippingMessages: Boolean,
        hasGuaranteedFreeShippingMessage: Boolean,
        retailer: Retailer?,
        insiderBannerStyle: Style?,
        dedup: BrandDedup?,
    ): Boolean = shouldHide(
        hideBrandPromoFreeShippingRequested = hideBrandPromoFreeShippingRequested,
        hasEffectiveFreeShippingMessages = hasEffectiveFreeShippingMessages,
        hasGuaranteedFreeShippingMessage = hasGuaranteedFreeShippingMessage,
        retailer = retailer,
        insiderBannerStyle = insiderBannerStyle,
        insiderWinsRanking = { InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(dedup) },
        suppressesInsider = { InsiderFreeShippingDedupResolver.shouldSuppressInsider(dedup) },
    )

    private fun shouldHide(
        hideBrandPromoFreeShippingRequested: Boolean,
        hasEffectiveFreeShippingMessages: Boolean,
        hasGuaranteedFreeShippingMessage: Boolean,
        retailer: Retailer?,
        insiderBannerStyle: Style?,
        insiderWinsRanking: (Retailer) -> Boolean,
        suppressesInsider: (Retailer) -> Boolean,
    ): Boolean {
        if (hideBrandPromoFreeShippingRequested) return true
        if (hasEffectiveFreeShippingMessages) return true
        if (hasGuaranteedFreeShippingMessage) return true
        if (retailer != null && insiderWinsRanking(retailer)) return true
        return shouldHideForUniversalInsiderBanner(retailer, insiderBannerStyle, suppressesInsider)
    }

    /**
     * PROMO-style verbose labels must not hide brand promos; only the REGULAR universal banner does.
     */
    private fun shouldHideForUniversalInsiderBanner(
        retailer: Retailer?,
        insiderBannerStyle: Style?,
        suppressesInsider: (Retailer) -> Boolean,
    ): Boolean {
        if (insiderBannerStyle != Style.REGULAR) return false
        val messagingRetailer = retailer ?: return false
        messagingRetailer.token?.toToken<RETAILER>() ?: return false
        if (messagingRetailer.hasActiveInsiderMembership()) return true
        return !suppressesInsider(messagingRetailer)
    }
}
