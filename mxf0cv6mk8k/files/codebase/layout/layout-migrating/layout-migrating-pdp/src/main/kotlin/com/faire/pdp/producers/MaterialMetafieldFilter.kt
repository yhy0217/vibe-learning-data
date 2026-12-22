package com.faire.pdp.producers

import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.taxonomy.ProductMetafield

private val MATERIAL_METAFIELD_NAMES = setOf(
    "material",
    "fabric",
)

/**
 * Suppresses LQ-generated "Material" / "Fabric" metafields when the Materials section renders a value, so Details
 * cannot contradict the brand-maintained Materials section. Metafields are written once by an offline LLM job and
 * never refreshed, so they go stale when a brand edits its listing, and brands cannot see or edit them.
 *
 * "Renders a value" must match MaterialsInfoSectionProducer (monolith and Layout): LQ slugs count any non-blank
 * value, structured slugs skip [excludedStructuredAttributeTokens], and values resolve by attribute type. A looser
 * check would hide the metafield on products whose Materials section is empty, leaving no material info at all.
 *
 * Shared by the monolith and Layout Details producers so the two cannot drift into filtering differently.
 */
object MaterialMetafieldFilter {
    fun filterMaterialMetafields(
        metafields: List<ProductMetafield>,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        lqMaterialsSlugs: Set<String>,
        structuredMaterialsSlugs: Set<String>,
        excludedStructuredAttributeTokens: Set<String>,
    ): List<ProductMetafield> {
        val materialsSectionHasValue = attributeValues.any { attributeValue ->
            val slug = attributeValue.attribute?.slug
            val isExcluded = attributeValue.attribute?.token in excludedStructuredAttributeTokens
            val rendersInMaterials = slug in lqMaterialsSlugs || (slug in structuredMaterialsSlugs && !isExcluded)
            rendersInMaterials && attributeValue.renderedValues().any { it.isNotBlank() }
        }
        if (!materialsSectionHasValue) {
            return metafields
        }

        return metafields.filterNot { it.name.trim().lowercase() in MATERIAL_METAFIELD_NAMES }
    }

    private fun ProductTaxonomyAttributeValues.renderedValues(): List<String> = when (attribute?.type) {
        TaxonomyAttributeType.TEXT,
        TaxonomyAttributeType.SHORT_STRING,
        TaxonomyAttributeType.LONG_STRING,
        -> listOfNotNull(values.firstOrNull()?.strValue)
        TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
        TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
        TaxonomyAttributeType.TAXONOMY_ATTRIBUTE_TYPE_UNKNOWN,
        null,
        -> values.mapNotNull { it.value_ }
        TaxonomyAttributeType.INTEGER,
        TaxonomyAttributeType.DECIMAL,
        TaxonomyAttributeType.PERCENTAGE,
        -> listOf()
    }
}
