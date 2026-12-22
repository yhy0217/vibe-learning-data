package com.faire.catalogs.client.fake

import com.faire.catalogs.client.fake.taxonomy.TaxonomyAttributeValueProvider
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues

internal fun hydrateAttributeValues(
    events: List<ProductTaxonomyAttributeValueEvent>,
    taxonomyAttributeValueProvider: TaxonomyAttributeValueProvider,
): List<ProductTaxonomyAttributeValues> {
    val brandTagEvents = events.filter { !it.deleted && it.source == BRAND_TAG }
    if (brandTagEvents.isEmpty()) {
        return listOf()
    }

    val valuesByToken = taxonomyAttributeValueProvider.getAllTaxonomyAttributeValues()
    val attributesByToken = taxonomyAttributeValueProvider.getAllTaxonomyAttributes()
    return brandTagEvents.groupBy { it.taxonomyAttributeToken }
        .map { (attributeToken, attributeEvents) ->
            val attributeEvent = attributesByToken[attributeToken]
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = attributeToken.id,
                    name = attributeEvent?.name,
                    slug = attributeEvent?.slug,
                ),
                values = attributeEvents.map { event ->
                    val valueEvent = event.taxonomyAttributeValueToken?.let { valuesByToken[it] }
                    ProductTaxonomyAttributeValue(
                        token = event.taxonomyAttributeValueToken?.id,
                        value_ = valueEvent?.value,
                        source = event.source,
                        intValue = event.intValue,
                        strValue = event.strValue,
                    )
                },
            )
        }
}
