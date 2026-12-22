package com.faire.brand

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.NOT_ELIGIBLE
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.fromRetailer
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import com.faire.shipments.InsiderFreeShippingDedupResolver
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandPageFreeShippingDataFetcher @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher,
    private val shippingAddressResolver: ShippingAddressResolver,
    private val brandShippingZoneFetcher: BrandShippingZoneFetcher,
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val lowestTierFreeShippingPromoFetcher: BrandLowestTierFreeShippingPromoFetcher,
    private val moneyChanger: MoneyChanger,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
) {
    fun getFreeShippingData(
        brand: Brand,
        retailer: Retailer?,
        faireFundedPromosHaveNewArrivalFreeShipping: Boolean,
    ): BrandPageFreeShippingData {
        val brandToken = brand.token!!.toToken<BRAND>()
        val retailerToken = retailer?.token?.toToken<RETAILER>()

        val appendFreeShippingThresholdForBrandPage = if (retailer != null) {
            settings.get(
                identifier = sessionDataProvider.getOrThrow(),
                setting = APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2,
            )
        } else {
            false
        }

        val hasFaireDirect = retailerToken?.let {
            faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(brandToken, retailerToken)
        } ?: false

        val freeShippingInfo = if (!hasFaireDirect && !faireFundedPromosHaveNewArrivalFreeShipping) {
            generateFreeShippingInfo(brand, retailer)
        } else {
            null
        }

        return BrandPageFreeShippingData(
            hasFaireDirect = hasFaireDirect,
            appendFreeShippingThresholdToMessage = appendFreeShippingThresholdForBrandPage,
            freeShippingInfo = freeShippingInfo,
        )
    }

    fun getFreeShippingPromoDisplayInfo(
        brandName: String,
        retailer: Retailer?,
        freeShippingInfo: BrandPageFreeShippingInfo,
        insiderBrandBenefit: ApplicableMembershipBenefits?,
    ): PromoDisplayInfo? {
        if (!showFreeShippingPromo(retailer, insiderBrandBenefit)) return null

        val guaranteedFreeShippingDescription = stringTranslator.get(
            "brand_view.shipping_details.modal.guaranteed_free_shipping_description",
            brandName,
            freeShippingInfo.freeShippingThreshold,
        )

        val title = guaranteedFreeShippingCardTitle(freeShippingInfo.freeShippingThreshold)

        return CondensedModalActionDisplayInfo(
            title = title,
            promoModalDetails = PromoModalDetails(
                title = title,
                description = guaranteedFreeShippingDescription,
                details = listOf(),
            ),
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            ctaText = null,
        )
    }

    fun getGuaranteedFreeShippingPromoCard(
        retailer: Retailer?,
        freeShippingInfo: BrandPageFreeShippingInfo,
        insiderBrandBenefit: ApplicableMembershipBenefits?,
    ): PromoDisplayInfo? {
        if (!showFreeShippingPromo(retailer, insiderBrandBenefit)) return null

        return CondensedNoActionDisplayInfo(
            title = guaranteedFreeShippingCardTitle(freeShippingInfo.freeShippingThreshold),
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            icon = guaranteedFreeShippingPromoCardIcon(),
            hasPaletteSwapPromoCardIcon = true,
        )
    }

    fun getInsiderFreeShipping(
        brandToken: Token<BRAND>,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): Boolean {
        return retailer != null
            && insiderMembershipStateService.hasActiveMembership(
                retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
                considerEligibleAsActive = false,
            )
            && insiderBrandBenefits[brandToken]?.hasAnyFreeShipping() == true
    }

    private fun generateFreeShippingInfo(
        brand: Brand,
        retailer: Retailer?,
    ): BrandPageFreeShippingInfo? {
        if (retailer == null) return null
        val shippingAddress = shippingAddressResolver.resolveAddress(retailer)

        val guaranteedFreeShippingThreshold = brandShippingZoneFetcher.getGuaranteedFreeShippingZoneMinAmount(
            brandToken = brand.token!!.toToken(),
            shippingAddress = shippingAddress,
        )
        val brandPromoCollections = retailer.token?.let {
            brandPromoCollectionFetcher
                .getExposedEligiblePromotionsForBrandAndRetailer(brand.token!!.toToken(), retailer.token?.toToken())
        } ?: listOf()
        val hasLowerTierBrandPromoFreeShipping = lowestTierFreeShippingPromoFetcher
            .hasLowerBrandPromoFreeShippingThanFreeShippingThreshold(
                brandPromoCollections = brandPromoCollections,
                guaranteedFreeShippingThreshold = guaranteedFreeShippingThreshold,
            )

        return if (!hasLowerTierBrandPromoFreeShipping && guaranteedFreeShippingThreshold != null) {
            val retailerFreeShippingThreshold = moneyChanger.convert(
                money = guaranteedFreeShippingThreshold,
                currency = userSessionCurrencyProvider.get(),
            )
            val freeShippingThresholdFormatted = moneyFormatter.format(retailerFreeShippingThreshold, showCents = NEVER)
            BrandPageFreeShippingInfo(freeShippingThresholdFormatted, shippingAddress)
        } else {
            null
        }
    }

    private fun showFreeShippingPromo(
        retailer: Retailer?,
        insiderBrandBenefit: ApplicableMembershipBenefits?,
    ): Boolean {
        if (retailer == null) return false
        if (InsiderFreeShippingDedupResolver.excludeGuaranteedFreeShippingFromDedup(settings)) {
            return true
        }
        val hasInsiderFreeShipping = hasEligibleOrActiveInsiderFreeShipping(retailer, insiderBrandBenefit)
        val membershipState = insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer)
        return membershipState == NOT_ELIGIBLE || !hasInsiderFreeShipping
    }

    private fun hasEligibleOrActiveInsiderFreeShipping(
        retailer: Retailer?,
        insiderBrandBenefit: ApplicableMembershipBenefits?,
    ): Boolean {
        return retailer != null
            && insiderMembershipStateService.hasActiveMembership(
                retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
                considerEligibleAsActive = true,
            )
            && insiderBrandBenefit?.hasAnyFreeShipping() == true
    }

    private fun guaranteedFreeShippingCardTitle(freeShippingThreshold: String): String {
        return stringTranslator.get(
            "brand_view.guaranteed_free_shipping_threshold.short_title",
            freeShippingThreshold,
        )
    }

    private fun guaranteedFreeShippingPromoCardIcon(): FaireIcon {
        val isInsiderPaletteSwapEnabled =
            sessionDataProvider.get()?.let { RetailerSessionData.fromSessionData(it) }?.let {
                settings.get(it, INSIDER_PALETTE_SWAP_XP_261202)
            } == true
        return if (isInsiderPaletteSwapEnabled) {
            GFS_PROMO_CARD_ICON_PALETTE_SWAP
        } else {
            GFS_PROMO_CARD_ICON
        }
    }
}

private val GFS_PROMO_CARD_ICON = FaireIcon(
    type = FaireIcon.Type.BOOKMARK_TAG,
    colorToken = ColorTokenKey.DECORATIVE_ICON_30,
    backgroundColorToken = ColorTokenKey.DECORATIVE_TINT_30,
)

private val GFS_PROMO_CARD_ICON_PALETTE_SWAP = FaireIcon(
    type = FaireIcon.Type.BOOKMARK_TAG,
    colorToken = ColorTokenKey.CORE_ICON_PRIMARY,
    backgroundColorToken = ColorTokenKey.PROGRAM_SURFACE_PROMOTION_SECONDARY,
)
