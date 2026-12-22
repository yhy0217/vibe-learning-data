package com.faire.carts.v2

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.isZero
import com.faire.core.money.minus
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import com.faire.retailers.insider.CoreInsiderUiUtils
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_KEY_ICON_URL
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129
import com.faire.retailers.insider.InsiderPaletteSwapStringKeys
import com.faire.retailers.insider.InsiderSettingV2.INSIDER_SURFACE_COLOR
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DECORATED_TITLE_SUFFIX_COLOUR = "#154548"

@Singleton
internal class InsiderInactiveCartUpsellMessageBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val coreInsiderUiUtils: CoreInsiderUiUtils,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val paletteSwapStringKeys: InsiderPaletteSwapStringKeys,
) {
    fun buildEligibleUserMessage(
        freeShipping: Boolean,
        freeDuties: Boolean,
        eligibleMembership: Membership?,
        hasFaireDirectFreeShipping: Boolean,
        freeDutiesWithThreshold: Boolean,
        freeShippingWithThreshold: Boolean,
        insiderThresholdValue: FaireMoney,
        thresholdValueFormatted: String?,
        brandOrderTotal: FaireMoney,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
        hasInsiderWaivedThresholdOffer: Boolean = false,
        waivedThresholdAmountFormatted: String? = null,
    ): InformationMessage? {
        if (!freeShipping && !freeShippingWithThreshold) return null

        if (eligibleMembership == null) return null

        val trialLengthFormattingData = coreInsiderUiUtils.getTrialLengthFormattingData(eligibleMembership)

        if (hasInsiderWaivedThresholdOffer) {
            val waivedThresholdMessage = buildWaivedThresholdOfferMessageForEligibleRetailer(
                waivedThresholdAmountFormatted,
            )
            if (waivedThresholdMessage != null) {
                return waivedThresholdMessage
            }
        }

        if (freeShippingWithThreshold) {
            return thresholdValueFormatted?.let { formattedThresholdValue ->
                buildEligibleUserMessageThreshold(
                    freeDutiesWithThreshold = freeDutiesWithThreshold,
                    hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                    insiderThresholdValue = insiderThresholdValue,
                    thresholdValueFormatted = formattedThresholdValue,
                    brandOrderTotal = brandOrderTotal,
                    trialLengthFormattingData = trialLengthFormattingData,
                    openingOrderDiscountPercent = openingOrderDiscountPercent,
                    isWaivedThreshold = isWaivedThreshold,
                )
            }
        }

        if (hasFaireDirectFreeShipping && !freeDuties) {
            return null
        }

        val shouldFormatAsDays = trialLengthFormattingData.shouldFormatAsDays
        val trialLengthShown = trialLengthFormattingData.trialLengthShown
        val stringKey = when {
            shouldFormatAsDays && freeDuties ->
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping_and_duties.nux.days")
            shouldFormatAsDays ->
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping.nux.days")
            freeDuties ->
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping_and_duties.nux.months")
            else -> paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping.nux.months")
        }

        return InformationMessage(
            label = getInsiderLabel(freeDuties = freeDuties, openingOrderDiscountPercent = openingOrderDiscountPercent),
            type = INSIDER_UPSELL,
            text = stringTranslator.get(stringKey, trialLengthShown),
        )
    }

    fun buildFaireSourceUpsellText(
        membershipState: Retailer.InsiderMembershipState,
        eligibleMembership: Membership?,
    ): String {
        if (membershipState != ELIGIBLE || eligibleMembership == null) {
            return stringTranslator.get(
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.faire_source"),
            )
        }

        val trialLengthFormattingData = coreInsiderUiUtils.getTrialLengthFormattingData(eligibleMembership)
        return if (trialLengthFormattingData.shouldFormatAsDays) {
            stringTranslator.get(
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.faire_source.nux.days"),
                trialLengthFormattingData.trialLengthShown,
            )
        } else {
            stringTranslator.get(
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.faire_source.nux.months"),
                trialLengthFormattingData.trialLengthShown,
            )
        }
    }

    private fun buildEligibleUserMessageThreshold(
        freeDutiesWithThreshold: Boolean,
        hasFaireDirectFreeShipping: Boolean,
        insiderThresholdValue: FaireMoney,
        thresholdValueFormatted: String,
        brandOrderTotal: FaireMoney,
        trialLengthFormattingData: CoreInsiderUiUtils.MembershipTrialLengthFormattingData,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
    ): InformationMessage? {
        if (hasFaireDirectFreeShipping && !freeDutiesWithThreshold) {
            return null
        }

        val remainingValue = (insiderThresholdValue - brandOrderTotal).coerceAtLeast(0)
        val thresholdValueMet = remainingValue.isZero()
        val remainingValueFormatted = moneyFormatter.format(remainingValue, showCents = MoneyFormatter.ShowCents.NONZERO)

        val stringKeyPrefix = when {
            freeDutiesWithThreshold && thresholdValueMet ->
                "cart.insider_upsell_banner.free_shipping_and_duties.threshold_met.nux"

            freeDutiesWithThreshold && !thresholdValueMet ->
                "cart.insider_upsell_banner.free_shipping_and_duties.threshold_unmet.nux"

            thresholdValueMet ->
                "cart.insider_upsell_banner.free_shipping.threshold_met.nux"

            else ->
                "cart.insider_upsell_banner.free_shipping.threshold_unmet.nux"
        }

        val shouldFormatAsDays = trialLengthFormattingData.shouldFormatAsDays
        val trialLengthShown = trialLengthFormattingData.trialLengthShown
        val stringKeySuffix = if (shouldFormatAsDays) {
            "days"
        } else {
            "months"
        }
        val stringKey = paletteSwapStringKeys.forTintedSurface("$stringKeyPrefix.$stringKeySuffix")

        val messageText = if (thresholdValueMet) {
            stringTranslator.get(stringKey, trialLengthShown)
        } else {
            stringTranslator.get(stringKey, remainingValueFormatted, trialLengthShown)
        }

        return InformationMessage(
            label = getInsiderLabel(
                freeDuties = freeDutiesWithThreshold,
                thresholdValueFormatted = thresholdValueFormatted,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                isWaivedThreshold = isWaivedThreshold,
            ),
            text = messageText,
            type = INSIDER_UPSELL,
            hasWaivedThreshold = (isWaivedThreshold && shouldUseLongFormLabels()).takeIf { it },
        )
    }

    fun buildChurnedUserMessage(
        freeShipping: Boolean,
        freeDuties: Boolean,
        eligibleMembership: Membership?,
        hasFaireDirectFreeShipping: Boolean,
        freeDutiesWithThreshold: Boolean,
        freeShippingWithThreshold: Boolean,
        insiderThresholdValue: FaireMoney,
        brandOrderTotal: FaireMoney,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
    ): InformationMessage? {
        return when {
            // If retailer does not have free shipping on the brand, we don't show the message
            // (Assuming free duty is also unavailable)
            !freeShipping && !freeShippingWithThreshold -> null
            eligibleMembership == null -> null
            freeShippingWithThreshold -> buildChurnedUserMessageThreshold(
                freeDutiesWithThreshold = freeDutiesWithThreshold,
                hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                insiderThresholdValue = insiderThresholdValue,
                brandOrderTotal = brandOrderTotal,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                isWaivedThreshold = isWaivedThreshold,
            )
            hasFaireDirectFreeShipping && !freeDuties -> null
            freeDuties -> InformationMessage(
                label = getInsiderLabel(freeDuties = true, openingOrderDiscountPercent = openingOrderDiscountPercent),
                text = stringTranslator.get(
                    paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping_and_duties.churned"),
                ),
                type = INSIDER_UPSELL,
            )
            else -> InformationMessage(
                label = getInsiderLabel(freeDuties = false, openingOrderDiscountPercent = openingOrderDiscountPercent),
                text = stringTranslator.get(
                    paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping.churned"),
                ),
                type = INSIDER_UPSELL,
            )
        }
    }

    private fun buildChurnedUserMessageThreshold(
        freeDutiesWithThreshold: Boolean,
        hasFaireDirectFreeShipping: Boolean,
        insiderThresholdValue: FaireMoney,
        brandOrderTotal: FaireMoney,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
    ): InformationMessage? {
        if (hasFaireDirectFreeShipping && !freeDutiesWithThreshold) {
            return null
        }

        val remainingValue = (insiderThresholdValue - brandOrderTotal).coerceAtLeast(0)
        val thresholdValueMet = remainingValue.isZero()
        val thresholdValueFormatted = moneyFormatter.format(
            insiderThresholdValue,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )

        val stringKey = when {
            freeDutiesWithThreshold && thresholdValueMet ->
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping_and_duties.threshold_met.churned")

            freeDutiesWithThreshold && !thresholdValueMet ->
                "cart.insider_upsell_banner.free_shipping_and_duties.threshold_unmet.churned"

            thresholdValueMet ->
                paletteSwapStringKeys.forTintedSurface("cart.insider_upsell_banner.free_shipping.threshold_met.churned")

            else ->
                "cart.insider_upsell_banner.free_shipping.threshold_unmet.churned"
        }

        val messageText = if (thresholdValueMet) {
            stringTranslator.get(stringKey, thresholdValueFormatted)
        } else {
            val remainingValueFormatted = moneyFormatter.format(remainingValue, showCents = MoneyFormatter.ShowCents.NONZERO)
            stringTranslator.get(stringKey, remainingValueFormatted)
        }

        return InformationMessage(
            label = getInsiderLabel(
                freeDuties = freeDutiesWithThreshold,
                thresholdValueFormatted = thresholdValueFormatted,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                isWaivedThreshold = isWaivedThreshold,
            ),
            text = messageText,
            type = INSIDER_UPSELL,
            hasWaivedThreshold = (isWaivedThreshold && shouldUseLongFormLabels()).takeIf { it },
        )
    }

    fun buildPausedUserMessage(
        freeShipping: Boolean,
        freeDuties: Boolean,
        hasFaireDirectFreeShipping: Boolean,
        freeDutiesWithThreshold: Boolean,
        freeShippingWithThreshold: Boolean,
        insiderThresholdValue: FaireMoney,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
    ): InformationMessage? {
        if (!freeShipping && !freeShippingWithThreshold) return null

        if (freeShippingWithThreshold) {
            return buildPausedUserMessageThreshold(
                freeDutiesWithThreshold = freeDutiesWithThreshold,
                hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                insiderThresholdValue = insiderThresholdValue,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                isWaivedThreshold = isWaivedThreshold,
            )
        }

        if (hasFaireDirectFreeShipping && !freeDuties) {
            return null
        }

        val text = if (freeDuties) {
            stringTranslator.get("cart.insider_upsell_banner.profitability_xb_text")
        } else {
            stringTranslator.get("cart.insider_upsell_banner.profitability_free_shipping")
        }

        return InformationMessage(
            label = getInsiderLabel(freeDuties = freeDuties, openingOrderDiscountPercent = openingOrderDiscountPercent),
            text = text,
            type = INSIDER_UPSELL,
        )
    }

    private fun buildPausedUserMessageThreshold(
        freeDutiesWithThreshold: Boolean,
        hasFaireDirectFreeShipping: Boolean,
        insiderThresholdValue: FaireMoney,
        openingOrderDiscountPercent: Long?,
        isWaivedThreshold: Boolean = false,
    ): InformationMessage? {
        if (hasFaireDirectFreeShipping && !freeDutiesWithThreshold) {
            return null
        }

        val thresholdValueFormatted = moneyFormatter.format(
            insiderThresholdValue,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )

        val textStringKey = when {
            hasFaireDirectFreeShipping && freeDutiesWithThreshold ->
                "cart.insider_information_message_upsell.faire_direct_and_duties"

            freeDutiesWithThreshold ->
                "cart.insider_information_message_upsell.free_shipping_and_duties"

            else ->
                "cart.insider_information_message_upsell.free_shipping"
        }

        return InformationMessage(
            label = getInsiderLabel(
                freeDuties = freeDutiesWithThreshold,
                thresholdValueFormatted = thresholdValueFormatted,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                isWaivedThreshold = isWaivedThreshold,
            ),
            text = stringTranslator.get(textStringKey, thresholdValueFormatted),
            type = INSIDER_UPSELL,
            hasWaivedThreshold = (isWaivedThreshold && shouldUseLongFormLabels()).takeIf { it },
        )
    }

    private fun getInsiderLabel(
        freeDuties: Boolean,
        thresholdValueFormatted: String? = null,
        openingOrderDiscountPercent: Long? = null,
        isWaivedThreshold: Boolean = false,
    ): String {
        val useLongFormLabels = shouldUseLongFormLabels()
        val hasThreshold = thresholdValueFormatted != null
        val hasMaoo = openingOrderDiscountPercent != null

        return when {
            useLongFormLabels && isWaivedThreshold && hasThreshold && freeDuties ->
                stringTranslator.get(
                    "cart.insider_label.free_shipping_and_duties_waived_threshold_with_insider",
                    thresholdValueFormatted,
                )
            useLongFormLabels && isWaivedThreshold && hasThreshold ->
                stringTranslator.get(
                    "cart.insider_label.free_shipping_waived_threshold_with_insider",
                    thresholdValueFormatted,
                )
            useLongFormLabels && hasThreshold && freeDuties && hasMaoo ->
                stringTranslator.get(
                    "insider_messaging.insider_free_shipping_and_duties_threshold.opening_order.nux",
                    thresholdValueFormatted,
                    openingOrderDiscountPercent,
                )
            useLongFormLabels && hasThreshold && hasMaoo ->
                stringTranslator.get(
                    "insider_messaging.insider_free_shipping_threshold.opening_order.nux",
                    thresholdValueFormatted,
                    openingOrderDiscountPercent,
                )
            useLongFormLabels && hasThreshold && freeDuties ->
                stringTranslator.get("brand_page.insider.nux.free_duties.threshold.eligible.title", thresholdValueFormatted)
            useLongFormLabels && hasThreshold ->
                stringTranslator.get("insider_messaging.insider_free_shipping_threshold.nux", thresholdValueFormatted)
            useLongFormLabels && freeDuties && hasMaoo ->
                stringTranslator.get(
                    "insider_messaging.insider_free_shipping_and_duties.opening_order.tile.nux",
                    openingOrderDiscountPercent,
                )
            useLongFormLabels && hasMaoo ->
                stringTranslator.get(
                    "insider_messaging.insider_free_shipping.opening_order.tile.nux",
                    openingOrderDiscountPercent,
                )
            useLongFormLabels && freeDuties ->
                stringTranslator.get("insider_messaging.insider_free_shipping_and_duties.nux")
            useLongFormLabels ->
                stringTranslator.get("insider_messaging.insider_free_shipping.nux")
            hasThreshold && freeDuties && hasMaoo ->
                stringTranslator.get(
                    "cart.insider_label.free_shipping_and_duties_threshold_maoo",
                    thresholdValueFormatted,
                    openingOrderDiscountPercent,
                )
            hasThreshold && hasMaoo ->
                stringTranslator.get(
                    "cart.insider_label.free_shipping_threshold_maoo",
                    thresholdValueFormatted,
                    openingOrderDiscountPercent,
                )
            hasThreshold && freeDuties ->
                stringTranslator.get("cart.insider_label.free_shipping_and_duties_threshold", thresholdValueFormatted)
            hasThreshold ->
                stringTranslator.get("cart.insider_label.free_shipping_threshold", thresholdValueFormatted)
            freeDuties && hasMaoo ->
                stringTranslator.get("cart.insider_label.free_shipping_and_duties_maoo", openingOrderDiscountPercent)
            hasMaoo ->
                stringTranslator.get("cart.insider_label.free_shipping_maoo", openingOrderDiscountPercent)
            freeDuties ->
                stringTranslator.get("cart.insider_label.free_shipping_and_duties")
            else ->
                stringTranslator.get("cart.insider_label.free_shipping")
        }
    }

    private fun buildWaivedThresholdOfferMessageForEligibleRetailer(
        waivedThresholdAmountFormatted: String?,
    ): InformationMessage? {
        if (waivedThresholdAmountFormatted == null) return null

        val identifier = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return null

        val isHtmlTitleEnabled = settings.get(identifier, INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129)
        val message = if (isHtmlTitleEnabled) {
            InformationMessage(
                type = INSIDER_UPSELL,
                title = stringTranslator.get(
                    "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html",
                    waivedThresholdAmountFormatted,
                ),
                titleColor = DECORATED_TITLE_SUFFIX_COLOUR,
                text = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.text"),
                hasWaivedThreshold = true,
            )
        } else {
            InformationMessage(
                type = INSIDER_UPSELL,
                title = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title"),
                titleColor = DECORATED_TITLE_SUFFIX_COLOUR,
                decoratedTitleSuffix = stringTranslator.get(
                    "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.suffix",
                    waivedThresholdAmountFormatted,
                ),
                decoratedTitleSuffixColor = DECORATED_TITLE_SUFFIX_COLOUR,
                text = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.text"),
            )
        }

        val label = if (isHtmlTitleEnabled) {
            stringTranslator.get(
                "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html",
                waivedThresholdAmountFormatted,
            )
        } else {
            null
        }

        return message.copy(
            label = label,
            backgroundColor = settings.get(INSIDER_SURFACE_COLOR),
            ctaText = stringTranslator.get("cart.insider_upsell_banner.cta_text_eligible.nux"),
            helpLink = coreInsiderUiUtils.getEnrolmentCtaUrl(INSIDER_UPSELL),
            iconUrl = settings.get(INSIDER_KEY_ICON_URL),
            position = Position.BOTTOM,
        )
    }

    private fun shouldUseLongFormLabels(): Boolean = !isMobileWebOrApp()

    private fun isMobileWebOrApp(): Boolean {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        return requestInformation?.let { info ->
            info.isMobileApp ||
                info.userAgent?.getMobileOperatingSystemIfExists() != null
        } ?: false
    }
}
