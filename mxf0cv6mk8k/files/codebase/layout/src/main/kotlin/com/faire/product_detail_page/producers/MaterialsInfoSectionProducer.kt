package com.faire.product_detail_page.producers

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`. The monolith
 * threads its `EnhancedProductData` through these helpers only to reach that field, so this port takes the
 * values directly and needs no product input at all.
 */
@Singleton
@RunOnRequestThread
internal class MaterialsInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): CategoryInformationSection? {
        val material = materialValues(attributeValues)
        val fabric = fabricValues(attributeValues)

        val values = (material + fabric).distinct().sorted()
        if (values.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.materials.section_title")),
            subsections = values.map(CategoryInformationSectionBuilders::faireTextSubsection),
        )
    }

    // Material values prefer the LQ-extracted attribute; otherwise fall back to the structured brand
    // material attributes (MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS).
    private fun materialValues(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): List<String> {
        val lqValues = attributeValuesForSlug(attributeValues, settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG))
        if (lqValues.isNotEmpty()) return lqValues
        val slugs = settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS).toSet()
        return structuredValues(attributeValues, slugs)
    }

    // Fabric values are folded into the Materials section, computed independently of material values so
    // they are not suppressed when an LQ material value is present: prefer the LQ-extracted fabric
    // attribute; otherwise fall back to the brand-provided fabric attributes (FABRIC_TAXONOMY_ATTRIBUTE_SLUGS).
    private fun fabricValues(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): List<String> {
        val lqValues = attributeValuesForSlug(attributeValues, settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG))
        if (lqValues.isNotEmpty()) return lqValues
        val slugs = settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS).toSet()
        return structuredValues(attributeValues, slugs)
    }

    // Returns the non-blank values for the single taxonomy attribute identified by [slug].
    // A blank slug (setting unset) yields no values.
    private fun attributeValuesForSlug(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        slug: String,
    ): List<String> {
        if (slug.isBlank()) return listOf()
        return attributeValues
            .asSequence()
            .filter { it.attribute?.slug == slug }
            .flatMap(::attributeStringValues)
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()
    }

    private fun structuredValues(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        slugs: Set<String>,
    ): List<String> {
        val gptGeneratedTokens = settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS).toSet()

        return attributeValues
            .asSequence()
            .filter { it.attribute?.slug in slugs }
            .filter { it.attribute?.token !in gptGeneratedTokens }
            .flatMap(::attributeStringValues)
            .distinct()
            .sorted()
            .toList()
    }

    // Mirrors AttributeMetafieldEntriesFetcher.formatAttributeValues for the categorical types
    // materials and fabric use, but returns individual values instead of an "and"-joined string.
    // Numeric types are not expected in the material/fabric attributes and are logged so we can
    // clean up the setting.
    private fun attributeStringValues(attributeValues: ProductTaxonomyAttributeValues): List<String> {
        val type = attributeValues.attribute?.type
        val values = TaxonomyAttributeStringValuesResolver.resolve(type, attributeValues.values)
        if (values != null) return values

        logger.warn(
            "Unexpected numeric taxonomy attribute type in PDP Materials section",
            mapOf(
                "attributeSlug" to (attributeValues.attribute?.slug ?: ""),
                "type" to type?.name.orEmpty(),
            ),
        )
        return listOf()
    }
}
