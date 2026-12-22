package com.faire.layout.retailer_assistant

import com.faire.common.mapNotNullToSet
import com.faire.layout.taxonomy.ProductTaxonomyAttributeValuesWithStringIdentifiers
import com.faire.localization.LocalizableStringIdentifier
import com.faire.pdp.producers.MaterialMetafieldFilter
import com.faire.pdp.producers.MeasurementMetafieldFilter
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver.DedicatedSectionAttributes
import com.faire.product_detail_page.producers.TaxonomyAttributeStringValuesResolver
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.ProductMetafield
import java.math.BigDecimal

private const val PERCENT_SCALE = 2

internal object RetailerAssistantProductAttributeFormatter {
    fun format(
        attributeValues: List<ProductTaxonomyAttributeValuesWithStringIdentifiers>,
        strValueTranslations: Map<LocalizableStringIdentifier, String>,
        excludedAttributeTokens: Set<String>,
        dedicatedSectionAttributes: DedicatedSectionAttributes,
        metafields: List<ProductMetafield> = listOf(),
        optionMeasurements: List<Measurements?> = listOf(),
        materialFilterConfig: MaterialFilterConfig = MaterialFilterConfig(),
    ): List<RetailerAssistantProduct.ProductAttribute> {
        val formattedTaxonomyAttributes = attributeValues
            .asSequence()
            .filter { isIncluded(it, excludedAttributeTokens, dedicatedSectionAttributes) }
            .mapNotNull { entry ->
                toProductAttribute(entry, strValueTranslations)?.let { formatted ->
                    val englishName = entry.englishAttributeName ?: entry.attributeValues.attribute?.name
                    englishName to formatted
                }
            }
            .toList()

        val brandTaggedEnglishNames = formattedTaxonomyAttributes
            .mapNotNullToSet { (englishName, _) -> englishName?.normalizedAttributeName() }

        val survivingMetafields = filterMetafields(
            metafields = metafields,
            attributeValues = attributeValues,
            optionMeasurements = optionMeasurements,
            materialFilterConfig = materialFilterConfig,
            brandTaggedEnglishNames = brandTaggedEnglishNames,
        ).map { metafield ->
            RetailerAssistantProduct.ProductAttribute(
                name = metafield.name,
                values = listOf(metafield.value),
            )
        }

        return (formattedTaxonomyAttributes.map { it.second } + survivingMetafields)
            .sortedWith(compareBy({ it.name }, { it.values.joinToString() }))
    }

    fun isIncluded(
        attributeValues: ProductTaxonomyAttributeValuesWithStringIdentifiers,
        excludedAttributeTokens: Set<String>,
        dedicatedSectionAttributes: DedicatedSectionAttributes,
    ): Boolean {
        val attribute = attributeValues.attributeValues.attribute ?: return false
        if (attribute.token != null && attribute.token in excludedAttributeTokens) return false

        return dedicatedSectionAttributes.contains(attribute) ||
            TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(attributeValues.attributeValues)
    }

    private fun filterMetafields(
        metafields: List<ProductMetafield>,
        attributeValues: List<ProductTaxonomyAttributeValuesWithStringIdentifiers>,
        optionMeasurements: List<Measurements?>,
        materialFilterConfig: MaterialFilterConfig,
        brandTaggedEnglishNames: Set<String>,
    ): List<ProductMetafield> {
        val nonBlankMetafields = metafields.filterNot { it.name.isBlank() || it.value.isBlank() }
        if (nonBlankMetafields.isEmpty()) return listOf()

        val afterMaterialFilter = MaterialMetafieldFilter.filterMaterialMetafields(
            metafields = nonBlankMetafields,
            attributeValues = attributeValues.map { it.attributeValues },
            lqMaterialsSlugs = materialFilterConfig.lqMaterialsSlugs,
            structuredMaterialsSlugs = materialFilterConfig.structuredMaterialsSlugs,
            excludedStructuredAttributeTokens = materialFilterConfig.excludedStructuredAttributeTokens,
        )
        val afterMeasurementFilter = MeasurementMetafieldFilter.filterMeasurementMetafields(
            metafields = afterMaterialFilter,
            optionMeasurements = optionMeasurements,
        )
        return afterMeasurementFilter.filterNot { it.name.normalizedAttributeName() in brandTaggedEnglishNames }
    }

    private fun toProductAttribute(
        attributeValues: ProductTaxonomyAttributeValuesWithStringIdentifiers,
        strValueTranslations: Map<LocalizableStringIdentifier, String>,
    ): RetailerAssistantProduct.ProductAttribute? {
        val attribute = attributeValues.attributeValues.attribute
        val name = attribute?.name?.takeIf { it.isNotBlank() } ?: return null
        val values = formatValues(
            type = attribute.type,
            values = attributeValues.translatedValues(strValueTranslations),
            numberOfFractionalDigits = attributeValues.numberOfFractionalDigits,
        )
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        if (values.isEmpty()) {
            return null
        }

        return RetailerAssistantProduct.ProductAttribute(name = name, values = values)
    }

    private fun formatValues(
        type: TaxonomyAttributeType?,
        values: List<ProductTaxonomyAttributeValue>,
        numberOfFractionalDigits: Int?,
    ): List<String> {
        return when (type) {
            TaxonomyAttributeType.INTEGER -> values.mapNotNull { it.intValue?.toString() }
            TaxonomyAttributeType.DECIMAL -> numberOfFractionalDigits?.let { digits ->
                values.mapNotNull { value ->
                    value.intValue?.let { BigDecimal.valueOf(it, digits).stripTrailingZeros().toPlainString() }
                }
            }.orEmpty()
            TaxonomyAttributeType.PERCENTAGE -> values.mapNotNull { value ->
                value.intValue?.let { "${BigDecimal.valueOf(it, PERCENT_SCALE).stripTrailingZeros().toPlainString()}%" }
            }
            TaxonomyAttributeType.TEXT,
            TaxonomyAttributeType.SHORT_STRING,
            TaxonomyAttributeType.LONG_STRING,
            TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
            TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
            TaxonomyAttributeType.TAXONOMY_ATTRIBUTE_TYPE_UNKNOWN,
            null,
            -> TaxonomyAttributeStringValuesResolver.resolve(type, values).orEmpty().sorted()
        }
    }

    data class MaterialFilterConfig(
        val lqMaterialsSlugs: Set<String> = setOf(),
        val structuredMaterialsSlugs: Set<String> = setOf(),
        val excludedStructuredAttributeTokens: Set<String> = setOf(),
    )
}

private fun String.normalizedAttributeName(): String = trim().lowercase()
