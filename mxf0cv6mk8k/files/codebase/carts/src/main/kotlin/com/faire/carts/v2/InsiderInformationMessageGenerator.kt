package com.faire.carts.v2

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToPercentageLong
import com.faire.common.mapNotNullValues
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.compareTo
import com.faire.core.money.isNonZero
import com.faire.core.money.isZero
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.protos.getEffectiveThresholdAmount
import com.faire.core.protos.getWaivedMinimumOrderAmountForOpeningOrder
import com.faire.core.protos.hasAnyFreeDuties
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.protos.hasEffectiveThresholdFreeShipping
import com.faire.core.protos.hasThresholdFreeDuties
import com.faire.core.protos.hasThresholdFreeShipping
import com.faire.core.protos.hasUnconditionalFreeDuties
import com.faire.core.protos.hasUnconditionalFreeShipping
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.ALWAYS
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingStatusResponse
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.CHURNED
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import com.faire.proto.data.Retailer.InsiderMembershipState.NOT_ELIGIBLE
import com.faire.proto.data.Retailer.InsiderMembershipState.PAUSED
import com.faire.proto.data.Retailer.InsiderMembershipState.UNPAID
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.CoreInsiderMembershipStateService.Companion.ELIGIBLE_INSIDER_UPSELL_BANNER_MEMBERSHIP_STATES
import com.faire.retailers.insider.CoreInsiderUiUtils
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_KEY_ICON_URL
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129
import com.faire.retailers.insider.InsiderMessageBannerFactory
import com.faire.retailers.insider.InsiderSettingV2.INSIDER_SURFACE_COLOR
import com.faire.settings.FulfilledByFaireSetting.ENABLE_INSIDER_UPSELL_UPDATES_261124
import com.faire.settings.Settings
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val DECORATED_TITLE_SUFFIX_COLOUR = "#154548"
private const val UNDER_THRESHOLD_TEXT_COLOUR = "#36676A"
private const val PALETTE_SWAP_UNDER_THRESHOLD_TEXT_COLOUR = "#161616"
private val WAIVED_THRESHOLD_MARKUP = Regex("""\h*<s>.*?</s>""")

@Singleton
internal class InsiderInformationMessageGenerator @Inject constructor(
    private val coreInsiderMembershipStateService: CoreInsiderMembershipStateService,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
    private val coreInsiderUiUtils: CoreInsiderUiUtils,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val coreInsiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val moneyChanger: MoneyChanger,
    private val freeShippingChecker: FreeShippingChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val brandMinimums: BrandMinimums,
    private val cartBrandLoader: CartBrandLoader,
    private val inactiveCartUpsellMessageBuilder: InsiderInactiveCartUpsellMessageBuilder,
    private val bannerFactory: InsiderMessageBannerFactory,
) {

    fun buildCartRedesignMessages(
        retailer: CartRetailer,
        applicableInsiderBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandToItemTotal: Map<Token<BRAND>, FaireMoney>,
        currencyUnit: CurrencyUnit,
        hasInsiderWaivedThresholdOffer: Boolean,
        brandsWithStaticInsiderThreshold: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, InformationMessage> {
        val membershipState = coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
            retailer.token,
            retailer.insiderMemberships,
        )

        if (membershipState != ACTIVE) return mapOf()

        val brandTokens = applicableInsiderBenefits.keys
        val brandMinimumsByBrand = getBrandMinimums(retailer, brandTokens, currencyUnit)

        return applicableInsiderBenefits.mapNotNullValues { (brandToken, benefits) ->
            buildRedesignMessageForBrand(
                benefits = benefits,
                brandOrderTotal = brandToItemTotal[brandToken] ?: moneyOf(0L, currencyUnit),
                brandMinimum = brandMinimumsByBrand[brandToken],
                currencyUnit = currencyUnit,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                showStaticThreshold = brandToken in brandsWithStaticInsiderThreshold,
            )
        }
    }

    /**
     * Generates a single Insider upsell InformationMessage for a multi-brand cart (e.g. Faire Source),
     * built from benefits shared across all brands (see [InsiderBenefitsAggregator] for the resolution
     * rules and when this returns null).
     */
    fun buildAggregatedCartInformationMessage(
        retailer: CartRetailer,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandDirectFreeShipping: Map<Token<BRAND>, Boolean>,
        aggregateTotal: FaireMoney,
        faireSourceMinimumOrderAmount: FaireMoney,
        currencyUnit: CurrencyUnit,
        hasInsiderWaivedThresholdOffer: Boolean,
    ): InformationMessage? {
        val benefits = InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(applicableBenefitsByBrand.values.toList()) ?: return null
        val hasFdFreeShippingAllBrands = brandDirectFreeShipping.values.all { it }
        val isRedesignMessagesEnabled = retailer.toInsiderFreeShippingCheckerRetailer().hasActiveMembership()

        return if (isRedesignMessagesEnabled) {
            buildRedesignMessageForBrand(
                benefits = benefits,
                brandOrderTotal = aggregateTotal,
                brandMinimum = faireSourceMinimumOrderAmount,
                currencyUnit = currencyUnit,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                showStaticThreshold = false,
            )
        } else {
            val membershipState = coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
                retailer.token,
                retailer.insiderMemberships,
            )
            buildStandardMessageForBrand(
                retailer = retailer,
                benefits = benefits,
                orderTotal = aggregateTotal,
                brandMinimum = faireSourceMinimumOrderAmount,
                hasFaireDirectFreeShipping = hasFdFreeShippingAllBrands,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                membershipState = membershipState,
                currencyUnit = userSessionCurrencyProvider.get(retailer.toRetailerSessionInfo()),
                showStaticThreshold = false,
                isFaireSourceCart = true,
            )
        }
    }

    private fun buildRedesignMessageForBrand(
        benefits: ApplicableMembershipBenefits,
        brandOrderTotal: FaireMoney,
        brandMinimum: FaireMoney?,
        currencyUnit: CurrencyUnit,
        hasInsiderWaivedThresholdOffer: Boolean,
        showStaticThreshold: Boolean,
    ): InformationMessage? {
        val waivedThreshold = benefits.getWaivedMinimumOrderAmountForOpeningOrder()
            ?.let { moneyChanger.convert(it, currencyUnit) }
        val hasWaivedThresholdOffer = hasInsiderWaivedThresholdOffer && waivedThreshold != null
        val hasEffectiveT0Coverage = hasEffectiveT0InsiderCoverage(
            brandMinimum = brandMinimum,
            benefits = benefits,
            currencyUnit = currencyUnit,
        )

        val message = if (hasWaivedThresholdOffer && !hasEffectiveT0Coverage) {
            generateActiveWaivedThresholdOfferInformationMessage(benefits, currencyUnit)
        } else {
            generateActiveInsiderInformationMessageSingle(
                benefits = benefits,
                brandOrderTotal = brandOrderTotal,
                currencyUnit = currencyUnit,
                hasEffectiveT0Coverage = hasEffectiveT0Coverage,
                showStaticThreshold = showStaticThreshold,
            )
        }
        return message?.let { withBanner(it, isActiveMember = true) }
    }

    @Trace
    fun buildCartInformationMessages(
        retailer: CartRetailer?,
        brandToCartTotal: Map<Token<BRAND>, FaireMoney>,
        applicableInsiderBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingStatusesByBrand: Map<Token<BRAND>, List<FreeShippingStatusResponse.FreeShippingStatus>>,
        hasInsiderWaivedThresholdOffer: Boolean,
        brandsWithStaticInsiderThreshold: Set<Token<BRAND>>,
        faireSourceBrandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<InformationMessage>> {
        if (retailer == null) return mapOf()

        val membershipState = coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
            retailer.token,
            retailer.insiderMemberships,
        )
        val currencyUnit = userSessionCurrencyProvider.get(retailer.toRetailerSessionInfo())
        val brandMinimumsByBrand = getBrandMinimums(retailer, applicableInsiderBenefits.keys, currencyUnit)

        val brandDirectFreeShipping = freeShippingStatusesByBrand.mapValues { (_, freeShippingStatuses) ->
            freeShippingChecker.hasFaireDirectFreeShipping(freeShippingStatuses)
        }

        return applicableInsiderBenefits.mapNotNullValues { (brandToken, benefits) ->
            buildStandardMessageForBrand(
                retailer = retailer,
                benefits = benefits,
                orderTotal = brandToCartTotal[brandToken] ?: moneyOf(0L, currencyUnit),
                brandMinimum = brandMinimumsByBrand[brandToken],
                hasFaireDirectFreeShipping = brandDirectFreeShipping[brandToken] == true,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                membershipState = membershipState,
                currencyUnit = currencyUnit,
                showStaticThreshold = brandToken in brandsWithStaticInsiderThreshold,
                isFaireSourceCart = brandToken in faireSourceBrandTokens,
            )
        }.mapValues { (_, message) -> listOf(message) }
    }

    fun getInsiderStatusBadges(
        retailer: CartRetailer?,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, InformationMessage> {
        if (retailer == null) return mapOf()
        val insiderRetailer = retailer.toInsiderFreeShippingCheckerRetailer()
        return coreInsiderBrandLabelBuilder.getInsiderCoverageChangeStatusBadge(
            retailer = insiderRetailer,
            brandTokens = brandTokens,
            isCart = true,
        )
    }

    fun hasInsiderFreeShippingUnlocked(
        brandToken: Token<BRAND>,
        applicableInsiderBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandToItemTotal: Map<Token<BRAND>, FaireMoney>,
        currencyUnit: CurrencyUnit,
        brandsOverBrandMinimum: Map<Token<BRAND>, Boolean>,
    ): Boolean {
        val brandOrderTotal = brandToItemTotal[brandToken] ?: moneyOf(0L, currencyUnit)
        val benefits = applicableInsiderBenefits[brandToken] ?: return false
        val insiderThresholdValue = benefits.minimumOrderAmount?.let { moneyChanger.convert(it, currencyUnit) }
            ?: moneyOf(0L, currencyUnit)
        val remainingValue = (insiderThresholdValue - brandOrderTotal).coerceAtLeast(0)

        val orderOverBrandMinimum = brandsOverBrandMinimum[brandToken] ?: false
        if (!orderOverBrandMinimum) return false

        val thresholdValueMet = benefits.hasThresholdFreeShipping() && remainingValue.isZero()
        return benefits.hasUnconditionalFreeShipping() || thresholdValueMet
    }

    private fun buildStandardMessageForBrand(
        retailer: CartRetailer,
        benefits: ApplicableMembershipBenefits,
        orderTotal: FaireMoney,
        brandMinimum: FaireMoney?,
        hasFaireDirectFreeShipping: Boolean,
        hasInsiderWaivedThresholdOffer: Boolean,
        membershipState: Retailer.InsiderMembershipState,
        currencyUnit: CurrencyUnit,
        showStaticThreshold: Boolean,
        isFaireSourceCart: Boolean,
    ): InformationMessage? {
        val message = generateTextForSingleBrand(
            retailer = retailer,
            benefits = benefits,
            brandOrderTotal = orderTotal,
            brandMinimum = brandMinimum,
            membershipState = membershipState,
            currencyUnit = currencyUnit,
            hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            showStaticThreshold = showStaticThreshold,
            isFaireSourceCart = isFaireSourceCart,
        ) ?: return null

        val ctaText = when (membershipState) {
            ELIGIBLE -> stringTranslator.get("cart.insider_upsell_banner.cta_text_eligible.nux")
            CHURNED -> stringTranslator.get("cart.insider_upsell_banner.cta_text_churned_v2")
            PAUSED -> stringTranslator.get("cart.insider_upsell_banner.cta_text_paused")
            NOT_ELIGIBLE -> null
            ACTIVE -> null
            UNPAID -> null
        }

        val decoratedMessage = decorateMessage(message, ctaText)
        return withBanner(decoratedMessage, isActiveMember = membershipState == ACTIVE)
    }

    private fun decorateMessage(
        message: InformationMessage,
        ctaText: String?,
    ): InformationMessage {
        val backgroundColor = settings.get(INSIDER_SURFACE_COLOR)
        val iconUrl = settings.get(INSIDER_KEY_ICON_URL)
        val fallbackCtaLink = coreInsiderUiUtils.getEnrolmentCtaUrl(message.type ?: INSIDER_UPSELL)
        return message.copy(
            ctaText = ctaText ?: message.ctaText,
            helpLink = message.helpLink ?: fallbackCtaLink,
            backgroundColor = backgroundColor,
            iconUrl = iconUrl,
        )
    }

    private fun withBanner(message: InformationMessage, isActiveMember: Boolean): InformationMessage {
        val hasWaivedThreshold = message.hasWaivedThreshold == true
        val baseLabel = if (isActiveMember && message.title != null && hasWaivedThreshold) {
            stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title")
        } else {
            message.title ?: message.messagePrefix ?: message.label
        }
        val suffix = message.decoratedTitleSuffix
        val label = if (baseLabel != null && suffix != null) "$baseLabel $suffix" else baseLabel ?: suffix
        val ctaText = message.ctaText
        val helpLink = message.helpLink
        val cta = if (ctaText != null && helpLink != null) {
            InsiderMessageBannerFactory.Cta(label = ctaText, url = helpLink)
        } else {
            null
        }
        return message.copy(
            banner = bannerFactory.buildInsider(
                backgroundColor = message.backgroundColor,
                label = if (hasWaivedThreshold) label?.replace(WAIVED_THRESHOLD_MARKUP, "")?.trim() else label,
                labelColor = message.titleColor ?: message.prefixColor ?: message.textColor,
                htmlText = message.text?.takeUnless { it == label },
                cta = cta,
            ),
        )
    }

    private fun generateTextForSingleBrand(
        retailer: CartRetailer,
        benefits: ApplicableMembershipBenefits,
        brandOrderTotal: FaireMoney,
        brandMinimum: FaireMoney?,
        membershipState: Retailer.InsiderMembershipState,
        currencyUnit: CurrencyUnit,
        hasFaireDirectFreeShipping: Boolean,
        hasInsiderWaivedThresholdOffer: Boolean,
        showStaticThreshold: Boolean,
        isFaireSourceCart: Boolean,
    ): InformationMessage? {
        val insiderUpsellEligible = membershipState in ELIGIBLE_INSIDER_UPSELL_BANNER_MEMBERSHIP_STATES
        val eligibleMembership = insiderEligibilityService.getEligibleMembership(retailer.token)

        val openingOrderDiscountPercent = benefits.openingOrderDiscountBps?.toLong()?.bpsToPercentageLong()
        val displayedThreshold = benefits.getEffectiveThresholdAmount()
            ?.let { moneyChanger.convert(it, currencyUnit) }
            ?.takeIf { shouldDisplayThreshold(it, brandMinimum) }
        val freeShipping = benefits.hasUnconditionalFreeShipping() ||
            (benefits.hasThresholdFreeShipping() && displayedThreshold == null)
        val freeDuties = benefits.hasUnconditionalFreeDuties() ||
            (benefits.hasThresholdFreeDuties() && displayedThreshold == null)
        val freeShippingWithThreshold = benefits.hasEffectiveThresholdFreeShipping() && displayedThreshold != null
        val freeDutiesWithThreshold = benefits.hasThresholdFreeDuties() && displayedThreshold != null
        val insiderThresholdValue = displayedThreshold ?: moneyOf(0L, currencyUnit)
        val thresholdValueFormatted = displayedThreshold?.let {
            moneyFormatter.format(it, showCents = MoneyFormatter.ShowCents.NONZERO)
        }
        val waivedThresholdFormatted = benefits.getWaivedMinimumOrderAmountForOpeningOrder()?.let { amount ->
            moneyFormatter.format(moneyChanger.convert(amount, currencyUnit), showCents = MoneyFormatter.ShowCents.NONZERO)
        }
        val isWaivedThreshold = benefits.getWaivedMinimumOrderAmountForOpeningOrder() != null
        val insiderTextColour = settings.get(InsiderCoreSetting.INSIDER_TITLE_COLOR)
        val insiderPrefixMessage = stringTranslator.get("insider_messaging.insider")
        val isLoggedOut by lazy { sessionDataProvider.get()?.isLoggedOut == true }
        val isMobileApp by lazy { actionScopedRequestInformation.getIfInScope()?.isMobileApp == true }
        val shouldShowActiveInsiderMessage = membershipState == ACTIVE && !(isLoggedOut || isMobileApp)

        val message = when {
            shouldShowActiveInsiderMessage -> getBrandCartActiveInsiderMessage(
                freeShipping = freeShipping,
                freeDuties = freeDuties || freeDutiesWithThreshold,
                freeShippingWithThreshold = freeShippingWithThreshold,
                showsThreshold = displayedThreshold != null,
                insiderThresholdValue = insiderThresholdValue,
                brandOrderTotal = brandOrderTotal,
                openingOrderDiscountPercent = openingOrderDiscountPercent,
                hasWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                waivedThresholdAmountFormatted = waivedThresholdFormatted,
                showStaticThreshold = showStaticThreshold,
            )

            membershipState == ELIGIBLE -> {
                inactiveCartUpsellMessageBuilder.buildEligibleUserMessage(
                    freeShipping = freeShipping,
                    freeDuties = freeDuties,
                    eligibleMembership = eligibleMembership,
                    hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                    freeDutiesWithThreshold = freeDutiesWithThreshold,
                    freeShippingWithThreshold = freeShippingWithThreshold,
                    insiderThresholdValue = insiderThresholdValue,
                    thresholdValueFormatted = thresholdValueFormatted,
                    brandOrderTotal = brandOrderTotal,
                    openingOrderDiscountPercent = openingOrderDiscountPercent,
                    isWaivedThreshold = isWaivedThreshold,
                    hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                    waivedThresholdAmountFormatted = waivedThresholdFormatted,
                )
            }

            membershipState == CHURNED -> {
                inactiveCartUpsellMessageBuilder.buildChurnedUserMessage(
                    freeShipping = freeShipping,
                    freeDuties = freeDuties,
                    eligibleMembership = eligibleMembership,
                    hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                    freeDutiesWithThreshold = freeDutiesWithThreshold,
                    freeShippingWithThreshold = freeShippingWithThreshold,
                    insiderThresholdValue = insiderThresholdValue,
                    brandOrderTotal = brandOrderTotal,
                    openingOrderDiscountPercent = openingOrderDiscountPercent,
                    isWaivedThreshold = isWaivedThreshold,
                )
            }

            membershipState == PAUSED -> {
                inactiveCartUpsellMessageBuilder.buildPausedUserMessage(
                    freeShipping = freeShipping,
                    freeDuties = freeDuties,
                    hasFaireDirectFreeShipping = hasFaireDirectFreeShipping,
                    freeDutiesWithThreshold = freeDutiesWithThreshold,
                    freeShippingWithThreshold = freeShippingWithThreshold,
                    insiderThresholdValue = insiderThresholdValue,
                    openingOrderDiscountPercent = openingOrderDiscountPercent,
                    isWaivedThreshold = isWaivedThreshold,
                )
            }

            insiderUpsellEligible && hasFaireDirectFreeShipping && freeShipping && freeDuties -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_upsell_banner.with_faire_direct.free_duties_text",
                ),
                type = INSIDER_UPSELL,
            )

            insiderUpsellEligible && hasFaireDirectFreeShipping && freeShipping && !freeDuties -> null
            insiderUpsellEligible && freeDuties && freeShipping -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_upsell_banner.profitability_xb_text",
                ),
                type = INSIDER_UPSELL,
            )

            insiderUpsellEligible && freeShipping -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_upsell_banner.profitability_free_shipping",
                ),
                type = INSIDER_UPSELL,
            )

            membershipState == ACTIVE && freeShippingWithThreshold -> getBaseActiveThresholdBannerMessage(
                freeDutiesWithThreshold = freeDutiesWithThreshold,
                retailerCountry = retailer.country,
                brandOrderTotal = brandOrderTotal,
                insiderThresholdValue = insiderThresholdValue,
            )?.copy(
                messagePrefix = insiderPrefixMessage,
                prefixColor = insiderTextColour,
            )

            insiderUpsellEligible && freeShippingWithThreshold && thresholdValueFormatted != null -> getEligibleThresholdUpsellMessage(
                freeDutiesWithThreshold,
                hasFaireDirectFreeShipping,
                insiderTextColour,
                thresholdValueFormatted,
            )

            else -> null
        }

        if (!isFaireSourceCart || message == null || message.title != null) return message
        if (membershipState !in ELIGIBLE_INSIDER_UPSELL_BANNER_MEMBERSHIP_STATES) return message
        if (!settings.getAndRecordAssignment(retailer.token, ENABLE_INSIDER_UPSELL_UPDATES_261124)) return message

        return message.copy(
            text = inactiveCartUpsellMessageBuilder.buildFaireSourceUpsellText(
                membershipState = membershipState,
                eligibleMembership = eligibleMembership,
            ),
        )
    }

    private fun getBrandCartActiveInsiderMessage(
        freeShipping: Boolean,
        freeDuties: Boolean,
        freeShippingWithThreshold: Boolean,
        showsThreshold: Boolean,
        insiderThresholdValue: FaireMoney,
        brandOrderTotal: FaireMoney,
        openingOrderDiscountPercent: Long?,
        hasWaivedThresholdOffer: Boolean,
        waivedThresholdAmountFormatted: String?,
        showStaticThreshold: Boolean,
    ): InformationMessage? {
        if (!freeShipping && !freeShippingWithThreshold) return null
        val progress = InsiderFreeShippingProgressResolver.resolve(
            threshold = insiderThresholdValue,
            orderTotal = brandOrderTotal,
            appliesThreshold = showsThreshold,
            isUnlockedWithoutThreshold = !showsThreshold,
            showStaticThreshold = showStaticThreshold && !freeShipping,
        )
        val thresholdValueMet = progress is InsiderFreeShippingProgress.Unlocked

        if (hasWaivedThresholdOffer && waivedThresholdAmountFormatted != null) {
            val waivedThresholdMessage = generateActiveWaivedThresholdOfferInformationMessage(waivedThresholdAmountFormatted)
            if (waivedThresholdMessage != null) return waivedThresholdMessage
        }

        val title = when {
            openingOrderDiscountPercent != null && thresholdValueMet && freeDuties ->
                stringTranslator.get(
                    "insider.cart_page.verbose_labels.insider_badge.maoo_free_duties_title",
                    openingOrderDiscountPercent,
                )
            openingOrderDiscountPercent != null && thresholdValueMet ->
                stringTranslator.get(
                    "insider.cart_page.verbose_labels.insider_badge.maoo_free_shipping_title",
                    openingOrderDiscountPercent,
                )
            freeDuties -> {
                stringTranslator.get("insider.cart_page.verbose_labels.insider_badge.free_duties_title")
            }
            else -> {
                stringTranslator.get("insider.cart_page.verbose_labels.insider_badge.free_shipping_title")
            }
        }

        val subtitle = when (progress) {
            InsiderFreeShippingProgress.Unlocked -> {
                stringTranslator.get("insider.cart_page.verbose_labels.insider_badge.subtitle")
            }
            InsiderFreeShippingProgress.StaticThreshold -> staticInsiderThresholdContent(
                hasFreeDuties = freeDuties,
                thresholdValueFormatted = moneyFormatter.format(
                    insiderThresholdValue,
                    showCents = MoneyFormatter.ShowCents.NONZERO,
                ),
            )
            is InsiderFreeShippingProgress.Countdown -> {
                stringTranslator.get(
                    "insider.cart_page.verbose_labels.insider_badge.threshold_subtitle",
                    moneyFormatter.format(progress.remaining, showCents = MoneyFormatter.ShowCents.NONZERO),
                )
            }
        }

        return InformationMessage(
            text = subtitle,
            type = if (thresholdValueMet) INSIDER_UPSELL else INSIDER_UNDER_THRESHOLD,
            messagePrefix = title,
            position = Position.BOTTOM,
        )
    }

    private fun getBaseActiveThresholdBannerMessage(
        freeDutiesWithThreshold: Boolean,
        retailerCountry: Country,
        brandOrderTotal: FaireMoney?,
        insiderThresholdValue: FaireMoney,
    ): InformationMessage? {
        val remainingValue = if (brandOrderTotal != null) {
            (insiderThresholdValue - brandOrderTotal).coerceAtLeast(0)
        } else {
            insiderThresholdValue
        }
        val brandOrderUnderThreshold = remainingValue.isNonZero()

        val remainingValueFormatted = moneyFormatter.format(
            remainingValue,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
        val showThresholdCountdown = remainingValue < insiderThresholdValue
        val messageKey = when {
            brandOrderUnderThreshold && showThresholdCountdown && freeDutiesWithThreshold
            -> "checkout.order_summary.single_brand_checkout.insider_threshold_with_duties.text"

            brandOrderUnderThreshold && showThresholdCountdown && !freeDutiesWithThreshold
            -> "checkout.order_summary.single_brand_checkout.insider_threshold_without_duties.text"

            brandOrderUnderThreshold && freeDutiesWithThreshold
            -> "cart.insider_information_message.free_shipping_and_duties"

            brandOrderUnderThreshold && !freeDutiesWithThreshold
            -> "cart.insider_information_message.free_shipping"

            else -> return null
        }

        val ctaText = stringTranslator.get("checkout.insider_info_link_cta")

        val supportArticleUrl = coreInsiderUiUtils.getInsiderHelpArticleUrl(retailerCountry)

        return InformationMessage(
            text = stringTranslator.get(messageKey, remainingValueFormatted),
            type = INSIDER_UNDER_THRESHOLD,
            ctaText = ctaText,
            helpLink = supportArticleUrl,
            helpLinkUri = supportArticleUrl,
        )
    }

    private fun getEligibleThresholdUpsellMessage(
        freeDutiesWithThreshold: Boolean,
        hasFaireDirectFreeShipping: Boolean,
        insiderTextColour: String,
        thresholdValueFormatted: String,
    ): InformationMessage? {
        return when {
            hasFaireDirectFreeShipping && freeDutiesWithThreshold -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_information_message_upsell.faire_direct_and_duties",
                    thresholdValueFormatted,
                ),
                type = INSIDER_UPSELL,
                prefixColor = insiderTextColour,
            )

            !hasFaireDirectFreeShipping && freeDutiesWithThreshold -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_information_message_upsell.free_shipping_and_duties",
                    thresholdValueFormatted,
                ),
                type = INSIDER_UPSELL,
                prefixColor = insiderTextColour,
            )

            !hasFaireDirectFreeShipping && !freeDutiesWithThreshold -> InformationMessage(
                text = stringTranslator.get(
                    "cart.insider_information_message_upsell.free_shipping",
                    thresholdValueFormatted,
                ),
                type = INSIDER_UPSELL,
                prefixColor = insiderTextColour,
            )

            else -> null
        }
    }

    private fun generateActiveInsiderInformationMessageSingle(
        benefits: ApplicableMembershipBenefits,
        brandOrderTotal: FaireMoney,
        currencyUnit: CurrencyUnit,
        hasEffectiveT0Coverage: Boolean,
        showStaticThreshold: Boolean,
    ): InformationMessage? {
        if (!benefits.hasAnyFreeShipping()) return null

        val zeroCurrency = moneyOf(0L, currencyUnit)
        val insiderThresholdValue = benefits.minimumOrderAmount?.let { moneyChanger.convert(it, currencyUnit) } ?: zeroCurrency

        val progress = InsiderFreeShippingProgressResolver.resolve(
            threshold = insiderThresholdValue,
            orderTotal = brandOrderTotal,
            appliesThreshold = benefits.hasThresholdFreeShipping(),
            isUnlockedWithoutThreshold = benefits.hasUnconditionalFreeShipping() || hasEffectiveT0Coverage,
            showStaticThreshold = showStaticThreshold,
        )

        // TODO (quinn): Also handle when we're near expiry
        val content = when (progress) {
            InsiderFreeShippingProgress.Unlocked -> if (benefits.hasAnyFreeDuties()) {
                stringTranslator.get("insider.cart_page.cart_redesign.free_shipping_duties.unlocked")
            } else {
                stringTranslator.get("insider.cart_page.cart_redesign.free_shipping.unlocked")
            }
            InsiderFreeShippingProgress.StaticThreshold -> staticInsiderThresholdContent(
                hasFreeDuties = benefits.hasAnyFreeDuties(),
                thresholdValueFormatted = moneyFormatter.format(
                    insiderThresholdValue,
                    showCents = MoneyFormatter.ShowCents.NONZERO,
                ),
            )
            is InsiderFreeShippingProgress.Countdown -> {
                val remainingValueFormatted = moneyFormatter.format(progress.remaining, showCents = ALWAYS)
                if (benefits.hasAnyFreeDuties()) {
                    stringTranslator.get(
                        "insider.cart_page.cart_redesign.free_shipping_duties.countdown",
                        remainingValueFormatted,
                    )
                } else {
                    stringTranslator.get("insider.cart_page.cart_redesign.free_shipping.countdown", remainingValueFormatted)
                }
            }
        }

        val type = when {
            progress is InsiderFreeShippingProgress.StaticThreshold -> INSIDER_UNDER_THRESHOLD
            benefits.hasThresholdFreeShipping() && !hasEffectiveT0Coverage && brandOrderTotal < insiderThresholdValue ->
                INSIDER_UNDER_THRESHOLD
            else -> INSIDER_UPSELL
        }

        return InformationMessage(
            label = content,
            text = content,
            textColor = resolveUnderThresholdTextColour(),
            type = type,
            backgroundColor = settings.get(INSIDER_SURFACE_COLOR),
            iconUrl = settings.get(INSIDER_KEY_ICON_URL),
            position = Position.BELOW_ORDER_MINIMUM,
        )
    }

    private fun resolveUnderThresholdTextColour(): String {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val isPaletteSwapEnabled =
            retailerSessionData != null && settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202)
        return if (isPaletteSwapEnabled) PALETTE_SWAP_UNDER_THRESHOLD_TEXT_COLOUR else UNDER_THRESHOLD_TEXT_COLOUR
    }

    private fun staticInsiderThresholdContent(
        hasFreeDuties: Boolean,
        thresholdValueFormatted: String,
    ): String {
        return if (hasFreeDuties) {
            stringTranslator.get("cart.insider_label.free_shipping_and_duties_threshold", thresholdValueFormatted)
        } else {
            stringTranslator.get("cart.insider_label.free_shipping_threshold", thresholdValueFormatted)
        }
    }

    private fun generateActiveWaivedThresholdOfferInformationMessage(
        benefits: ApplicableMembershipBenefits,
        currencyUnit: CurrencyUnit,
    ): InformationMessage? {
        val waivedThresholdAmountFormatted = benefits.getWaivedMinimumOrderAmountForOpeningOrder()?.let { amount ->
            moneyFormatter.format(moneyChanger.convert(amount, currencyUnit), showCents = MoneyFormatter.ShowCents.NONZERO)
        }

        if (waivedThresholdAmountFormatted == null) return null

        return generateActiveWaivedThresholdOfferInformationMessage(waivedThresholdAmountFormatted)
    }

    private fun generateActiveWaivedThresholdOfferInformationMessage(
        waivedThresholdAmountFormatted: String,
    ): InformationMessage? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return null

        val isHtmlTitleEnabled = settings.get(retailerSessionData, INSIDER_WAIVED_THRESHOLD_OFFER_HTML_TITLE_FEATURE_TOGGLE_260129)

        return if (isHtmlTitleEnabled) {
            InformationMessage(
                label = stringTranslator.get(
                    "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html",
                    waivedThresholdAmountFormatted,
                ),
                title = stringTranslator.get(
                    "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.html",
                    waivedThresholdAmountFormatted,
                ),
                text = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.active.text"),
                type = INSIDER_UPSELL,
                titleColor = DECORATED_TITLE_SUFFIX_COLOUR,
                backgroundColor = settings.get(INSIDER_SURFACE_COLOR),
                iconUrl = settings.get(INSIDER_KEY_ICON_URL),
                position = Position.DEFAULT,
                hasWaivedThreshold = true,
            )
        } else {
            InformationMessage(
                label = null,
                type = INSIDER_UPSELL,
                title = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title"),
                titleColor = DECORATED_TITLE_SUFFIX_COLOUR,
                decoratedTitleSuffix = stringTranslator.get(
                    "cart.insider_upsell_banner.free_shipping.waived_threshold_offer.title.suffix",
                    waivedThresholdAmountFormatted,
                ),
                decoratedTitleSuffixColor = DECORATED_TITLE_SUFFIX_COLOUR,
                text = stringTranslator.get("cart.insider_upsell_banner.free_shipping.waived_threshold_offer.active.text"),
                backgroundColor = settings.get(INSIDER_SURFACE_COLOR),
                iconUrl = settings.get(INSIDER_KEY_ICON_URL),
                position = Position.DEFAULT,
            )
        }
    }

    private fun getBrandMinimums(
        retailer: CartRetailer,
        brandTokens: Set<Token<BRAND>>,
        currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND>, FaireMoney> {
        val cartBrands = cartBrandLoader.loadCartBrands(brandTokens, allowStale = true)
        val brandMinimumsRetailer = retailer.toBrandMinimumsRetailer()

        return cartBrands.mapNotNull { (brandToken, cartBrand) ->
            val brandMinimum = brandMinimums.getEffectiveBrandMinimum(
                brandMinimumsRetailer,
                cartBrand.toBrandMinimumsBrand(),
                currencyUnit,
            )
            brandToken to brandMinimum
        }.toMap()
    }

    private fun hasEffectiveT0InsiderCoverage(
        brandMinimum: FaireMoney?,
        benefits: ApplicableMembershipBenefits,
        currencyUnit: CurrencyUnit,
    ): Boolean {
        val waivedThreshold = benefits.getWaivedMinimumOrderAmountForOpeningOrder()
            ?.let { moneyChanger.convert(it, currencyUnit) }

        val insiderThreshold = benefits.minimumOrderAmount
            ?.let { moneyChanger.convert(it, currencyUnit) }

        return when {
            waivedThreshold != null && brandMinimum != null ->
                isInsiderThresholdLessThanBrandMinimum(waivedThreshold, brandMinimum)

            insiderThreshold != null && brandMinimum != null ->
                isInsiderThresholdLessThanBrandMinimum(insiderThreshold, brandMinimum)

            brandMinimum == null -> true

            else -> false
        }
    }

    private fun isInsiderThresholdLessThanBrandMinimum(threshold: FaireMoney?, brandMinimum: FaireMoney): Boolean {
        return !coreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum(threshold, brandMinimum)
    }

    private fun shouldDisplayThreshold(
        threshold: FaireMoney,
        brandMinimum: FaireMoney?,
    ): Boolean {
        return coreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum(threshold, brandMinimum)
    }
}
