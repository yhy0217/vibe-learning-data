package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.settings.Settings
import com.faire.taxonomy.EcoFriendlyAttributeMapper
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN

object TaxonomyAttributeVisibilityResolver {
    fun dedicatedSectionAttributes(settings: Settings): DedicatedSectionAttributes {
        return DedicatedSectionAttributes(
            slugs = buildSet {
                addAll(settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS))
                addAll(settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS))
                addAllNonBlank(
                    listOf(
                        settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG),
                        settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG),
                        settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG),
                        settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG),
                    ),
                )
                add(FoodAndBeverageAttributeSlugs.DIET.id)
                add(FoodAndBeverageAttributeSlugs.ALLERGENS.id)
                add(FoodAndBeverageAttributeSlugs.SHELF_LIFE.id)
                add(FoodAndBeverageAttributeSlugs.STORAGE.id)
                addAll(EcoFriendlyAttributeMapper.ecoFriendlyAttributeSlugs)
            },
            tokens = setOf(settings.get(INGREDIENTS_ATTRIBUTE_TOKEN).id),
        )
    }

    fun shouldDisplayOnProductPage(
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
    ): Boolean {
        val attribute = attributeValues.attribute
        val taxonomyAttribute = if (taxonomyAttributes.isEmpty()) {
            null
        } else {
            attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()?.let { taxonomyAttributes[it] }
        }
        return taxonomyAttribute?.displayOnProductPage ?: attribute?.displayOnProductPage ?: false
    }

    data class DedicatedSectionAttributes(
        val slugs: Set<String> = setOf(),
        val tokens: Set<String> = setOf(),
    ) {
        fun contains(attribute: ProductTaxonomyAttribute?): Boolean {
            if (attribute == null) return false

            return (attribute.token != null && attribute.token in tokens) ||
                (attribute.slug != null && attribute.slug in slugs)
        }
    }
}

private fun MutableSet<String>.addAllNonBlank(values: List<String>) {
    for (value in values) {
        if (value.isNotBlank()) add(value)
    }
}
