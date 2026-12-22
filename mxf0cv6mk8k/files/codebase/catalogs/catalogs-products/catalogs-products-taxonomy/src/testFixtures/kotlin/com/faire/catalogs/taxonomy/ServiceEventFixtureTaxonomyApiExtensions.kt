package com.faire.catalogs.taxonomy

import com.faire.catalogs.products.taxonomy.getProductTaxonomyAttributeValueForAttributeValue
import com.faire.catalogs.products.taxonomy.updateProductTaxonomyAttributeValue
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.products.taxonomy.getTaxonomyTypeAttributeValueForAttribute
import com.faire.products.taxonomy.updateTaxonomyTypeAttributeValue

/**
 * Provides an implementation of
 * [com.faire.taxonomy.TaxonomyEditor.updateConstrainedStringAttributeValueToCategoriesAndTaxonomyTypes]. This is a
 * complex method and changes to this function should be mirrored in the original.
 */
fun ServiceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
    taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    attributeToken: Token<TAXONOMY_ATTRIBUTE>,
    attributeValueTokens: Collection<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
) {
    // This currently does not support free-form attribute updates.
    for (attributeValueToken in attributeValueTokens) {
        val taxonomyTypeAttributeValues = getTaxonomyTypeAttributeValueForAttribute(
            taxonomyAttributeToken = attributeToken,
            taxonomyAttributeValueToken = attributeValueToken,
        )

        val mappingsToLink = taxonomyTypeAttributeValues.filter {
            it.deleted && it.taxonomyTypeToken in taxonomyTypeTokens
        }
        val mappingsToUnlink = taxonomyTypeAttributeValues.filter {
            !it.deleted && it.taxonomyTypeToken !in taxonomyTypeTokens
        }

        val existingTaxonomyTypes = taxonomyTypeAttributeValues.mapToSet { it.taxonomyTypeToken }
        val taxonomyTypeTokensToCreateNewLinks = taxonomyTypeTokens - existingTaxonomyTypes

        for (typeAttributeValue in (mappingsToLink + mappingsToUnlink).toSet()) {
            updateTaxonomyTypeAttributeValue(
                taxonomyTypeToken = typeAttributeValue.taxonomyTypeToken,
                taxonomyAttributeToken = typeAttributeValue.taxonomyAttributeToken,
                taxonomyAttributeValueToken = typeAttributeValue.taxonomyAttributeValueToken,
            ) { ev ->
                ev.copy(deleted = !ev.deleted)
            }

            if (typeAttributeValue.taxonomyAttributeValueToken != null && typeAttributeValue.deleted) {
                val productAttributeValues = getProductTaxonomyAttributeValueForAttributeValue(
                    taxonomyAttributeValueToken = typeAttributeValue.taxonomyAttributeValueToken!!,
                )

                for (productAttributeValue in productAttributeValues) {
                    updateProductTaxonomyAttributeValue(
                        productToken = productAttributeValue.productToken,
                        taxonomyAttributeToken = productAttributeValue.taxonomyAttributeToken,
                        taxonomyAttributeValueToken = productAttributeValue.taxonomyAttributeValueToken,
                    ) { ev -> ev.copy(deleted = true) }
                }
            }
        }

        for (toLinkTaxonomyTypeToken in taxonomyTypeTokensToCreateNewLinks) {
            createTaxonomyTypeAttributeValue(
                taxonomyTypeToken = toLinkTaxonomyTypeToken,
                taxonomyAttributeToken = attributeToken,
                taxonomyAttributeValueToken = attributeValueToken,
            )
        }
    }
}
