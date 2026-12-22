package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.formatWindow
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.protos.hasPreorderShipWindowEndedBy
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.settings.DarkReadAwareSettings
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.LinkedShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.PlainShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.localization.DateFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.EstimatedGetByDateRangeFormatted
import com.faire.product_detail_page.producers.qualifiers.HidePreorderableProduct
import com.faire.product_detail_page.producers.qualifiers.ProductExclusivityMessage
import com.faire.product_detail_page.producers.qualifiers.ProductFreeReturnsMessage
import com.faire.product_detail_page.producers.qualifiers.ShippingSectionHeader
import com.faire.product_detail_page.producers.qualifiers.TrialNuxBanner
import com.faire.proto.data.Action
import com.faire.proto.data.Brand
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.BOOKMARK_TAG
import com.faire.proto.data.FaireIcon.Type.CALENDAR
import com.faire.proto.data.FaireIcon.Type.EXCLUSIVITY
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.FaireIcon.Type.RETURNS
import com.faire.proto.data.FaireIcon.Type.SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.PdpButton
import com.faire.proto.data.PdpShippingInformation
import com.faire.proto.data.PdpShippingInformationRow
import com.faire.proto.data.PdpToolTip
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.proto.data.SDUIIcon
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Sizing
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.proto.layout.shared.RichTextSegment
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENHANCED_SHIPPING_ESTIMATE_UX_260505
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)
private val slowLogger = SlowLogger(logger)
private val BOLDED_SPAN = Regex("<b>(.*?)</b>")
private val TERMINAL_PUNCTUATION = setOf('.', '!', '?')

// Marker substituted for the {linkLabel} placeholder before we split the rendered
// template around it. U+E000 is a Unicode private-use codepoint, so it never collides
// with real translated copy regardless of where the translator positioned the link.
private const val LINK_LABEL_PLACEHOLDER = "\uE000"

// Marker substituted for the {postalCode} placeholder in the ships-from copy before we split the
// rendered text around it and drop in the tappable postal-code button. U+E001 is a distinct
// Unicode private-use codepoint so it never collides with real copy or the link-label marker.
private const val POSTAL_CODE_PLACEHOLDER = "\uE001"

/**
 * Builds the combined ships-from + estimated-delivery row of `PdpShippingInformation`.
 */
@Singleton
internal class PdpShippingInformationProducer @Inject constructor(
    private val actionScopedRequestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val coreInsiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val darkReadAwareSettings: DarkReadAwareSettings,
    private val dateFormatter: DateFormatter,
    private val faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher,
    private val freeShippingService: FreeShippingService,
    private val moneyFormatter: MoneyFormatter,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        brand: Brand,
        retailer: Retailer?,
        productData: EnhancedProductProducer.EnhancedProductData,
        // Format is "Estimated delivery <b>{0}</b>"; we parse the bolded date back out to
        // avoid running the estimator twice. TODO(FD-345069): pass the raw date once the old PDP is shut down.
        @EstimatedGetByDateRangeFormatted estimatedGetByDateRangeFormatted: String?,
        shipsFromContext: ProductPageShipsFromContext,
        @HidePreorderableProduct shouldHidePreorderableProduct: Boolean,
        @TrialNuxBanner trialNuxBanner: InformationMessage?,
        @ProductFreeReturnsMessage productFreeReturnsMessage: InformationMessage?,
        @ProductExclusivityMessage productExclusivityMessage: InformationMessage?,
        @ShippingSectionHeader shippingSectionHeaderText: String,
        retailerShipToAddress: RetailerShipToAddress,
    ): PdpShippingInformation? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        if (retailerSessionData == null || !PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) {
            return null
        }

        val product = productData.product
        // Mixed listings keep the carrier estimate at the product level: variant switching is
        // client-side, so a product-level preorder window would show on in-stock options (FD-357005).
        val isPreorderable = !shouldHidePreorderableProduct &&
            product.hasMixedShipDates != true &&
            product.preorderable == true
        // Once the preorder ship window has elapsed the product reverts to a normal listing: we drop the
        // preorder row and let the ships-from row surface the normal delivery estimate again.
        val isActivePreorder = isPreorderable &&
            !product.getExpectedShippingWindow().hasPreorderShipWindowEndedBy(clock.currentDateTime())

        // Native clients render the estimated-delivery tooltip at the row level; web renders it
        // inline on the date content. Default to web behavior when no request is in scope.
        val isMobileApp = actionScopedRequestInformationProvider.getIfInScope()?.isMobileApp == true

        val shipToPostalCode = resolveShipToPostalCode(retailer, retailerShipToAddress, isMobileApp)

        val rows = buildList {
            addAll(
                freeShippingRows(
                    retailer,
                    brand,
                    trialNuxBannerIsUp = trialNuxBanner != null,
                    isMobileApp = isMobileApp,
                ),
            )
            add(
                shipsFromAndDeliveredByRow(
                    estimatedGetByDateRangeFormatted,
                    shipsFromContext,
                    productData.madeIn,
                    isActivePreorder,
                    isMobileApp,
                    shipToPostalCode,
                ),
            )
            preorderRow(product, isActivePreorder, isMobileApp)?.let(::add)
            freeReturnsRow(productFreeReturnsMessage, isMobileApp)?.let(::add)
            exclusivityRow(productExclusivityMessage, isMobileApp, retailerSessionData)?.let(::add)
        }
        return PdpShippingInformation(
            rows = rows,
            shippingSectionHeaderText = shippingSectionHeaderText,
        )
    }

    // On web, treatment retailers see the resolved ship-to postal code appended to the ships-from
    // country ("Ships from United States to 94103") so the origin/destination pair matches the address
    // driving the delivery estimate. Native has no room for the extra text, and the destination is
    // omitted entirely outside the treatment. Resolving the address is skipped up front when the
    // postal code won't be rendered.
    private fun resolveShipToPostalCode(
        retailer: Retailer?,
        retailerShipToAddress: RetailerShipToAddress,
        isMobileApp: Boolean,
    ): String? {
        if (isMobileApp) return null
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        if (!darkReadAwareSettings.getAndMaybeRecordAssignment(
                retailerToken,
                ENHANCED_SHIPPING_ESTIMATE_UX_260505,
            )
        ) {
            return null
        }
        return retailerShipToAddress.value?.postalCode?.takeIf { it.isNotBlank() }
    }

    // Preorderable products aren't in stock yet, so we surface the brand's expected ship window
    // instead of a carrier delivery estimate, plus the preorder-charging help link. Web renders the
    // "Learn more" label as a tappable inline link; native renders it as plain underlined text (a
    // visual cue) and makes the whole row tappable via a row-level action instead.
    private fun preorderRow(product: Product, isActivePreorder: Boolean, isMobileApp: Boolean): PdpShippingInformationRow? {
        if (!isActivePreorder) return null
        val shippingWindow = product.getExpectedShippingWindow() ?: return null

        val date = dateFormatter.formatWindow(shippingWindow)
        val helpLink = preorderChargingHelpLink()
        val linkLabel = stringTranslator.get("pdp.shipping_information.preorder_ships.link_label")
        val template = stringTranslator.get(
            "pdp.shipping_information.preorder_ships",
            mapOf("date" to date, "linkLabel" to LINK_LABEL_PLACEHOLDER),
        )
        return PdpShippingInformationRow(
            icon = faireIcon(CALENDAR),
            contents = linkifyTemplate(template, linkLabel, helpLink, renderLinkAsText = isMobileApp),
            action = if (isMobileApp) Action(navigate = NavigateAction(newTabLink = helpLink)) else null,
        )
    }

    private fun exclusivityRow(
        productExclusivityMessage: InformationMessage?,
        isMobileApp: Boolean,
        retailerSessionData: RetailerSessionData,
    ): PdpShippingInformationRow? {
        val text = productExclusivityMessage?.text?.takeIf { it.isNotBlank() } ?: return null
        if (!settings.get(retailerSessionData, PDP_EXCLUSIVITY_SHIPPING_ROW_261022)) {
            return null
        }
        val ctaText = productExclusivityMessage.ctaText?.takeIf { it.isNotBlank() }
        val helpLink = productExclusivityMessage.helpLink?.takeIf { it.isNotBlank() }
        val icon = faireIcon(EXCLUSIVITY)

        if (ctaText == null || helpLink == null) {
            return PdpShippingInformationRow(icon = icon, contents = listOf(textContent(text)))
        }

        return PdpShippingInformationRow(
            icon = icon,
            contents = linkifyTemplate(
                template = "$text $LINK_LABEL_PLACEHOLDER",
                linkLabel = ctaText,
                helpLink = helpLink,
                renderLinkAsText = isMobileApp,
            ),
            action = if (isMobileApp) Action(navigate = NavigateAction(newTabLink = helpLink)) else null,
        )
    }

    private fun freeReturnsRow(
        productFreeReturnsMessage: InformationMessage?,
        isMobileApp: Boolean,
    ): PdpShippingInformationRow? {
        val text = productFreeReturnsMessage?.text?.takeIf { it.isNotBlank() } ?: return null
        val tooltipText = productFreeReturnsMessage.tooltip?.takeIf { it.isNotBlank() }
        val tooltip = tooltipText?.let { body ->
            PdpToolTip(
                toolTipSections = listOf(PdpToolTip.ToolTipSection(text = richText(body))),
            )
        }
        val icon = faireIcon(RETURNS)
        val match = BOLDED_SPAN.find(text)
        if (match == null) {
            return if (tooltip == null) {
                PdpShippingInformationRow(icon = icon, contents = listOf(textContent(text)))
            } else {
                tooltipRow(icon = icon, text = text, tooltip = tooltip, isMobileApp = isMobileApp)
            }
        }

        val prefix = text.substring(0, match.range.first)
        val bolded = match.groupValues[1]
        val suffix = text.substring(match.range.last + 1)
        val contents = buildList {
            if (prefix.isNotEmpty()) add(textContent(prefix))
            if (tooltip == null) {
                add(
                    textContent(
                        RichTextSegment(
                            content = bolded,
                            type = TextStyleType.PARAGRAPH,
                            decorators = listOf(RichTextDecorator.EMPHASIS),
                        ),
                    ),
                )
            } else if (isMobileApp) {
                add(nativeTriggerContent(bolded))
            } else {
                add(webTooltipContent(bolded, tooltip))
            }
            if (suffix.isNotEmpty()) add(textContent(suffix))
        }
        return PdpShippingInformationRow(
            icon = icon,
            contents = contents,
            tooltip = tooltip.takeIf { isMobileApp },
        )
    }

    private fun preorderChargingHelpLink(): String {
        return urlFactoryBuilderProvider.get()
            .build(true)
            .supportArticle(SupportArticle.PREORDER)
            .toString()
    }

    // Faire Direct sign-up free shipping is the highest-priority free-shipping benefit and wins when
    // present. Otherwise we surface the single best offer from getFreeShippingReason, which already merges
    // the brand-funded, Faire-funded (e.g. new-arrivals), and Insider sources under one canonical priority
    // for Insiders and non-Insiders alike (FD-347454).
    //
    // Active Insiders who have both an Insider and a brand-funded offer see a single deduped row,
    // except GFS+Insider when EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020 is on. Only active Insiders
    // can ever see both labels, so everyone else keeps the single-winner path (and avoids the extra
    // per-category lookup).
    private fun freeShippingRows(
        retailer: Retailer?,
        brand: Brand,
        trialNuxBannerIsUp: Boolean,
        isMobileApp: Boolean,
    ): List<PdpShippingInformationRow> {
        if (retailer == null) return listOf()
        val brandToken = brand.token!!.toToken<BRAND>()
        val orderMinimum = brand.minimumOrderAmount

        val faireDirectRow = faireDirectFreeShippingRow(retailer, brandToken)
        if (faireDirectRow != null) return listOf(faireDirectRow)

        val excludeGuaranteedFreeShipping = InsiderFreeShippingDedupResolver
            .excludeGuaranteedFreeShippingFromDedup(settings)
        val hideGuaranteedFreeShipping = InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
            retailer = retailer,
            brand = brand,
            freeShippingService = freeShippingService,
            hasInsiderPdpBanner = trialNuxBannerIsUp || !retailer.hasActiveInsiderMembership(),
            settings = settings,
        )

        var enrolledInsiderOffer: FreeShippingReasonAndInfo? = null
        if (retailer.hasActiveInsiderMembership()) {
            val perCategory = freeShippingService.getFreeShippingReasonPerCategory(retailer, brand)
            val brandFunded = perCategory.brandFundedFreeShipping
            val insider = perCategory.faireFundedFreeShipping
                ?.takeIf { it.freeShippingReason in CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS }
                ?.takeUnless { trialNuxBannerIsUp }
            enrolledInsiderOffer = insider
            val bothOffersPresent = brandFunded != null && insider != null
            val showBothGfsAndInsider = excludeGuaranteedFreeShipping &&
                brandFunded?.isGuaranteedFreeShipping() == true &&
                insider != null
            if (!bothOffersPresent || showBothGfsAndInsider) {
                val rows = buildList {
                    insider?.let {
                        add(freeShippingRowOf(it, isInsiderReason = true, orderMinimum = orderMinimum, isMobileApp = isMobileApp))
                    }
                    brandFunded?.takeUnless { hideGuaranteedFreeShipping && it.isGuaranteedFreeShipping() }?.let {
                        add(freeShippingRowOf(it, isInsiderReason = false, orderMinimum = orderMinimum, isMobileApp = isMobileApp))
                    }
                }
                if (rows.isNotEmpty()) return rows
            }
        }

        val rankedReason = if (retailer.hasActiveInsiderMembership()) {
            freeShippingService.getFreeShippingReason(retailer, setOf(brand))[brandToken]
        } else {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand))[brandToken]
        } ?: return listOf()

        val reasonAndInfo = if (hideGuaranteedFreeShipping && rankedReason.isGuaranteedFreeShipping()) {
            enrolledInsiderOffer ?: return listOf()
        } else {
            rankedReason
        }
        val isInsiderReason = reasonAndInfo.freeShippingReason in CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS
        if (isInsiderReason && (!retailer.hasActiveInsiderMembership() || trialNuxBannerIsUp)) return listOf()
        return listOf(
            freeShippingRowOf(
                reasonAndInfo,
                isInsiderReason = isInsiderReason,
                orderMinimum = orderMinimum,
                isMobileApp = isMobileApp,
            ),
        )
    }

    private fun FreeShippingReasonAndInfo.isGuaranteedFreeShipping(): Boolean {
        return freeShippingReason == GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
    }

    private fun freeShippingRowOf(
        reasonAndInfo: FreeShippingReasonAndInfo,
        isInsiderReason: Boolean,
        orderMinimum: FaireMoney?,
        isMobileApp: Boolean,
    ): PdpShippingInformationRow {
        val formattedThreshold = formattedFreeShippingThreshold(reasonAndInfo, orderMinimum)
        val text = freeShippingText(isInsiderReason, formattedThreshold)
        if (isInsiderReason) {
            return insiderFreeShippingRow(text)
        }

        val icon = faireIcon(BOOKMARK_TAG)
        val tooltip = guaranteedThresholdTooltip(reasonAndInfo.freeShippingReason, formattedThreshold)
        if (tooltip == null) {
            return PdpShippingInformationRow(icon = icon, contents = listOf(textContent(text)))
        }

        return tooltipRow(icon = icon, text = text, tooltip = tooltip, isMobileApp = isMobileApp)
    }

    private fun insiderFreeShippingRow(text: String): PdpShippingInformationRow {
        return PdpShippingInformationRow(
            icon = faireIcon(INSIDER_KEY, colorToken = ColorTokenKey.DECORATIVE_ICON_60),
            contents = listOf(
                textContent(
                    RichTextSegment(
                        content = text,
                        type = TextStyleType.PARAGRAPH,
                        textColor = ServerColor(slateColor = Color.PROGRAM_TEXT_INSIDER),
                    ),
                ),
            ),
        )
    }

    // Only the brand's guaranteed threshold is resolved against the shipping zone covering the retailer's
    // own address, so only it needs the caveat that "over $X" holds for them and not necessarily for
    // anyone else; Insider and brand-promo thresholds apply regardless of address. Control carried this on
    // the GUARANTEED_FREE_SHIPPING_THRESHOLD promo message's tooltip.
    private fun guaranteedThresholdTooltip(reason: FreeShippingReason, formattedThreshold: String?): PdpToolTip? {
        if (reason != GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD || formattedThreshold == null) return null

        return PdpToolTip(
            toolTipTitle = richText(
                stringTranslator.get("brand_view.guaranteed_free_shipping_threshold.short_title", formattedThreshold),
            ),
            toolTipSections = listOf(
                PdpToolTip.ToolTipSection(
                    text = richText(
                        stringTranslator.get("brand_view.guaranteed_free_shipping_threshold_address", formattedThreshold),
                    ),
                ),
            ),
        )
    }

    // A row whose entire copy is the tooltip trigger.
    private fun tooltipRow(
        icon: SDUIIcon,
        text: String,
        tooltip: PdpToolTip,
        isMobileApp: Boolean,
    ): PdpShippingInformationRow {
        return if (isMobileApp) {
            PdpShippingInformationRow(icon = icon, contents = listOf(nativeTriggerContent(text)), tooltip = tooltip)
        } else {
            PdpShippingInformationRow(icon = icon, contents = listOf(webTooltipContent(text, tooltip)))
        }
    }

    // Faire Direct sign-up free shipping is available to any retailer enrolled in Faire Direct with this
    // brand -- it is not an Insider perk. We read it from its dedicated fetcher because FreeShippingService
    // excludes it from the brand-funded category (it only ever resurfaces it there, remapped to
    // BRAND_DISCOUNT, for active Insiders). It's unconditional, so it renders the same "Free shipping" copy
    // as an unconditional brand-funded offer.
    private fun faireDirectFreeShippingRow(
        retailer: Retailer,
        brandToken: Token<BRAND>,
    ): PdpShippingInformationRow? {
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return null
        if (!faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(brandToken, retailerToken)) {
            return null
        }
        return PdpShippingInformationRow(
            icon = faireIcon(BOOKMARK_TAG),
            contents = listOf(textContent(stringTranslator.get("pdp.shipping_information.free_shipping"))),
        )
    }

    // A free-shipping threshold at or below the brand's order minimum is always met (no orderable cart
    // can fall below the minimum), so the "over $X" qualifier is misleading; drop it and render the
    // unconditional copy instead (FD-349638). Reuses the same rule the Insider tile/banner labels apply,
    // which also treats a non-positive threshold or a currency mismatch as "show nothing extra".
    private fun formattedFreeShippingThreshold(
        reasonAndInfo: FreeShippingReasonAndInfo,
        orderMinimum: FaireMoney?,
    ): String? {
        val threshold = reasonAndInfo.threshold
            ?.takeIf { coreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum(it, orderMinimum) }
            ?: return null
        return moneyFormatter.format(threshold, showCents = MoneyFormatter.ShowCents.NONZERO)
    }

    private fun freeShippingText(isInsiderReason: Boolean, formattedThreshold: String?): String {
        return when {
            isInsiderReason && formattedThreshold != null -> stringTranslator.get(
                "pdp.shipping_information.free_shipping_with_insider.over_threshold",
                formattedThreshold,
            )
            isInsiderReason -> stringTranslator.get("pdp.shipping_information.free_shipping_with_insider")
            formattedThreshold != null -> stringTranslator.get(
                "pdp.shipping_information.free_shipping.over_threshold",
                formattedThreshold,
            )
            else -> stringTranslator.get("pdp.shipping_information.free_shipping")
        }
    }

    private fun shipsFromAndDeliveredByRow(
        estimatedGetByDateRangeFormatted: String?,
        shipsFromContext: ProductPageShipsFromContext,
        madeInCountry: Country?,
        isActivePreorder: Boolean,
        isMobileApp: Boolean,
        shipToPostalCode: String?,
    ): PdpShippingInformationRow {
        val shipsFromContents = composeShipsFromContents(shipsFromContext, madeInCountry, isMobileApp, shipToPostalCode)
        // For an active preorder the ship window lives in the dedicated preorder row, so the get-by
        // delivery estimate is intentionally dropped here. Once the window elapses the product reverts to
        // a normal listing and the estimate is surfaced again.
        val estimatedGetByDate = if (isActivePreorder) {
            null
        } else {
            estimatedGetByDateRangeFormatted?.let { BOLDED_SPAN.find(it)?.groupValues?.get(1) }
        }
        // TODO(FD-344637): the trailing " " and "." appended below should live in the translation, not Kotlin.
        if (estimatedGetByDate == null) {
            if (!isActivePreorder) warnUnavailableDeliveryEstimate(estimatedGetByDateRangeFormatted)
            return PdpShippingInformationRow(
                icon = faireIcon(SHIPPING),
                contents = appendToLastText(
                    trimTrailingPunctuation(shipsFromContents),
                    RichTextSegment(content = ".", type = TextStyleType.PARAGRAPH),
                ),
            )
        }

        /**
         *   Example of the three parts we're combining:
         *      Ships from Latveria with an estimated delivery of January 1, 2022
         *      \--- ships from --/\---------- suffix ----------/^\---- date ---/
         */
        val isNoDuties = shipsFromContext.dutyStatus == ShipmentDuties.NO_DUTIES
        val shipsFromWithDuties = if (isNoDuties) shipsFromContents else trimTrailingPunctuation(shipsFromContents)

        val suffixKey = if (isNoDuties) {
            "pdp.shipping_information.delivery_after_bare_ships_from_suffix"
        } else {
            "pdp.shipping_information.delivery_after_sentence_suffix"
        }
        val shipsFromWithSuffix =
            appendToLastText(
                shipsFromWithDuties,
                RichTextSegment(content = "${stringTranslator.get(suffixKey)} ", type = TextStyleType.PARAGRAPH),
            )

        // Native also moves the tappable duty link into a second tooltip section: the inline duty label
        // stays in the row as plain underlined text (see composeShipsFromContents), and the "Learn more"
        // link lives in the tooltip.
        return if (isMobileApp) {
            PdpShippingInformationRow(
                icon = faireIcon(SHIPPING),
                contents = shipsFromWithSuffix + nativeTriggerContent(estimatedGetByDate),
                tooltip = nativeDeliveryTooltip(
                    deliveryDate = estimatedGetByDate,
                    dutySection = dutyTooltipSection(shipsFromContext, madeInCountry),
                ),
            )
        } else {
            PdpShippingInformationRow(
                icon = faireIcon(SHIPPING),
                contents = shipsFromWithSuffix + webTooltipContent(estimatedGetByDate, webDeliveryTooltip()),
            )
        }
    }

    private fun warnUnavailableDeliveryEstimate(estimatedGetByDateRangeFormatted: String?) {
        if (estimatedGetByDateRangeFormatted == null) {
            slowLogger.warn("pdp-shipping-row-missing-delivery-estimate") {
                "No estimated delivery date available; falling back to ships-from-only row"
            }
        } else {
            slowLogger.warn(
                "pdp-shipping-row-unparseable-delivery-estimate",
                { "Could not extract bolded date from estimated delivery range; falling back to ships-from-only row" },
            ) {
                mapOf("estimatedGetByDateRangeFormatted" to estimatedGetByDateRangeFormatted)
            }
        }
    }

    // On native the duty help link is surfaced as a tappable tooltip section instead, so the inline
    // duty label renders as plain underlined text (a visual cue, not a button) rather than the inline
    // link button web shows in the row.
    private fun composeShipsFromContents(
        context: ProductPageShipsFromContext,
        madeInCountry: Country?,
        isMobileApp: Boolean,
        shipToPostalCode: String?,
    ): List<PdpShippingInformationRow.Content> {
        // In treatment (a resolved ship-to postal code) each ships-from sentence uses a full-line variant
        // carrying a {postalCode} placeholder the translator positions; insertPostalCodeButton then swaps
        // that placeholder for the tappable postal-code button. Whole-sentence strings (rather than gluing
        // a "to {postalCode}" fragment onto the country) give translators full word-order flexibility.
        val withDestination = shipToPostalCode != null
        val shipsFromName = { stringTranslator.getCountryName(context.shipsFromCountry) }
        val madeInName = { madeInCountry?.let { stringTranslator.getCountryName(it) } }

        val contents = when (context) {
            is PlainShipsFromContext -> when (context.dutyStatus) {
                ShipmentDuties.NO_DUTIES -> listOf(textContent(noDutiesSentence(shipsFromName(), withDestination)))
                ShipmentDuties.DUTIES -> listOf(textContent(dutiesSentence(shipsFromName(), madeInName(), withDestination)))
                ShipmentDuties.INSIDER_ELIGIBLE_DUTIES -> listOf(
                    textContent(additionalFeesSentence(shipsFromName(), withDestination)),
                )
                ShipmentDuties.USA_DUTIES,
                ShipmentDuties.USMCA_DUTIES,
                -> error("Unreachable: PlainShipsFromContext init guard violated")
            }
            is LinkedShipsFromContext -> when (context.dutyStatus) {
                ShipmentDuties.USA_DUTIES ->
                    usaTariffsContents(shipsFromName(), madeInName(), context.helpLink, isMobileApp, withDestination)
                ShipmentDuties.USMCA_DUTIES -> usmcaContents(context.helpLink, isMobileApp)
                ShipmentDuties.NO_DUTIES,
                ShipmentDuties.DUTIES,
                ShipmentDuties.INSIDER_ELIGIBLE_DUTIES,
                -> error("Unreachable: LinkedShipsFromContext init guard violated")
            }
        }

        return if (shipToPostalCode == null) contents else insertPostalCodeButton(contents, shipToPostalCode)
    }

    // Non-treatment reuses the shared ships-from string; treatment swaps in the full-line PDP variant
    // that also carries the ship-to postal-code placeholder.
    private fun noDutiesSentence(shipsFromCountry: String, withDestination: Boolean): String {
        return if (withDestination) {
            stringTranslator.get(
                "pdp.shipping_information.ships_to.no_duties",
                mapOf("shipsFromCountry" to shipsFromCountry, "postalCode" to POSTAL_CODE_PLACEHOLDER),
            )
        } else {
            stringTranslator.get("import_shipment_info.no_duties", shipsFromCountry)
        }
    }

    private fun additionalFeesSentence(shipsFromCountry: String, withDestination: Boolean): String {
        return if (withDestination) {
            stringTranslator.get(
                "pdp.shipping_information.ships_to.additional_fees",
                mapOf("shipsFromCountry" to shipsFromCountry, "postalCode" to POSTAL_CODE_PLACEHOLDER),
            )
        } else {
            stringTranslator.get("brand_details.ships_from.additional_fees", shipsFromCountry)
        }
    }

    // Splits the ships-from text at the postal-code placeholder and drops in a link-style button whose
    // tap opens the address-selector modal, so the retailer can change the destination the delivery
    // estimate is based on. USMCA copy has no ships-from country (and so no placeholder), leaving its
    // contents untouched.
    private fun insertPostalCodeButton(
        contents: List<PdpShippingInformationRow.Content>,
        postalCode: String,
    ): List<PdpShippingInformationRow.Content> {
        return contents.flatMap { content ->
            val segments = content.text?.segments
            val markerIndex = segments?.indexOfFirst { POSTAL_CODE_PLACEHOLDER in (it.content ?: "") } ?: -1
            if (segments == null || markerIndex < 0) {
                listOf(content)
            } else {
                val markerSegment = segments[markerIndex]
                val (before, after) = markerSegment.content!!
                    .split(POSTAL_CODE_PLACEHOLDER, limit = 2)
                    .let { it[0] to it[1] }
                val leading = segments.subList(0, markerIndex) +
                    listOfNotNull(before.takeIf(String::isNotEmpty)?.let { markerSegment.copy(content = it) })
                val trailing =
                    listOfNotNull(after.takeIf(String::isNotEmpty)?.let { markerSegment.copy(content = it) }) +
                        segments.subList(markerIndex + 1, segments.size)
                buildList {
                    if (leading.isNotEmpty()) add(content.copy(text = content.text!!.copy(segments = leading)))
                    add(postalCodeButton(postalCode))
                    if (trailing.isNotEmpty()) add(content.copy(text = content.text!!.copy(segments = trailing)))
                }
            }
        }
    }

    // The postal code renders as an inline link-style (PLAIN) button whose tap opens the address
    // selector modal instead of navigating.
    private fun postalCodeButton(postalCode: String): PdpShippingInformationRow.Content {
        return PdpShippingInformationRow.Content(
            button = PdpButton(
                buttonUIElement = ButtonUIElement(
                    variant = ButtonUIElement.ButtonVariant.PLAIN,
                    label = postalCode,
                ),
                onClick = listOf(
                    Action(openModal = OpenModalAction(openAddressSelectorModal = OpenModalAction.OpenAddressSelectorModal())),
                ),
            ),
        )
    }

    private fun dutiesSentence(shipsFromCountry: String, madeInName: String?, withDestination: Boolean): String {
        return when {
            madeInName == null -> if (withDestination) {
                stringTranslator.get(
                    "pdp.shipping_information.ships_to.duties.ships_from",
                    mapOf("shipsFromCountry" to shipsFromCountry, "postalCode" to POSTAL_CODE_PLACEHOLDER),
                )
            } else {
                stringTranslator.get("pdp.shipping_and_policies.duties.ships_from", shipsFromCountry)
            }
            withDestination -> stringTranslator.get(
                "pdp.shipping_information.ships_to.duties.made_in_ships_from",
                mapOf(
                    "madeInCountry" to madeInName,
                    "shipsFromCountry" to shipsFromCountry,
                    "postalCode" to POSTAL_CODE_PLACEHOLDER,
                ),
            )
            else -> stringTranslator.get("pdp.shipping_and_policies.duties.made_in_ships_from", madeInName, shipsFromCountry)
        }
    }

    private fun usaTariffsContents(
        shipsFromCountry: String,
        madeInName: String?,
        helpLink: String,
        isMobileApp: Boolean,
        withDestination: Boolean,
    ): List<PdpShippingInformationRow.Content> {
        val linkLabel = stringTranslator.get("pdp.shipping_and_policies.duties.usa_tariffs.link_label")
        val template = when {
            madeInName == null -> if (withDestination) {
                stringTranslator.get(
                    "pdp.shipping_information.ships_to.usa_tariffs.ships_from.linkified",
                    mapOf(
                        "linkLabel" to LINK_LABEL_PLACEHOLDER,
                        "shipsFromCountry" to shipsFromCountry,
                        "postalCode" to POSTAL_CODE_PLACEHOLDER,
                    ),
                )
            } else {
                stringTranslator.get(
                    "pdp.shipping_and_policies.duties.usa_tariffs.ships_from.linkified",
                    mapOf("linkLabel" to LINK_LABEL_PLACEHOLDER, "shipsFromCountry" to shipsFromCountry),
                )
            }
            withDestination -> stringTranslator.get(
                "pdp.shipping_information.ships_to.usa_tariffs.made_in_ships_from.linkified",
                mapOf(
                    "linkLabel" to LINK_LABEL_PLACEHOLDER,
                    "madeInCountry" to madeInName,
                    "shipsFromCountry" to shipsFromCountry,
                    "postalCode" to POSTAL_CODE_PLACEHOLDER,
                ),
            )
            else -> stringTranslator.get(
                "pdp.shipping_and_policies.duties.usa_tariffs.made_in_ships_from.linkified",
                mapOf(
                    "linkLabel" to LINK_LABEL_PLACEHOLDER,
                    "madeInCountry" to madeInName,
                    "shipsFromCountry" to shipsFromCountry,
                ),
            )
        }
        return linkifyTemplate(template, linkLabel, helpLink, renderLinkAsText = isMobileApp)
    }

    private fun usmcaContents(
        helpLink: String,
        isMobileApp: Boolean,
    ): List<PdpShippingInformationRow.Content> {
        val linkLabel = stringTranslator.get("pdp.shipping_and_policies.duties.duty_free.usmca_compliant.cta_text")
        val template = stringTranslator.get(
            "pdp.shipping_and_policies.duties.usmca_compliant.eligibility.linkified",
            mapOf("linkLabel" to LINK_LABEL_PLACEHOLDER),
        )
        return linkifyTemplate(template, linkLabel, helpLink, renderLinkAsText = isMobileApp)
    }

    // Assumes a single link per template: if {linkLabel} appeared twice, both occurrences would
    // render the same label/URL. Our duty sentences never need more than one link.
    //
    // `renderLinkAsText` (native duty rows) renders the link label as plain underlined text instead of
    // a tappable button: native surfaces the destination via the tappable row-level tooltip duty
    // section, so the inline label is only a visual cue and carries no destination.
    private fun linkifyTemplate(
        template: String,
        linkLabel: String,
        helpLink: String,
        renderLinkAsText: Boolean = false,
    ): List<PdpShippingInformationRow.Content> {
        val parts = template.split(LINK_LABEL_PLACEHOLDER)
        return parts.flatMapIndexed { index, part ->
            buildList {
                if (part.isNotEmpty()) add(textContent(part))
                if (index < parts.lastIndex) {
                    add(if (renderLinkAsText) underlinedTextContent(linkLabel) else linkContent(linkLabel, helpLink))
                }
            }
        }
    }

    private fun appendToLastText(
        contents: List<PdpShippingInformationRow.Content>,
        addition: RichTextSegment,
    ): List<PdpShippingInformationRow.Content> {
        if (addition.content == null || addition.content!!.isEmpty()) return contents
        val lastSegment = contents.lastOrNull()?.text?.segments?.lastOrNull() ?: return contents + textContent(addition)
        return if (formattingIsTheSame(lastSegment, addition)) {
            val mergedLastSegment = lastSegment.copy(content = lastSegment.content + addition.content)
            contents.replaceLastTextSegment(mergedLastSegment)
        } else {
            contents + textContent(addition)
        }
    }

    private fun formattingIsTheSame(a: RichTextSegment, b: RichTextSegment): Boolean {
        return a.type == b.type && a.decorators == b.decorators && a.textColor == b.textColor
    }

    private fun trimTrailingPunctuation(
        contents: List<PdpShippingInformationRow.Content>,
    ): List<PdpShippingInformationRow.Content> {
        val lastTextSegment = contents.lastOrNull()?.text?.segments?.lastOrNull() ?: return contents
        val lastText = lastTextSegment.content ?: return contents
        val trimmed = lastText.trimEnd { it in TERMINAL_PUNCTUATION }
        return if (trimmed == lastText) contents else contents.replaceLastTextSegment(lastTextSegment.copy(content = trimmed))
    }

    // Rebuild the last text content with its trailing segment replaced. Operates on the segments
    // list so a multi-segment last content (e.g. mixed inline emphasis) doesn't get its leading
    // siblings dropped when only the trailing segment needs changing.
    private fun List<PdpShippingInformationRow.Content>.replaceLastTextSegment(
        replacement: RichTextSegment,
    ): List<PdpShippingInformationRow.Content> {
        val lastContent = last()
        val lastText = lastContent.text!!
        val updatedSegments = lastText.segments.dropLast(1) + replacement
        return dropLast(1) + lastContent.copy(text = lastText.copy(segments = updatedSegments))
    }

    private fun faireIcon(type: FaireIcon.Type, colorToken: ColorTokenKey? = null): SDUIIcon {
        return SDUIIconFactory.createSDUIIcon(
            type = type,
            iconSize = Sizing.SIZING_S,
            colorToken = colorToken,
        )
    }

    private fun textContent(text: String): PdpShippingInformationRow.Content {
        return textContent(RichTextSegment(content = text, type = TextStyleType.PARAGRAPH))
    }

    private fun textContent(segment: RichTextSegment): PdpShippingInformationRow.Content {
        return PdpShippingInformationRow.Content(text = richText(segment))
    }

    // Renders the label as plain underlined text (no destination). Used on native duty rows where the
    // tappable link lives in the row-level tooltip section instead of inline.
    private fun underlinedTextContent(label: String): PdpShippingInformationRow.Content {
        return textContent(underlinedSegment(label))
    }

    private fun underlinedSegment(label: String): RichTextSegment {
        return RichTextSegment(
            content = label,
            type = TextStyleType.PARAGRAPH,
            decorators = listOf(RichTextDecorator.UNDERLINE),
        )
    }

    // Renders as an inline text link (PLAIN variant) that opens its destination in a new tab.
    private fun linkContent(label: String, url: String): PdpShippingInformationRow.Content {
        return PdpShippingInformationRow.Content(
            button = PdpButton(
                buttonUIElement = ButtonUIElement(
                    variant = ButtonUIElement.ButtonVariant.PLAIN,
                    label = label,
                ),
                onClick = listOf(Action(navigate = NavigateAction(newTabLink = url))),
            ),
        )
    }

    // Web renders the pop-up inline, so the dotted-underline text is both row copy and trigger.
    private fun webTooltipContent(triggerText: String, tooltip: PdpToolTip): PdpShippingInformationRow.Content {
        return PdpShippingInformationRow.Content(tooltip = tooltip.copy(text = dottedUnderlineText(triggerText)))
    }

    // Native has no inline pop-up: the trigger is plain dotted-underline text and the tooltip is set on
    // the row instead.
    private fun nativeTriggerContent(triggerText: String): PdpShippingInformationRow.Content {
        return PdpShippingInformationRow.Content(text = dottedUnderlineText(triggerText))
    }

    private fun dottedUnderlineText(content: String): RichText {
        return RichText(
            segments = listOf(
                RichTextSegment(
                    content = content,
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(RichTextDecorator.DOTTED_UNDERLINE),
                ),
            ),
        )
    }

    private fun nativeDeliveryTooltip(
        deliveryDate: String,
        dutySection: PdpToolTip.ToolTipSection?,
    ): PdpToolTip {
        val title = stringTranslator.get(
            "pdp.shipping_information.estimated_delivery_tooltip.title_with_date",
            mapOf("deliveryEstimate" to deliveryDate),
        )
        return PdpToolTip(
            toolTipTitle = nativeDeliveryTooltipModalTitle(),
            toolTipSections = listOfNotNull(
                PdpToolTip.ToolTipSection(title = CategoryInformationSectionBuilders.sectionTitle(title), text = deliveryTooltipBody()),
                dutySection,
            ),
        )
    }

    private fun webDeliveryTooltip(): PdpToolTip {
        return PdpToolTip(
            toolTipTitle = deliveryTooltipTitle(),
            toolTipSections = listOf(PdpToolTip.ToolTipSection(text = deliveryTooltipBody())),
        )
    }

    // Native Slate Base Modal header: Subheading Medium per design (18px / weight 500).
    private fun nativeDeliveryTooltipModalTitle(): RichText {
        return modalTooltipTitle(
            stringTranslator.get("pdp.shipping_information.estimated_delivery_tooltip.modal_title"),
        )
    }

    // Web inline tooltip pop-up header: bare "Estimated delivery" label.
    private fun deliveryTooltipTitle(): RichText {
        return richText(stringTranslator.get("pdp.shipping_information.estimated_delivery_tooltip.title"))
    }

    private fun modalTooltipTitle(content: String): RichText {
        return RichText(
            segments = listOf(
                RichTextSegment(
                    content = content,
                    type = TextStyleType.SUBHEADING,
                    decorators = listOf(RichTextDecorator.EMPHASIS),
                ),
            ),
        )
    }

    private fun deliveryTooltipBody(): RichText {
        return richText(stringTranslator.get("pdp.shipping_information.estimated_delivery_tooltip.body"))
    }

    // Native duty rows surface the duty help link as a tappable second tooltip section; web shows that
    // link inline in the row instead. Only the linked duty variants (USA tariffs, USMCA) carry a help
    // link, so the other (plain) duty statuses contribute no section. The section's `action` carries no
    // label of its own, so a "Learn more" segment is appended to `text` as the visible tap affordance.
    private fun dutyTooltipSection(
        context: ProductPageShipsFromContext,
        madeInCountry: Country?,
    ): PdpToolTip.ToolTipSection? {
        if (context !is LinkedShipsFromContext) return null
        val (titleKey, body) = when (context.dutyStatus) {
            ShipmentDuties.USA_DUTIES -> {
                val shipsFromName = stringTranslator.getCountryName(context.shipsFromCountry)
                val madeInName = madeInCountry?.let { stringTranslator.getCountryName(it) }
                "pdp.shipping_information.duties_tooltip.import_duties.title" to
                    dutiesSentence(shipsFromName, madeInName, withDestination = false)
            }
            ShipmentDuties.USMCA_DUTIES ->
                "pdp.shipping_information.duties_tooltip.may_be_eligible_for_free_duties.title" to
                    stringTranslator.get("pdp.shipping_information.duties_tooltip.usmca_compliant.body")
            ShipmentDuties.NO_DUTIES,
            ShipmentDuties.DUTIES,
            ShipmentDuties.INSIDER_ELIGIBLE_DUTIES,
            -> error("Unreachable: LinkedShipsFromContext init guard violated")
        }
        return PdpToolTip.ToolTipSection(
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get(titleKey)),
            text = dutyTooltipSectionText(body),
            action = Action(navigate = NavigateAction(newTabLink = context.helpLink)),
        )
    }

    private fun dutyTooltipSectionText(sentence: String): RichText {
        val learnMoreLabel = stringTranslator.get("pdp.shipping_information.duties_tooltip.learn_more_label")
        return RichText(
            segments = listOf(
                RichTextSegment(content = "$sentence ", type = TextStyleType.PARAGRAPH),
                underlinedSegment(learnMoreLabel),
            ),
        )
    }

    private fun richText(content: String): RichText = richText(RichTextSegment(content = content, type = TextStyleType.PARAGRAPH))
    private fun richText(segment: RichTextSegment): RichText = RichText(segments = listOf(segment))
}
