package com.faire.brand.header

import com.faire.brand.FreeShippingBrandInfoTextResolver
import com.faire.brand.banner.BrandRefinementPromoIconResolver
import com.faire.brand.header.producer_qualifiers.CanMessageBrand
import com.faire.brand.header.producer_qualifiers.DisplayedBrandMinimum
import com.faire.brand.header.producer_qualifiers.HasCurrentOrUpcomingMarketPromotion
import com.faire.brand.header.producer_qualifiers.IsApparelBrand
import com.faire.brand.header.producer_qualifiers.IsFollowing
import com.faire.brand.header.producer_qualifiers.OrderMinimumText
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.shared.producer_qualifiers.HasPreviousOrders
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.brand_view.BrandViewHeaderResponse.HeaderBanner
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.getBasedInDisplayValue
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandReviewsSummary
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.MarketListBanner
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.ShippingDetails
import com.faire.proto.data.SlateTextElement
import com.faire.proto.samples.BrandSampleProgram
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderResponseProducer @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val brandRefinementPromoIconResolver: BrandRefinementPromoIconResolver,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        brandReviewSummary: BrandReviewsSummary?,
        @CanMessageBrand canMessageBrand: Boolean,
        @HasCurrentOrUpcomingMarketPromotion hasCurrentOrUpcomingMarketPromotion: Boolean,
        @HasPreviousOrders hasPreviousOrders: Boolean,
        @IsApparelBrand isApparelBrand: Boolean,
        @IsFollowing isFollowing: Boolean,
        @OrderMinimumText orderMinimumText: String?,
        @DisplayedBrandMinimum displayedBrandMinimum: FaireMoney?,
        shippingDetails: ShippingDetails?,
        tags: List<HeaderTag>,
        brandSampleProgram: BrandSampleProgram?,
        promoDisplayTexts: List<PromoDisplayText>,
        evergreenFreeShippingDisplayInfo: PromoDisplayInfo?,
        leadingBrandInfoTexts: List<SlateTextElement>,
        headerBanner: HeaderBanner?,
        marketListBanner: MarketListBanner?,
        sessionData: SessionData,
    ): BrandViewHeaderResponse {
        val evergreenFreeShippingInfo = evergreenFreeShippingInfoForHeader(
            evergreenFreeShippingDisplayInfo = evergreenFreeShippingDisplayInfo,
            promoDisplayTexts = promoDisplayTexts,
        )
        val freeShippingBrandInfoText = FreeShippingBrandInfoTextResolver.resolve(
            stringTranslator = stringTranslator,
            evergreenFreeShippingInfo = evergreenFreeShippingInfo,
            textStyleType = BrandViewHeaderPlatformTextStyleResolver.forRequest(actionScopedRequestInformation.getIfInScope()),
            applyEmphasis = false,
        )
        return BrandViewHeaderResponse(
            brandToken = brand.token,
            brandName = brand.name,
            avatarImage = brand.profileImage,
            coverImage = brand.bannerImage,
            orderMinimumText = orderMinimumText,
            minimumOrderAmount = displayedBrandMinimum,
            locationText = brand.getBasedInDisplayValue(stringTranslator),
            shippingDetails = shippingDetails,
            tags = tags,
            hasPreviousOrders = hasPreviousOrders,
            isTopShop = brand.isTopShop,
            isFollowing = isFollowing,
            brandReviewsSummary = brandReviewSummary,
            canMessageBrand = canMessageBrand,
            hasCurrentOrUpcomingMarketPromotion = hasCurrentOrUpcomingMarketPromotion,
            brandSampleProgram = brandSampleProgram,
            isApparelBrand = isApparelBrand,
            ownerFirstName = brand.ownerFirstName,
            vacationStartDate = brand.vacationStartDate,
            vacationEndDate = brand.vacationEndDate,
            vacationBannerText = brand.vacationBannerText,
            promoDisplayTexts = brandRefinementPromoIconResolver.resolve(promoDisplayTexts, sessionData),
            freeShippingBrandInfoText = freeShippingBrandInfoText,
            insiderFreeShippingBrandInfoText = freeShippingBrandInfoText.takeIf {
                evergreenFreeShippingInfo?.type in setOf(INSIDER_UPSELL_LABEL, INSIDER_ELIGIBLE)
            },
            nonInsiderFreeShippingBrandInfoText = freeShippingBrandInfoText.takeIf {
                evergreenFreeShippingInfo?.type == GUARANTEED_FREE_SHIPPING_THRESHOLD
            },
            leadingBrandInfoTexts = leadingBrandInfoTexts,
            bannerHeader = headerBanner,
            marketListBanner = marketListBanner,
        )
    }
}

private fun evergreenFreeShippingInfoForHeader(
    evergreenFreeShippingDisplayInfo: PromoDisplayInfo?,
    promoDisplayTexts: List<PromoDisplayText>,
): PromoDisplayInfo? {
    val hasGuaranteedFreeShippingPromoCard = promoDisplayTexts.any { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
    return evergreenFreeShippingDisplayInfo.takeUnless {
        hasGuaranteedFreeShippingPromoCard && it?.type == GUARANTEED_FREE_SHIPPING_THRESHOLD
    }
}
