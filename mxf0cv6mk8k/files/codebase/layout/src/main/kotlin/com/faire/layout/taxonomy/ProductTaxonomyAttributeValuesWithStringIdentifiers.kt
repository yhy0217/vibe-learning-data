package com.faire.layout.taxonomy

import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues

/**
 * A product's brand-tagged values of one taxonomy attribute, with the localizable string identifier of each value's
 * brand-entered `strValue`.
 */
internal data class ProductTaxonomyAttributeValuesWithStringIdentifiers(
    val attributeValues: ProductTaxonomyAttributeValues,
    val strValueStringIdentifiers: List<LocalizableStringIdentifier?>,
    val numberOfFractionalDigits: Int?,
    val englishAttributeName: String? = attributeValues.attribute?.name,
) {
    /**
     * The values with each brand-entered `strValue` replaced by its translation, keeping the brand's text when no
     * translation exists.
     */
    fun translatedValues(translations: Map<LocalizableStringIdentifier, String>): List<ProductTaxonomyAttributeValue> {
        return attributeValues.values.zip(strValueStringIdentifiers) { value, stringIdentifier ->
            val translation = stringIdentifier?.let { translations[it] }
            if (value.strValue == null || translation == null) value else value.copy(strValue = translation)
        }
    }
}
