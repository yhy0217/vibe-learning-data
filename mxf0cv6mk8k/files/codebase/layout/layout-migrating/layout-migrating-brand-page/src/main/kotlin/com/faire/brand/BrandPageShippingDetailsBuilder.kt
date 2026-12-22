package com.faire.brand

import com.faire.address.Country
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageMadeInCountriesFetcher
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.runIf
import com.faire.common.toToken
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.ImageOrIconElement
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.proto.data.ShippingDetails.ShippingDetailsModal
import com.faire.proto.data.ShippingDetails.ShippingDetailsModal.ShippingDetailsModalSection
import com.faire.proto.data.SlateTextElement
import com.faire.proto.data.SlateTextStyle
import com.faire.proto.data.SlateTextStyle.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_SHIPS_FROM_SHIPPING_DETAILS_COPY_260826
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60 as INSIDER_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_SHADE_60 as INSIDER_TEXT_COLOR

private const val MODAL_MAX_LINES = 100

private val INSIDER_ICON = FaireIcon(
    type = INSIDER_KEY,
    colorToken = INSIDER_ICON_COLOR,
)

/**
 * The shared, runtime-independent computation behind the brand page's shipping details (the `/header` field and the
 * `/shipping-details/{addr}` endpoint). It holds all of the copy, section and delivery-window logic and none of the
 * data access: every runtime (the backend, and Layout) loads the inputs below with its own data access and passes
 * them in. It must stay free of `Transactor`/`ReadSession`, session and request-scoped lookups.
 *
 * What each runtime has to supply:
 *  - [brand]: the brand proto as the brand page serves it. [Brand.shipsFromAddress] must already be resolved (the
 *    delivery window reads it), as must the lead times, [Brand.madeIn] and [Brand.token].
 *  - [retailer]: the viewing retailer, or null when logged out or when a brand views its own page.
 *  - [shipsToAddress]: the already-resolved destination, or null when none resolves. The header path runs the
 *    user/retailer fallback chain to resolve it. The `/shipping-details` path passes null because it does not include
 *    a delivery estimate. The core never resolves it.
 *  - [shipsFromCountry]: the brand's ship-from country, already defaulted to [Country.USA] by the runtime when
 *    nothing resolves.
 *  - [shipmentDutiesStatus]: the duty classification for this brand and retailer with no product in scope, computed by the
 *    runtime's own duties generator.
 *  - [freeShippingDisplayText]: the evergreen free-shipping promo, or null.
 *  - [isForFbfBenefits]: whether the Faire Source (FBF) copy applies.
 *
 * The only collaborators are the request-context services both runtimes bind ([StringTranslator], [Settings],
 * [UrlFactory], [ShippingTimeRangeEstimator], [DdpBrandEligibilityChecker]) and [BrandPageMadeInCountriesFetcher].
 * The made-in lookup and the DDP check are deliberately not inputs: both are only needed for some outcomes (the
 * made-in set only for [ShippingDetailsDutiesStatus.USA_DUTIES], the DDP check only when duties apply), and loading
 * them eagerly in every shell would add reads the backend does not make today.
 */
@Singleton
class BrandPageShippingDetailsBuilder @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
    private val brandPageMadeInCountriesFetcher: BrandPageMadeInCountriesFetcher,
    private val ddpBrandEligibilityChecker: DdpBrandEligibilityChecker,
    private val settings: Settings,
) {
    fun build(
        brand: Brand,
        retailer: Retailer?,
        shipsToAddress: ShippingCostAddressData?,
        shipsFromCountry: Country,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        freeShippingDisplayText: PromoDisplayInfo?,
        isForFbfBenefits: Boolean,
        includeDeliveryEstimate: Boolean,
    ): ShippingDetails? {
        val brandToken = brand.token!!.toToken<BRAND>()
        val retailerToken = retailer?.token?.toToken<RETAILER>()

        // Only relevant when duties would otherwise apply (e.g. NO_DUTIES already covers same-country
        // and EU-to-EU shipments, so there's nothing for DDP to be covering in those cases).
        val isDdpWhitelisted = shipmentDutiesStatus != ShippingDetailsDutiesStatus.NO_DUTIES &&
            ddpBrandEligibilityChecker.isDdpWhitelisted(brandToken)

        val generalShippingInfoSection = generateGeneralShippingInfoSection(
            brand = brand,
            retailerToken = retailerToken,
            shipsToAddress = shipsToAddress,
            shipsFromCountry = shipsFromCountry,
            shipmentDutiesStatus = shipmentDutiesStatus,
            isForFbfBenefits = isForFbfBenefits,
            isDdpWhitelisted = isDdpWhitelisted,
            includeDeliveryEstimate = includeDeliveryEstimate,
        )
        if (includeDeliveryEstimate && generalShippingInfoSection == null) {
            return null
        }

        val distinctImportDutiesInfoSection = if (isDdpWhitelisted) {
            null
        } else {
            generateDistinctImportDutiesShippingInfoSection(
                brandToken = brandToken,
                shipsFromCountry = shipsFromCountry,
                brandMadeInCountry = brand.madeIn?.let { Country.fromIsoCode(it) },
                shipmentDutiesStatus = shipmentDutiesStatus,
            )
        }

        val ddpWhitelistedInfoSection = if (isDdpWhitelisted) generateDdpWhitelistedInfoSection() else null

        val freeShippingInfoSection = generateFreeShippingInfoSection(freeShippingDisplayText)

        val ctaText = if (shipmentDutiesStatus == ShippingDetailsDutiesStatus.USA_DUTIES && !isDdpWhitelisted) {
            stringTranslator.get("brand_view.shipping_details.distinct_duties.cta_text")
        } else {
            stringTranslator.get("brand_view.shipping_details.cta_text")
        }

        return ShippingDetails(
            text = if (includeDeliveryEstimate) {
                generateGetItByInformationMessage(brand, retailerToken, shipsToAddress)
            } else {
                null
            },
            ctaText = ctaText,
            modal = ShippingDetailsModal(
                icon = FaireIcon(
                    type = FaireIcon.Type.SHIPPING,
                    colorToken = ColorTokenKey.ACTION_ICON_DEFAULT,
                    backgroundColorToken = ColorTokenKey.ACTION_SURFACE_SUBDUED,
                ),
                title = stringTranslator.get("brand_view.shipping_details.modal.title"),
                sections = listOfNotNull(
                    generalShippingInfoSection,
                    distinctImportDutiesInfoSection,
                    ddpWhitelistedInfoSection,
                    freeShippingInfoSection,
                ),
            ),
        )
    }

    private fun getDeliveryWindow(
        brand: Brand,
        retailerToken: Token<RETAILER>?,
        shipsToAddress: ShippingCostAddressData?,
    ): String? {
        val shipsFromAddress = brand.shipsFromAddress?.let { ShippingCostAddressData.fromAddress(it) }

        return shippingTimeRangeEstimator.getDeliveryWindow(
            lowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
            leadTimeDays = brand.leadTimeDays,
            shipsFrom = shipsFromAddress,
            shipsTo = shipsToAddress,
            retailerToken = retailerToken,
        )
    }

    private fun generateGetItByInformationMessage(
        brand: Brand,
        retailerToken: Token<RETAILER>?,
        shipsToAddress: ShippingCostAddressData?,
    ): String? {
        val deliveryWindow = getDeliveryWindow(brand, retailerToken, shipsToAddress) ?: return null
        return stringTranslator.get("brand_view.get_it_by.unbolded", deliveryWindow)
    }

    private fun generateGeneralShippingInfoSection(
        brand: Brand,
        retailerToken: Token<RETAILER>?,
        shipsToAddress: ShippingCostAddressData?,
        shipsFromCountry: Country,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        isForFbfBenefits: Boolean,
        isDdpWhitelisted: Boolean,
        includeDeliveryEstimate: Boolean,
    ): ShippingDetailsModalSection? {
        if (!includeDeliveryEstimate) {
            return generateShipsFromInfoSection(
                shipsFromCountry = shipsFromCountry,
                shipmentDutiesStatus = shipmentDutiesStatus,
                isDdpWhitelisted = isDdpWhitelisted,
            )
        }

        val deliveryWindow = getDeliveryWindow(brand, retailerToken, shipsToAddress) ?: return null

        val shipsFromCountryTranslation = stringTranslator.getCountryName(shipsFromCountry)
        val shipsFromMessage = if (shipmentDutiesStatus != ShippingDetailsDutiesStatus.USA_DUTIES) {
            val countryMessage = shipsFromCountryMessage(shipsFromCountryTranslation)
            val nestedDutiesMessage = if (isDdpWhitelisted) "" else getNestedDutiesMessage(shipmentDutiesStatus)
            "$countryMessage $nestedDutiesMessage".trim()
        } else {
            null
        }

        return if (isForFbfBenefits) {
            ShippingDetailsModalSection(
                title = stringTranslator
                    .get("brand_view.faire_source.delivers_by", deliveryWindow)
                    .toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS),
                bodyTexts = listOf(
                    stringTranslator.get(
                        "brand_view.faire_source.delivers_by.details",
                        brand.upperBoundLeadTimeDays ?: settings.get(FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS),
                    ).toShippingDetailsTextElement(),
                ),
                ctaText = stringTranslator.get("brand_view.faire_source.delivers_by.details.learn_more"),
                ctaLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                    .supportArticle(SupportArticle.FAIRE_SOURCE).toString(),
            )
        } else {
            ShippingDetailsModalSection(
                title = stringTranslator
                    .get("brand_view.delivers_by", deliveryWindow)
                    .toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS),
                bodyTexts = listOfNotNull(
                    stringTranslator.get("brand_view.delivers_by.details").toShippingDetailsTextElement(),
                    shipsFromMessage?.toShippingDetailsTextElement(),
                ),
            )
        }
    }

    private fun generateShipsFromInfoSection(
        shipsFromCountry: Country,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        isDdpWhitelisted: Boolean,
    ): ShippingDetailsModalSection? {
        if (shipmentDutiesStatus == ShippingDetailsDutiesStatus.USA_DUTIES) {
            return null
        }

        val shipsFromCountryTranslation = stringTranslator.getCountryName(shipsFromCountry)
        val countryMessage = shipsFromCountryMessage(shipsFromCountryTranslation)
        val nestedDutiesMessage = if (isDdpWhitelisted) "" else getNestedDutiesMessage(shipmentDutiesStatus)
        return ShippingDetailsModalSection(
            title = countryMessage.toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS),
            bodyTexts = listOfNotNull(
                nestedDutiesMessage.takeIf { it.isNotEmpty() }?.toShippingDetailsTextElement(),
            ),
        )
    }

    private fun generateDistinctImportDutiesShippingInfoSection(
        brandToken: Token<BRAND>,
        shipsFromCountry: Country,
        brandMadeInCountry: Country?,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
    ): ShippingDetailsModalSection? {
        val distinctDutiesMessage = getUSRetailerDutiesMessage(
            brandToken = brandToken,
            shipsFromCountry = shipsFromCountry,
            brandMadeInCountry = brandMadeInCountry,
            shipmentDutiesStatus = shipmentDutiesStatus,
        ) ?: return null

        val ctaLink = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .supportArticle(
                article = SupportArticle.TARIFF_UPDATES_RETAILER_IMPACTS_2025,
                section = DE_MINIMIS_IMPACT_SECTION,
            )

        val title = stringTranslator.get("brand_view.shipping_details.modal.distinct_import_duties.title.v2")
        return ShippingDetailsModalSection(
            title = title.toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS),
            bodyTexts = listOf(distinctDutiesMessage.toShippingDetailsTextElement()),
            ctaText = stringTranslator.get("brand_view.distinct_import_duties.cta_text"),
            ctaLink = ctaLink.toString(),
        )
    }

    private fun generateDdpWhitelistedInfoSection(): ShippingDetailsModalSection {
        return ShippingDetailsModalSection(
            title = stringTranslator
                .get("brand_view.shipping_details.modal.ddp_whitelisted.title")
                .toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS),
            bodyTexts = listOf(
                stringTranslator.get("brand_view.shipping_details.modal.ddp_whitelisted.subtext")
                    .toShippingDetailsTextElement(),
            ),
        )
    }

    private fun generateFreeShippingInfoSection(
        freeShippingPromoDisplayInfo: PromoDisplayInfo?,
    ): ShippingDetailsModalSection? {
        if (freeShippingPromoDisplayInfo == null) return null

        val title = if (freeShippingPromoDisplayInfo.type == INSIDER_UPSELL_LABEL) {
            freeShippingPromoDisplayInfo.title.toShippingDetailsTextElement(
                textDecorator = TextDecorator.EMPHASIS,
                colorTokenKey = INSIDER_TEXT_COLOR,
                prefixIcon = INSIDER_ICON,
            )
        } else {
            freeShippingPromoDisplayInfo.title.toShippingDetailsTextElement(textDecorator = TextDecorator.EMPHASIS)
        }

        val description = (freeShippingPromoDisplayInfo as? CondensedModalActionDisplayInfo)
            ?.promoModalDetails
            ?.description
            ?.toShippingDetailsTextElement()
            ?: return null

        return ShippingDetailsModalSection(title = title, bodyTexts = listOf(description))
    }

    private fun getNestedDutiesMessage(shipmentDutiesStatus: ShippingDetailsDutiesStatus): String {
        return when (shipmentDutiesStatus) {
            ShippingDetailsDutiesStatus.NO_DUTIES, ShippingDetailsDutiesStatus.USMCA_DUTIES, ShippingDetailsDutiesStatus.USA_DUTIES -> ""
            ShippingDetailsDutiesStatus.DUTIES -> stringTranslator.get("brand_view.shipping_details.modal.duties_message")
            ShippingDetailsDutiesStatus.INSIDER_ELIGIBLE_DUTIES -> stringTranslator.get(
                key = "brand_view.shipping_details.modal.additional_fees",
            )
        }
    }

    private fun getUSRetailerDutiesMessage(
        brandToken: Token<BRAND>,
        shipsFromCountry: Country,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        brandMadeInCountry: Country?,
    ): String? {
        if (shipmentDutiesStatus != ShippingDetailsDutiesStatus.USA_DUTIES) return null

        val shipsFromCountryTranslation = stringTranslator.getCountryName(shipsFromCountry)
        val catalogMadeInCountries = brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken)
        val madeInCountries = (catalogMadeInCountries + setOfNotNull(brandMadeInCountry))
            .sortedWith(
                compareByDescending<Country> { it == Country.CHN }
                    .thenBy { stringTranslator.getCountryName(it, useAbbreviation = false) },
            )
        val madeInCountriesToDisplay = madeInCountries.take(2)
        val otherMadeInCountries = madeInCountries.drop(2)

        if (madeInCountries.isEmpty()) {
            return stringTranslator.get("brand_view.us_import_duties.ships_from_only", shipsFromCountryTranslation)
        }

        val madeInCountryTranslationsForDisplay = madeInCountriesToDisplay.asSequence()
            .map { stringTranslator.getCountryName(it, useAbbreviation = false) }
            .runIf(otherMadeInCountries.isNotEmpty()) {
                plus(
                    stringTranslator.get(
                        "brand_view.us_import_duties.country_list_terminator",
                        otherMadeInCountries.size,
                    ),
                )
            }
            .toList()
        val translatedMadeInList = stringTranslator.concatenateListWithAnd(madeInCountryTranslationsForDisplay)

        return stringTranslator.get(
            "brand_view.us_import_duties.ships_from_and_made_in",
            translatedMadeInList,
            shipsFromCountryTranslation,
        )
    }

    private fun shipsFromCountryMessage(shipsFromCountryTranslation: String): String =
        if (settings.get(ENABLE_SHIPS_FROM_SHIPPING_DETAILS_COPY_260826)) {
            stringTranslator.get(
                "brand_view.shipping_details.modal.ships_from",
                mapOf("shipsFromCountry" to shipsFromCountryTranslation),
            )
        } else {
            stringTranslator.get(
                "brand_view.shipping_details.modal.shipping_country",
                shipsFromCountryTranslation,
            )
        }

    companion object {
        const val DE_MINIMIS_IMPACT_SECTION = "4"
    }
}

private fun String.toShippingDetailsTextElement(
    colorTokenKey: ColorTokenKey? = null,
    prefixIcon: FaireIcon? = null,
    textDecorator: TextDecorator? = null,
    textStyleType: TextStyleType = TextStyleType.PARAGRAPH,
): SlateTextElement {
    return SlateTextElement(
        style = SlateTextStyle(
            type = textStyleType,
            color = colorTokenKey,
            maxLines = MODAL_MAX_LINES,
            decorators = listOfNotNull(textDecorator),
        ),
        prefixImageOrIconElement = prefixIcon?.let { ImageOrIconElement(icon = prefixIcon) },
        text = this,
    )
}
