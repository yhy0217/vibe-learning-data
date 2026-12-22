package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.address.containsAllCountries
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasAnyFreeDuties
import com.faire.core.session.RequestInformation
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties.DUTIES
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties.INSIDER_ELIGIBLE_DUTIES
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties.NO_DUTIES
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties.USA_DUTIES
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties.USMCA_DUTIES
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProductCertificationType
import com.faire.proto.data.Retailer
import com.faire.retailers.BrandCountryInfo
import com.faire.retailers.free_duties.FreeDutiesReasonChecker
import com.faire.retailers.free_shipping.InternationalFreeShippingChecker
import com.faire.retailers.free_shipping.toInternationalFreeShippingCheckerRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.settings.InternationalRetailerSetting
import com.faire.settings.InternationalSetting
import com.faire.settings.Settings
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import com.faire.taxes.ProductCertificationMapFetcher
import com.faire.taxes.USMCAConstants.USMCA_COUNTRIES
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SUPPORT_ARTICLE_SECTION_DE_MINIMIS_IMPACT = "4"
private const val SUPPORT_ARTICLE_SECTION_USMCA = "8"
private const val REGULAR_TEXT_COLOR = "333333"
private const val NUDGE_BACKGROUND_COLOR = "E1ECFD"
private const val ICON_URL =
    "https://cdn.faire.com/fastly/f604d38a8a6a007e25c92194dc06396f6810e47815f588f1a16592ef4f7d1e7f.png"

/**
 * Layout's version of the monolith's RealImportShipmentInfoGenerator, narrowed to the two entry points the PDP
 * promo-messages endpoint uses: [generateForProductPage] and [getShippingAndDutiesMessages].
 *
 * The monolith interface additionally carries legacy overloads and cart/brand-page entry points that this endpoint
 * never reaches; they are intentionally not ported.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutImportShipmentInfoGenerator @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val ddpBrandEligibilityChecker: DdpBrandEligibilityChecker,
    private val freeDutiesReasonChecker: FreeDutiesReasonChecker,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
    private val internationalFreeShippingChecker: InternationalFreeShippingChecker,
    private val productCertificationMapFetcher: ProductCertificationMapFetcher,
    private val retailerHasInternationalOrdersCache: LayoutRetailerHasInternationalOrdersCache,
    private val settings: Settings,
    private val shipFromCountryResolver: LayoutShipFromCountryResolver,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun generateForProductPage(
        retailer: Retailer?,
        brand: Brand,
        productToken: Token<PRODUCT>?,
        madeInCountry: Country?,
    ): ProductPageShipsFromInfo {
        return generateForProductPage(
            context = getProductPageShipsFromContext(retailer, brand, productToken),
            madeInCountry = madeInCountry,
        )
    }

    /**
     * The resolved ships-from country and duty status for a product page, as one value.
     *
     * Resolving this is not cheap: it takes a replica read for the brand's ship-from country plus a duty
     * classification that fetches product certifications, free-duties state and Insider benefits. Exposing it
     * lets the producers that need both the rendered message and the raw duty status share a single resolution
     * per request instead of each recomputing it.
     */
    fun getProductPageShipsFromContext(
        retailer: Retailer?,
        brand: Brand,
        productToken: Token<PRODUCT>?,
    ): ProductPageShipsFromContext {
        val shipsFromCountry = resolveShipsFromCountry(brand)
        val dutyStatus = getPdpDutyStatus(
            retailer = retailer,
            brand = brand,
            shipsFromCountry = shipsFromCountry,
            productToken = productToken,
        )
        return when (dutyStatus) {
            USMCA_DUTIES -> LinkedShipsFromContext(
                shipsFromCountry = shipsFromCountry,
                dutyStatus = dutyStatus,
                helpLink = usmcaHelpLink(),
            )
            USA_DUTIES -> LinkedShipsFromContext(
                shipsFromCountry = shipsFromCountry,
                dutyStatus = dutyStatus,
                helpLink = usaTariffsHelpLink(),
            )
            NO_DUTIES, DUTIES, INSIDER_ELIGIBLE_DUTIES -> PlainShipsFromContext(
                shipsFromCountry = shipsFromCountry,
                dutyStatus = dutyStatus,
            )
        }
    }

    fun generateForProductPage(
        context: ProductPageShipsFromContext,
        madeInCountry: Country?,
    ): ProductPageShipsFromInfo {
        val shipsFrom = stringTranslator.getCountryName(context.shipsFromCountry)

        val message = when (context) {
            is LinkedShipsFromContext -> when (context.dutyStatus) {
                USMCA_DUTIES -> getUSMCAMessage(context.helpLink)
                USA_DUTIES -> getUSTariffsMessage(context.shipsFromCountry, madeInCountry, context.helpLink)
                NO_DUTIES, DUTIES, INSIDER_ELIGIBLE_DUTIES ->
                    error("Unreachable: LinkedShipsFromContext init guard violated")
            }
            is PlainShipsFromContext -> when (context.dutyStatus) {
                NO_DUTIES -> shipsFromMessage(stringTranslator.get("import_shipment_info.no_duties", shipsFrom))
                DUTIES -> shipsFromMessage(getDutiesMessaging(shipsFrom, madeInCountry))
                INSIDER_ELIGIBLE_DUTIES ->
                    shipsFromMessage(stringTranslator.get("brand_details.ships_from.additional_fees", shipsFrom))
                USA_DUTIES, USMCA_DUTIES -> error("Unreachable: PlainShipsFromContext init guard violated")
            }
        }
        return ProductPageShipsFromInfo(message = message, dutyStatus = context.dutyStatus)
    }

    fun getShippingAndDutiesMessages(
        retailer: Retailer?,
        brand: Brand,
        textColor: String = REGULAR_TEXT_COLOR,
        useSmallPromo: Boolean? = null,
        isGeneratingInfoText: Boolean = false,
    ): List<InformationMessage> {
        if (retailer == null) return listOf()
        val retailerCountry = InternationalShippingAndDutiesCountries.messagingCountry(retailer) ?: return listOf()

        return getInternationalFreeShippingMessages(
            retailer = retailer,
            retailerCountry = retailerCountry,
            brand = brand,
            textColor = textColor,
            useSmallPromo = useSmallPromo,
            isGeneratingInfoText = isGeneratingInfoText,
        )
    }

    fun getShipmentDutiesStatus(
        retailer: Retailer?,
        brand: Brand,
        shipsFromCountry: Country,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>? = null,
        productToken: Token<PRODUCT>?,
    ): ShipmentDuties {
        if (retailer == null) return NO_DUTIES
        val shipToCountry = Country.fromIsoCode(retailer.country) ?: return NO_DUTIES
        if (shipsFromCountry == shipToCountry) return NO_DUTIES

        if (CountryGroup.EUROPEAN_UNION.containsAllCountries(shipToCountry, shipsFromCountry)) {
            return NO_DUTIES
        }

        if (hasFreeDuties(brand, retailer)) {
            return NO_DUTIES
        }

        val isUSMCACompliant = productToken != null &&
            productCertificationMapFetcher.getProductCertificationMapByProductTokens(listOf(productToken))[productToken]
                ?.contains(ProductCertificationType.USMCA) == true

        if (isUSMCACompliant && shipToCountry in USMCA_COUNTRIES && shipsFromCountry in USMCA_COUNTRIES) {
            return USMCA_DUTIES
        }

        if (shipToCountry == Country.USA) return USA_DUTIES

        if (freeDutiesReasonChecker.isPromoEnabled(retailer.toInternationalFreeShippingCheckerRetailer())) {
            return DUTIES
        }

        val insiderBenefitsByBrand = insiderBrandBenefits
            ?: insiderBenefitService.getBenefitsByBrand(retailer, listOf(brand))
        val brandHasInsiderFreeDuties = insiderBenefitsByBrand[brand.token!!.toToken()]?.hasAnyFreeDuties() == true

        return if (brandHasInsiderFreeDuties) INSIDER_ELIGIBLE_DUTIES else DUTIES
    }

    private fun getPdpDutyStatus(
        retailer: Retailer?,
        brand: Brand,
        shipsFromCountry: Country,
        productToken: Token<PRODUCT>?,
    ): ShipmentDuties {
        if (ddpBrandEligibilityChecker.isDdpWhitelisted(brand.token!!.toToken())) return NO_DUTIES
        return getShipmentDutiesStatus(
            retailer = retailer,
            brand = brand,
            shipsFromCountry = shipsFromCountry,
            productToken = productToken,
        )
    }

    /**
     * Stands in for the monolith's FreeDutiesValidator.getFreeDutiesReason, which is a proto-plumbing adapter over
     * FreeDutiesReasonChecker. The rest of that interface operates on monolith order entities and is not needed here.
     *
     * Passing a null ddpWhitelisted is deliberate: it lets the checker resolve DDP status itself, which in Layout
     * reads the replicated brand_shipping_preferences view.
     */
    private fun hasFreeDuties(brand: Brand, retailer: Retailer): Boolean {
        val retailerCountry = retailer.defaultShippingAddress?.country
            ?: retailer.address?.country
            ?: retailer.country
        val destinationCountry = Country.fromIsoCode(retailerCountry) ?: return false
        val freeDutiesReason = freeDutiesReasonChecker.getFreeDutiesReason(
            brandShipsFrom = Country.fromIsoCode(brand.shipsFromCountry),
            retailer = FreeDutiesReasonChecker.FreeDutiesReasonCheckerRetailer(
                token = retailer.token!!.toToken(),
                country = destinationCountry,
            ),
            applicableMembershipBenefits = null,
            brandCountryInfo = brandCountryInfo(brand),
            ddpWhitelisted = null,
        )
        return freeDutiesReason != null
    }

    /** International free shipping only applies to non-North-American retailers. */
    private fun getInternationalFreeShippingMessages(
        retailer: Retailer,
        retailerCountry: Country,
        brand: Brand,
        textColor: String,
        useSmallPromo: Boolean?,
        isGeneratingInfoText: Boolean,
    ): List<InformationMessage> {
        if (!internationalFreeShippingChecker.isEligible(retailer.toInternationalFreeShippingCheckerRetailer())) {
            return listOf()
        }

        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val brandEligible = freeDutiesReasonChecker.isBrandEligibleForPromo(
            brandCountryInfo = brandCountryInfo(brand),
            retailer = FreeDutiesReasonChecker.FreeDutiesReasonCheckerRetailer(
                token = retailerToken,
                country = retailerCountry,
            ),
            brandToken = brand.token?.toToken(),
        )

        return when {
            !brandEligible && isGeneratingInfoText -> listOf()
            !brandEligible -> listOf(
                InformationMessage(
                    style = InformationMessage.Style.PROMO,
                    text = stringTranslator.get("international_free_shipping.promotional_string"),
                    textColor = textColor,
                ),
            )
            useSmallPromo == true -> listOf(getSmallFreeShippingMessage(textColor))
            else -> listOfNotNull(
                getInternationalFreeShippingMessage(
                    retailerToken = retailerToken,
                    retailerCountry = retailerCountry,
                    textColor = textColor,
                    isGeneratingInfoText = isGeneratingInfoText,
                ),
            )
        }
    }

    private fun getInternationalFreeShippingMessage(
        retailerToken: Token<RETAILER>,
        retailerCountry: Country,
        textColor: String,
        isGeneratingInfoText: Boolean,
    ): InformationMessage? {
        val updatedNudges = settings.get(
            identifier = retailerCountry,
            setting = InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2,
        )
        val helpLink = freeDutiesPromoHelpLink()

        if (!updatedNudges) {
            return if (isGeneratingInfoText) {
                null
            } else {
                InformationMessage(
                    style = InformationMessage.Style.PROMO,
                    text = stringTranslator.get("free_duties_promo.promotional_string"),
                    textColor = textColor,
                    tooltip = stringTranslator.get("free_duties_promo.promotional_string.tooltip"),
                    helpLink = helpLink,
                )
            }
        }

        val hasInternationalOrders = retailerHasInternationalOrdersCache.retailerHasManyInternationalOrders(
            retailerToken = retailerToken,
            retailerCountry = retailerCountry,
        ) == true
        val hasAvailableMembership = insiderEligibilityService.hasEligibleMembership(retailerToken)

        if (!hasInternationalOrders && !hasAvailableMembership) {
            if (!isGeneratingInfoText) return null
            return InformationMessage(
                style = InformationMessage.Style.REGULAR,
                text = stringTranslator.get("free_duties_promo.promotional_string_limited_time_offer"),
                compactText = stringTranslator.get(
                    "free_duties_promo.promotional_string_limited_time_offer_compact",
                    stringTranslator.get("free_duties_promo.promotional_string_limited_time_offer_phrase"),
                ),
                textColor = REGULAR_TEXT_COLOR,
                backgroundColor = NUDGE_BACKGROUND_COLOR,
                iconUrl = settings.get(InternationalRetailerSetting.INTERNATIONAL_NUDGE_ICON),
                type = InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO,
            )
        }

        if (!isGeneratingInfoText) return null
        return InformationMessage(
            style = InformationMessage.Style.REGULAR,
            text = stringTranslator.get("free_duties_promo.promotional_string"),
            textColor = textColor,
            tooltipTitle = stringTranslator.get("international_free_shipping.promotional_tooltip_title"),
            tooltip = stringTranslator.get("free_duties_promo.promotional_string.tooltip"),
            helpLink = helpLink,
            iconUrl = settings.get(InternationalRetailerSetting.INTERNATIONAL_NUDGE_ICON),
            type = InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO,
        )
    }

    private fun getSmallFreeShippingMessage(textColor: String): InformationMessage {
        return InformationMessage(
            style = InformationMessage.Style.REGULAR,
            text = stringTranslator.get("free_duties_promo.promotional_string.short"),
            textColor = textColor,
            tooltipTitle = stringTranslator.get("international_free_shipping.promotional_tooltip_title"),
            tooltip = stringTranslator.get("free_duties_promo.promotional_string.tooltip"),
            helpLink = freeDutiesPromoHelpLink(),
            iconUrl = settings.get(InternationalRetailerSetting.INTERNATIONAL_NUDGE_ICON),
            type = InformationMessage.Type.INTERNATIONAL_SHIPPING_PROMO,
        )
    }

    private fun getUSMCAMessage(helpLink: String): InformationMessage {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val ctaText = stringTranslator.get("pdp.shipping_and_policies.duties.cta_text").takeUnless { isMobileApp }

        return InformationMessage(
            style = InformationMessage.Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
            type = InformationMessage.Type.SHIPS_FROM,
            text = stringTranslator.get("pdp.shipping_and_policies.duties.usmca_compliant.eligibility"),
            textColor = REGULAR_TEXT_COLOR,
            iconUrl = ICON_URL,
            ctaText = ctaText,
            helpLink = if (ctaText != null) helpLink else null,
        )
    }

    private fun getUSTariffsMessage(
        shipsFromCountry: Country,
        madeInCountry: Country?,
        helpLink: String,
    ): InformationMessage {
        return InformationMessage(
            style = InformationMessage.Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
            type = InformationMessage.Type.SHIPS_FROM,
            text = getDutiesMessaging(stringTranslator.getCountryName(shipsFromCountry), madeInCountry),
            textColor = REGULAR_TEXT_COLOR,
            iconUrl = ICON_URL,
            ctaText = stringTranslator.get("pdp.shipping_and_policies.duties.cta_text"),
            helpLink = helpLink,
        )
    }

    private fun shipsFromMessage(text: String): InformationMessage {
        return InformationMessage(
            style = InformationMessage.Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
            type = InformationMessage.Type.SHIPS_FROM,
            text = text,
            textColor = REGULAR_TEXT_COLOR,
            iconUrl = ICON_URL,
        )
    }

    private fun getDutiesMessaging(shipsFromCountry: String, madeInCountry: Country?): String {
        return if (madeInCountry != null) {
            stringTranslator.get(
                "pdp.shipping_and_policies.duties.made_in_ships_from",
                stringTranslator.getCountryName(madeInCountry),
                shipsFromCountry,
            )
        } else {
            stringTranslator.get("pdp.shipping_and_policies.duties.ships_from", shipsFromCountry)
        }
    }

    private fun brandCountryInfo(brand: Brand): BrandCountryInfo = BrandCountryInfo(
        token = brand.token!!.toToken(),
        basedInCountry = Country.fromIsoCode(brand.basedIn),
        shipsFromCountry = Country.fromIsoCode(brand.shipsFrom),
    )

    private fun resolveShipsFromCountry(brand: Brand): Country {
        val brandToken = brand.token!!.toToken<BRAND>()
        return transactor.callReplicaReadOnly { session ->
            shipFromCountryResolver.getShipFromCountry(session, brandToken) ?: Country.USA
        }
    }

    private fun usmcaHelpLink(): String = urlFactoryBuilderProvider.get().build(true)
        .supportArticle(article = SupportArticle.USA_TAX, section = SUPPORT_ARTICLE_SECTION_USMCA)
        .toString()

    private fun usaTariffsHelpLink(): String = urlFactoryBuilderProvider.get().build(true)
        .supportArticle(
            article = SupportArticle.TARIFF_UPDATES_RETAILER_IMPACTS_2025,
            section = SUPPORT_ARTICLE_SECTION_DE_MINIMIS_IMPACT,
        )
        .toString()

    private fun freeDutiesPromoHelpLink(): String = urlFactoryBuilderProvider.get().build(true)
        .supportArticle(SupportArticle.FREE_DUTIES_PROMO)
        .toString()

    data class ProductPageShipsFromInfo(
        val message: InformationMessage,
        val dutyStatus: ShipmentDuties,
    )

    /**
     * Sealed rather than one type with a nullable `helpLink`, so that "a help link exists exactly for the
     * tariff-explaining duty statuses" is enforced by the constructors instead of re-checked by each consumer.
     * Consumers dispatch on the variant and read [LinkedShipsFromContext.helpLink] without a null check; the
     * `init` guards are what make the unreachable branches of those dispatches genuinely unreachable.
     */
    sealed interface ProductPageShipsFromContext {
        val shipsFromCountry: Country
        val dutyStatus: ShipmentDuties
    }

    data class PlainShipsFromContext(
        override val shipsFromCountry: Country,
        override val dutyStatus: ShipmentDuties,
    ) : ProductPageShipsFromContext {
        init {
            require(dutyStatus in setOf(NO_DUTIES, DUTIES, INSIDER_ELIGIBLE_DUTIES)) {
                "PlainShipsFromContext does not support $dutyStatus"
            }
        }
    }

    data class LinkedShipsFromContext(
        override val shipsFromCountry: Country,
        override val dutyStatus: ShipmentDuties,
        val helpLink: String,
    ) : ProductPageShipsFromContext {
        init {
            require(dutyStatus in setOf(USA_DUTIES, USMCA_DUTIES)) {
                "LinkedShipsFromContext does not support $dutyStatus"
            }
        }
    }

    enum class ShipmentDuties {
        NO_DUTIES,
        DUTIES,
        USA_DUTIES,
        INSIDER_ELIGIBLE_DUTIES,
        USMCA_DUTIES,
    }
}
