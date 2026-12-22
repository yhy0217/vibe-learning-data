package com.faire.pdp.information_sections

import com.faire.address.Country
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.UrlFactory
import com.faire.common.UserTranslateStringUtils
import com.faire.common.nullIfEmpty
import com.faire.common.toSlug
import com.faire.common.toToken
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionData
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.pdp.information_sections.attributes.AttributeMetafieldEntriesFetcher
import com.faire.pdp.producers.EcoFriendlyModalBuilder
import com.faire.product.GTINType
import com.faire.product.MaskSafetyNoticeProvider
import com.faire.product.getGTINTypeFromLength
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformationSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.ModalInformationSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.OptionLevelEntries
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.ProductInformationSubSectionEntry
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.UserTranslatedAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.UserTranslatedString
import com.faire.taxonomy.EcoFriendlyAttributeMapper
import com.faire.taxonomy.EcoFriendlyTaxonomyUtils
import com.faire.taxonomy.TaxonomyAttributeValueSorter
import com.faire.taxonomy.TaxonomyAttributeValueSortingOverridesProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import kotlin.collections.map

private const val MAX_PRODUCT_DESCRIPTION_INFORMATION_SECTION_ENTRY_LINES = 3L
private const val MAX_PRODUCT_DESCRIPTION_INFORMATION_SECTION_ENTRY_LINES_MOBILE = 3L
private const val MAX_PRODUCT_DETAILS_INFORMATION_SECTION_ENTRY_LINES = 2L
private const val MAX_ECO_FRIENDLY_INFORMATION_SECTION_ENTRY_LINES = 2L

@Singleton
class ProductInformationSectionsProvider @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val maskSafetyNoticeProvider: MaskSafetyNoticeProvider,
    private val ecoFriendlyTaxonomyUtils: EcoFriendlyTaxonomyUtils,
    private val productMeasurementsProvider: ProductMeasurementsProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val taxonomyAttributeValueSortingOverridesProvider: TaxonomyAttributeValueSortingOverridesProvider,
    private val attributeMetafieldEntriesFetcher: AttributeMetafieldEntriesFetcher,
    private val productInformationSectionsKinesisRecorder: ProductInformationSectionsKinesisRecorder,
) : FlashSaleProductInformationSectionsProvider {
    // TODO(FD-180192): Update the implementation to avoid populating unnecessary fields
    override fun getFlashSaleProductInformationSections(
        product: Product,
    ): List<ProductInformationSection> {
        val entries = attributeMetafieldEntriesFetcher.generateDetailsAttributeEntries(
            product = product,
        ).map { it.text }

        val detailsSection = createProductInformationSectionOrNull(
            sectionHeader = stringTranslator.get("product_information.detail_section_header"),
            entries = entries,
            sectionEntries = entries.mapNotNull { it.translated },
            renderingFormat = ProductInformationSection.Format.BULLET_LIST,
            type = ProductInformationSection.Type.DETAILS,
            maxLines = MAX_PRODUCT_DETAILS_INFORMATION_SECTION_ENTRY_LINES,
        )

        return listOfNotNull(detailsSection, getFlashSaleEcoFriendlySection(product))
    }

    fun getProductInformationSectionGroups(
        product: Product,
        userTranslatedProductDescription: UserTranslatedString?,
        madeInCountry: Country?,
        retailerCountry: Country?,
        isMobileApp: Boolean,
        sessionData: SessionData,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
    ): List<ProductInformationSectionGroup> {
        val maxDescriptionLines = maxDescriptionSectionPreviewLines(isMobileApp)

        val descriptionSubSection = getDescriptionSubSection(userTranslatedProductDescription)
        val detailsSubSection = getDetailsSubSection(
            product = product,
            madeInCountry = madeInCountry,
            retailerCountry = retailerCountry,
            taxonomyAttributes = taxonomyAttributes,
        )

        val ecoFriendlySubSection = getEcoFriendlySubSection(product, taxonomyAttributes)
        val ecoFriendlySection = ecoFriendlySubSection?.let { ecoFriendlySection ->
            ProductInformationSectionGroup(
                sections = listOf(ecoFriendlySection),
                type = GroupSectionType.ECO_FRIENDLY_SECTION.name,
                maxPreviewLines = MAX_ECO_FRIENDLY_INFORMATION_SECTION_ENTRY_LINES,
            )
        }

        val sectionGroups = if (isMobileApp) {
            val mainGrouping = listOfNotNull(descriptionSubSection, detailsSubSection)
            val mainSection = if (mainGrouping.isNotEmpty()) {
                ProductInformationSectionGroup(
                    sections = mainGrouping,
                    maxPreviewLines = MAX_PRODUCT_DESCRIPTION_INFORMATION_SECTION_ENTRY_LINES_MOBILE,
                    type = GroupSectionType.PRODUCT_INFORMATION.name,
                )
            } else {
                null
            }
            val safetySection = getSafetyInformationSubSection(product)?.let { safetySubSection ->
                ProductInformationSectionGroup(
                    sections = listOf(safetySubSection),
                    type = GroupSectionType.SAFETY_SECTION.name,
                )
            }

            listOfNotNull(
                mainSection,
                ecoFriendlySection,
                safetySection,
            )
        } else {
            listOfNotNull(
                descriptionSubSection?.let { description ->
                    ProductInformationSectionGroup(
                        sections = listOf(description),
                        type = GroupSectionType.PRODUCT_INFORMATION.name,
                        maxPreviewLines = maxDescriptionLines,
                    )
                },
                detailsSubSection?.let { details ->
                    ProductInformationSectionGroup(
                        sections = listOf(details),
                        type = GroupSectionType.DETAILS_SECTION.name,
                        maxPreviewLines = MAX_PRODUCT_DETAILS_INFORMATION_SECTION_ENTRY_LINES,
                    )
                },
                ecoFriendlySection,
            )
        }

        productInformationSectionsKinesisRecorder.recordInformationSections(
            productToken = product.token!!.toToken(),
            retailerToken = sessionData.retailerToken,
            informationSectionGroups = sectionGroups,
        )

        return sectionGroups
    }

    private fun getDescriptionSubSection(
        userTranslatedProductDescription: UserTranslatedString?,
    ): ProductInformationSubSection? {
        if (userTranslatedProductDescription == null) return null
        val sectionHeader = stringTranslator.get("product_information.new_description_section_header")

        return createProductInformationSubSectionOrNull(
            sectionHeader = sectionHeader,
            entries = listOf(ProductInformationSubSectionEntry(userTranslatedProductDescription)),
            type = ProductInformationSubSection.Type.DESCRIPTION,
        )
    }

    private fun getDetailsSubSection(
        product: Product,
        madeInCountry: Country?,
        retailerCountry: Country?,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): ProductInformationSubSection? {
        val finalizedEntries = attributeMetafieldEntriesFetcher.generateEntries(
            product = product,
            madeInCountry = madeInCountry,
            taxonomyAttributes = taxonomyAttributes,
        )

        val detailSubSectionEntries = finalizedEntries.map { entry ->
            ProductInformationSubSectionEntry(
                text = addTextBullet(entry.text),
                attribute = entry.attribute,
            )
        }
        val productOptionLevelEntriesMap = getProductOptionLevelEntriesMap(
            product = product,
            retailerCountry = retailerCountry,
        ).mapValues { entry ->
            OptionLevelEntries(
                entry.value.map { value ->
                    ProductInformationSubSectionEntry(
                        text = addTextBullet(value.text),
                        attribute = value.attribute,
                    )
                },
            )
        }.mapKeys { entry -> entry.key.id }

        return createProductInformationSubSectionOrNull(
            sectionHeader = stringTranslator.get("product_information.detail_section_header"),
            entries = detailSubSectionEntries,
            optionLevelEntriesByToken = productOptionLevelEntriesMap,
            type = ProductInformationSubSection.Type.DETAILS,
        )
    }

    private fun getProductOptionLevelEntriesMap(
        product: Product,
        retailerCountry: Country?,
    ): Map<Token<PRODUCT_OPTION>, List<AttributeEntry>> {
        val userLocaleKey = localeKeyProvider.get()

        return product.options.associate { productOption ->
            val optionMeasurementEntries = productMeasurementsProvider.getMeasurementEntries(
                measurements = productOption.measurements,
                userLocaleKey = userLocaleKey,
                retailerCountry = retailerCountry,
            )

            val skuEntry = productOption.brandCode?.trim()?.nullIfEmpty()?.let { sku ->
                AttributeEntry(
                    text = UserTranslateStringUtils.createForLocale(
                        stringTranslator.get("product_information.sku", sku),
                    ),
                    attribute = UserTranslatedAttribute(
                        name = UserTranslateStringUtils.createForLocale(
                            stringTranslator.get("product_information.sku_label"),
                        ),
                        value_ = UserTranslateStringUtils.createForLocale(sku),
                    ),
                )
            }

            val gtinEntry = productOption.gtin?.let { gtin ->
                gtinAttributeEntry(gtin)
            }
            val productOptionLevelEntries = optionMeasurementEntries + listOfNotNull(skuEntry, gtinEntry)

            productOption.token!!.toToken<PRODUCT_OPTION>() to productOptionLevelEntries
        }
    }

    // Please keep in sync with getFlashSaleEcoFriendlySection()
    private fun getEcoFriendlySubSection(
        product: Product,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): ProductInformationSubSection? {
        val ecoFriendlyDetails = getSortedEcoFriendlyAttributeValues(
            product = product,
        ).map { attributeValues ->
            val taxonomyAttribute = taxonomyAttributes.getValue(attributeValues.attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>())
            ProductInformationSubSectionEntry(
                text = attributeMetafieldEntriesFetcher.formatEntry(
                    attributeValues = attributeValues,
                    taxonomyAttribute = taxonomyAttribute,
                ),
                slateIcon = FaireIcon(
                    type = EcoFriendlyAttributeMapper.getEcoFriendlyAttributeSlateIcon(
                        taxonomyAttribute.slug!!,
                    ),
                    color = "#333333",
                ),
                tooltip = ProductInformationSubSection.Tooltip(
                    text = stringTranslator.get("production_information.eco_friendly_section.external_link_text"),
                ),
            )
        }
            .toList()

        val ecoFriendlyLearnMoreUrl = urlFactoryBuilderProvider
            .get()
            .build(viewOnTheWeb = true)
            .supportArticle(SupportArticle.ECO_FRIENDLY_PRODUCT_ATTRIBUTE_TAGS)
            .toString()

        return createProductInformationSubSectionOrNull(
            sectionHeader = stringTranslator.get("product_information.eco_friendly_section_header"),
            entries = ecoFriendlyDetails,
            optionLevelEntriesByToken = mapOf(),
            type = ProductInformationSubSection.Type.ECO_FRIENDLY,
            externalLink = ProductInformationSubSection.Link(
                url = ecoFriendlyLearnMoreUrl,
                text = stringTranslator.get("production_information.eco_friendly_section.external_link_text"),
            ),
            modalInformationSubSections = getEcoFriendlyModalInformation(product),
        )
    }

    // Please keep in sync with getEcoFriendlySubSection()
    private fun getFlashSaleEcoFriendlySection(
        product: Product,
    ): ProductInformationSection? {
        val ecoFriendlyDetails = getSortedEcoFriendlyAttributeValues(
            product = product,
        )
            .map { attributeValues ->
                attributeMetafieldEntriesFetcher.formatEntry(
                    attributeValues = attributeValues,
                    boldAttributeName = true,
                )
            }
            .toList()

        val ecoFriendlyLearnMoreUrl = urlFactoryBuilderProvider
            .get()
            .build(viewOnTheWeb = true)
            .supportArticle(SupportArticle.ECO_FRIENDLY_PRODUCT_ATTRIBUTE_TAGS)
            .toString()

        return createProductInformationSectionOrNull(
            sectionHeader = stringTranslator.get("product_information.eco_friendly_section_header"),
            entries = ecoFriendlyDetails,
            sectionEntries = ecoFriendlyDetails.mapNotNull { it.translated },
            renderingFormat = ProductInformationSection.Format.BULLET_LIST,
            type = ProductInformationSection.Type.ECO_FRIENDLY,
            maxLines = null,
            externalLinkText = stringTranslator.get("production_information.eco_friendly_section.external_link_text"),
            externalLinkUrl = ecoFriendlyLearnMoreUrl,
            attributeDetails = getEcoFriendlyAttributeDetails(product),
        )
    }

    private fun getEcoFriendlyModalInformation(product: Product): List<ModalInformationSection> {
        return getSortedEcoFriendlyAttributeValues(
            product = product,
        )
            .filter { it.attribute?.slug != null }
            .map { attributeValues ->
                val valueDetails = TaxonomyAttributeValueSorter.sortProductAttributeValues(
                    attributeValues.attribute!!.slug!!.toSlug(),
                    attributeValues.values.filter { attributeValue -> attributeValue.slug != null },
                    taxonomyAttributeValueSortingOverridesProvider.getAttributeValueSortingOverrides(),
                ).map { attributeValue ->
                    EcoFriendlyModalBuilder.attributeValueDetail(attributeValue, stringTranslator)
                }
                ModalInformationSection(
                    headerText = attributeValues.attribute!!.name,
                    valueDetails = valueDetails,
                    slateIcon = EcoFriendlyAttributeMapper.getEcoFriendlyModalSlateIcon(attributeValues.attribute!!.slug!!),
                )
            }.toList()
    }

    private fun getEcoFriendlyAttributeDetails(product: Product): List<ProductInformationSection.AttributeDetail> {
        return getSortedEcoFriendlyAttributeValues(
            product = product,
        )
            .filter { it.attribute?.slug != null }
            .map { attributeValues ->
                val filteredAttributeValues = attributeValues.values.filter { attributeValue -> attributeValue.slug != null }
                ProductInformationSection.AttributeDetail(
                    slateIcon = EcoFriendlyAttributeMapper.getEcoFriendlyAttributeIcon(attributeValues.attribute!!.slug!!),
                    name = attributeValues.attribute!!.name,
                    attributeValues = TaxonomyAttributeValueSorter.sortProductAttributeValues(
                        attributeValues.attribute!!.slug!!.toSlug(),
                        filteredAttributeValues,
                        taxonomyAttributeValueSortingOverridesProvider.getAttributeValueSortingOverrides(),
                    ).map { attributeValue ->
                        ProductInformationSection.AttributeDetail.AttributeValue(
                            name = attributeValue.value_,
                            description = EcoFriendlyAttributeMapper.getEcoFriendlyAttributeValueDescriptionKey(
                                attributeValue.slug!!,
                            )?.let { description -> stringTranslator.get(description) },
                        )
                    },
                )
            }
            .toList()
    }

    private fun getSafetyInformationSubSection(product: Product): ProductInformationSubSection? {
        val maskSafetyInformation = maskSafetyNoticeProvider.getMaskSafetyInformationForProduct(product) ?: return null

        val entry = UserTranslateStringUtils.createForLocale(
            translatedString = maskSafetyInformation.body,
        )

        return createProductInformationSubSectionOrNull(
            sectionHeader = maskSafetyInformation.title,
            entries = listOf(ProductInformationSubSectionEntry(entry)),
            type = ProductInformationSubSection.Type.SAFETY_INFORMATION,
        )
    }

    private fun createProductInformationSectionOrNull(
        sectionHeader: String? = null,
        entries: List<UserTranslatedString>,
        sectionEntries: List<String> = listOf(),
        productOptionLevelEntriesMap: Map<Token<PRODUCT_OPTION>, List<UserTranslatedString>> = mapOf(),
        type: ProductInformationSection.Type,
        maxLines: Long? = null,
        renderingFormat: ProductInformationSection.Format? = ProductInformationSection.Format.LINE_BREAKS,
        externalLinkUrl: String? = null,
        externalLinkText: String? = null,
        attributeDetails: List<ProductInformationSection.AttributeDetail> = listOf(),
    ): ProductInformationSection? {
        val optionLevelEntries = productOptionLevelEntriesMap.values.flatten()
        if (entries.isEmpty() && optionLevelEntries.isEmpty()) {
            return null
        }

        return ProductInformationSection(
            sectionHeader = sectionHeader,
            entries = entries,
            sectionEntries = sectionEntries,
            productOptionLevelEntries = productOptionLevelEntriesMap.entries.associate { entry ->
                entry.key.id to ProductInformationSection.OptionLevelEntries(entry.value)
            },
            type = type,
            sectionType = type.toString(),
            maxLines = maxLines,
            renderingFormat = renderingFormat,
            externalLinkUrl = externalLinkUrl,
            externalLinkText = externalLinkText,
            attributeDetails = attributeDetails,
        )
    }

    private fun createProductInformationSubSectionOrNull(
        sectionHeader: String? = null,
        entries: List<ProductInformationSubSectionEntry>,
        optionLevelEntriesByToken: Map<String, OptionLevelEntries> = mapOf(),
        type: ProductInformationSubSection.Type,
        externalLink: ProductInformationSubSection.Link? = null,
        modalInformationSubSections: List<ModalInformationSection> = listOf(),
        analyticsData: String? = null,
    ): ProductInformationSubSection? {
        val optionLevelEntries = optionLevelEntriesByToken.values.map { it.entries }.flatten()
        if (entries.isEmpty() && optionLevelEntries.isEmpty()) {
            return null
        }

        return ProductInformationSubSection(
            sectionHeaderText = sectionHeader,
            type = type,
            sectionType = type.name,
            entries = entries,
            optionLevelEntriesByOptionToken = optionLevelEntriesByToken,
            modalInformationSections = modalInformationSubSections,
            externalLink = externalLink,
            analyticsId = TokenCharGenerators.SECURE.generate(25),
            analyticsData = analyticsData,
        )
    }

    private fun getSortedEcoFriendlyAttributeValues(
        product: Product,
    ): Sequence<ProductTaxonomyAttributeValues> {
        val ecoFriendlyAttributeTokens = ecoFriendlyTaxonomyUtils.ecoFriendlyTaxonomyAttributeTokens()
        // Map attribute tokens to preserve the order specified in the taxonomy setting
        return ecoFriendlyAttributeTokens
            .asSequence()
            .mapNotNull { token ->
                product.attributeValues.firstOrNull { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() == token }
            }
    }

    private fun addTextBullet(userTranslatedString: UserTranslatedString): UserTranslatedString {
        return userTranslatedString.copy(
            translated = "• ${userTranslatedString.translated}",
            original = userTranslatedString.original?.let { "• $it" },
        )
    }

    private fun maxDescriptionSectionPreviewLines(
        isMobileApp: Boolean,
    ): Long {
        if (isMobileApp) return MAX_PRODUCT_DESCRIPTION_INFORMATION_SECTION_ENTRY_LINES_MOBILE

        return MAX_PRODUCT_DESCRIPTION_INFORMATION_SECTION_ENTRY_LINES
    }

    private fun gtinAttributeEntry(gtin: String): AttributeEntry {
        val gtinType = gtin.getGTINTypeFromLength()
        val text = stringTranslator.get(getGTINTextString(gtinType), gtin)
        val name = stringTranslator.get(getGTINNameString(gtinType))
        return AttributeEntry(
            text = UserTranslateStringUtils.createForLocale(text),
            attribute = UserTranslatedAttribute(
                name = UserTranslateStringUtils.createForLocale(name),
                value_ = UserTranslateStringUtils.createForLocale(gtin),
            ),
        )
    }

    private fun getGTINNameString(gtinType: GTINType): String {
        return when (gtinType) {
            GTINType.UPC -> "product_information.attributes.type.upc"
            GTINType.EAN -> "product_information.attributes.type.ean"
            GTINType.OTHER -> "product_information.attributes.type.gtin"
        }
    }

    private fun getGTINTextString(gtinType: GTINType): String {
        return when (gtinType) {
            GTINType.UPC -> "product_information.attributes.upc"
            GTINType.EAN -> "product_information.attributes.ean"
            GTINType.OTHER -> "product_information.attributes.gtin"
        }
    }

    data class AttributeEntry(
        val text: UserTranslatedString,
        val attribute: UserTranslatedAttribute?,
    )
}

enum class GroupSectionType {
    PRODUCT_INFORMATION,
    DETAILS_SECTION,
    ECO_FRIENDLY_SECTION,
    SAFETY_SECTION,
}
