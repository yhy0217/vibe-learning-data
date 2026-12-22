package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.pdp.producers.MaterialMetafieldFilter
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.GTINType
import com.faire.product.getGTINTypeFromLength
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.ProductMetafields
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`.
 *
 * [EnhancedProductProducer.EnhancedProductData] is still needed, unlike in the sibling sections, because the
 * SKU and GTIN subsections are scoped to individual options via
 * [CategoryInformationSubsection.productOptionsToDisplayThisFor]. They must be built from the same option list
 * the page renders — the enhanced one, after prepack fake options and inactive/preorder filtering — or they
 * would reference options that are not on the page.
 */
@Singleton
@RunOnRequestThread
internal class DetailsInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        productData: EnhancedProductProducer.EnhancedProductData,
        productMetafields: ProductMetafields,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): CategoryInformationSection? {
        val perOptionSubsections = perOptionSubsections(productData.product.options)

        val productLanguageToken = settings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307).toToken<TAXONOMY_ATTRIBUTE>()
        val dedicatedSectionAttributes = TaxonomyAttributeVisibilityResolver.dedicatedSectionAttributes(settings)

        val taxonomyAttributeSubsections = attributeValues
            .asSequence()
            .filter { TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(it, taxonomyAttributes) }
            .filter { !dedicatedSectionAttributes.contains(it.attribute) }
            .filter { it.attribute?.token != productLanguageToken.id }
            .mapNotNull { attributeSubsection(it, taxonomyAttributes) }
            .sortedBy { it.label() }
            .toList()

        val metafieldSubsections = displayedMetafields(productMetafields, attributeValues)
            .asSequence()
            .mapNotNull { metafieldSubsection(it) }
            .sortedBy { it.label() }
            .toList()

        val productLanguageSubsection = attributeValues
            .firstOrNull { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() == productLanguageToken }
            ?.let { attributeSubsection(it, taxonomyAttributes) }

        val subsections =
            perOptionSubsections +
                listOfNotNull(madeInSubsection(productData.madeIn)) +
                taxonomyAttributeSubsections +
                metafieldSubsections +
                listOfNotNull(productLanguageSubsection)
        if (subsections.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.details.section_title")),
            subsections = subsections,
        )
    }

    // The legacy Details section (AttributeMetafieldEntriesFetcher) always surfaced country of
    // origin, so we mirror that here. The shipping section also mentions "Made in {country}" for
    // some duty scenarios; for now we intentionally show it in both places rather than
    // conditionally hiding it from Details.
    private fun madeInSubsection(madeInCountry: Country?): CategoryInformationSubsection? {
        val countryName = madeInCountry?.let { stringTranslator.getCountryName(it) } ?: return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(
            label = stringTranslator.get("pdp.details.made_in_label"),
            value = countryName,
        )
    }

    private fun displayedMetafields(
        productMetafields: ProductMetafields,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): List<ProductMetafield> {
        val metafields = productMetafields.productMetafields
        if (!settings.get(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120)) return metafields

        val lqMaterialsSlugs = buildSet {
            addAllNonBlank(settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG), settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG))
        }
        val structuredMaterialsSlugs = buildSet {
            addAll(settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS))
            addAll(settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS))
        }
        return MaterialMetafieldFilter.filterMaterialMetafields(
            metafields = metafields,
            attributeValues = attributeValues,
            lqMaterialsSlugs = lqMaterialsSlugs,
            structuredMaterialsSlugs = structuredMaterialsSlugs,
            excludedStructuredAttributeTokens = settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS).toSet(),
        )
    }

    private fun CategoryInformationSubsection.label(): String {
        return faireText?.text?.segments?.firstOrNull()?.content.orEmpty()
    }

    private fun perOptionSubsections(options: List<ProductOption>): List<CategoryInformationSubsection> =
        options.flatMap { option ->
            val optionToken = option.token ?: return@flatMap listOf()
            listOfNotNull(
                skuSubsection(option, optionToken),
                gtinSubsection(option, optionToken),
            )
        }

    private fun skuSubsection(
        option: ProductOption,
        optionToken: String,
    ): CategoryInformationSubsection? {
        val sku = option.brandCode?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(
            label = stringTranslator.get("pdp.details.sku_label"),
            value = sku,
            productOptionsToDisplayThisFor = listOf(optionToken),
        )
    }

    private fun gtinSubsection(
        option: ProductOption,
        optionToken: String,
    ): CategoryInformationSubsection? {
        val gtin = option.gtin?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(
            label = stringTranslator.get(gtinLabelKey(gtin.getGTINTypeFromLength())),
            value = gtin,
            productOptionsToDisplayThisFor = listOf(optionToken),
        )
    }

    private fun gtinLabelKey(gtinType: GTINType): String = when (gtinType) {
        GTINType.UPC -> "pdp.details.upc_label"
        GTINType.EAN -> "pdp.details.ean_label"
        GTINType.OTHER -> "pdp.details.gtin_label"
    }

    private fun attributeSubsection(
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): CategoryInformationSubsection? {
        val taxonomyAttribute = attributeValues.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()
            ?.let { taxonomyAttributes[it] }
        val name = taxonomyAttribute?.name ?: attributeValues.attribute?.name
        if (name.isNullOrBlank()) {
            logger.warn(
                "Taxonomy attribute on PDP Details has no name; skipping",
                mapOf("attributeSlug" to (attributeValues.attribute?.slug ?: "")),
            )
            return null
        }

        val value = formatAttributeValue(attributeValues) ?: return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(label = "$name:", value = value)
    }

    /**
     * Mirrors the monolith Details formatting: the free-form `strValue`, else the sorted constrained values joined
     * with ", ". Numeric attributes are not rendered.
     */
    private fun formatAttributeValue(attributeValues: ProductTaxonomyAttributeValues): String? {
        val textValue = attributeValues.values.firstOrNull()?.strValue?.takeIf { it.isNotBlank() }
        if (textValue != null) return textValue

        return attributeValues.values
            .mapNotNull { it.value_?.takeIf { v -> v.isNotBlank() } }
            .sorted()
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ")
    }

    private fun metafieldSubsection(metafield: ProductMetafield): CategoryInformationSubsection? {
        if (metafield.name.isBlank() || metafield.value.isBlank()) return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(label = "${metafield.name}:", value = metafield.value)
    }
}

private fun MutableSet<String>.addAllNonBlank(vararg tokens: String) {
    tokens.filter { it.isNotBlank() }.forEach(::add)
}
