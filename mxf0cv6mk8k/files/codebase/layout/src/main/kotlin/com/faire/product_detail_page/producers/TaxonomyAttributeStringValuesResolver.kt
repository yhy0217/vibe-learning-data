package com.faire.product_detail_page.producers

import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.TaxonomyAttributeType

/**
 * The values the product page shows for a categorical taxonomy attribute: the first `strValue` of a free-text
 * attribute, or every `value_` of a constrained one. Null for a numeric [TaxonomyAttributeType], which has no
 * string values.
 */
internal object TaxonomyAttributeStringValuesResolver {
    fun resolve(type: TaxonomyAttributeType?, values: List<ProductTaxonomyAttributeValue>): List<String>? {
        return when (type) {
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
            -> null
        }
    }
}
