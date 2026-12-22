package com.faire.catalogs.taxonomy.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttributeType.SELECT_CONSTRAINED_STRING
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.ATTRIBUTE_VALID_SOURCES_MAP
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.EXCLUSION_SOURCES
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.REGULAR_SOURCES
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates and updates the link between DbProduct and attribute values in the database.
 * Throws BAD_REQUEST errors if validation fails.
 */
@Singleton
class ProductTaxonomyConstrainedAttributesLinker @Inject internal constructor(
    private val dbProductTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory,
    private val taxonomyAttributesFetcher: CatalogTaxonomyAttributeFetcher,
    private val productFetcher: CatalogProductFetcher,
) {
    /**
     * Link product to attribute values identified by tokens, and unlink from all other attribute values. Must be called
     * from source of truth for products.
     */
    fun updateProductAttributeValuesInSession(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        attributeValueTokens: Set<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
        source: ProductAttributeValueSource,
    ) {
        val dbProduct = productFetcher.findMutableByToken(session, productToken)

        // Current linked attributes by source
        val dbProductAttributeValuesByValueToken = if (source in REGULAR_SOURCES) {
            dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
        } else {
            dbProduct.getExcludedTaxonomyAttributeValues(includeDeleted = false)
        }.asSequence()
            .filter { it.taxonomyAttribute.type == SELECT_CONSTRAINED_STRING && it.source == source }
            .associateBy { it.taxonomyAttributeValue!!.token }
        val currentAttributeValueTokens = dbProductAttributeValuesByValueToken.keys

        // Unlink any attribute values not in attributeValueTokens
        // Don't need to unlink attribute value that were already unlinked before or never linked in the first place
        val attributeValuesTokensToUnlink = currentAttributeValueTokens - attributeValueTokens
        for (attributeValueToken in attributeValuesTokensToUnlink) {
            val dbProductAttributeValue = dbProductAttributeValuesByValueToken.getValue(attributeValueToken)
            dbProductAttributeValue.deleted = true
            session.update(dbProductAttributeValue)
        }

        // Don't need to re-link attributes that are already linked
        val attributeValueTokensToLink = attributeValueTokens - currentAttributeValueTokens
        linkAttributeValuesToProduct(session, dbProduct, attributeValueTokensToLink, source)
        session.update(dbProduct)
    }

    private fun linkAttributeValuesToProduct(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        attributeValueTokens: Set<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
        source: ProductAttributeValueSource,
    ) {
        // Fetch all attributes at once to reduce queries
        val dbAttributeValuesByToken =
            taxonomyAttributesFetcher.getAttributeValuesByToken(session, attributeValueTokens)
                .associateBy { it.token }

        val forbiddenValuesToken = dbProduct.getExcludedTaxonomyAttributeValues(includeDeleted = false)
            .map { it.taxonomyAttributeValueToken }

        for (attributeValueToken in attributeValueTokens) {
            val dbAttributeValue = dbAttributeValuesByToken[attributeValueToken]

            when {
                dbAttributeValue == null -> throw notFound(attributeValueToken)
                else -> {
                    val dbAttribute = dbAttributeValue.taxonomyAttributeReference

                    // Find all taxonomy attributes with the same source and token as dbAttribute.token with
                    // values that are currently linked to the product.
                    // Calls dbProduct.getTaxonomyAttributeValues(includeDeleted = true) in this loop to get
                    // new attribute values that may have linked to the product in previous iterations of this loop.
                    val dbProductTaxonomyAttributeValues = (
                        if (source in REGULAR_SOURCES) {
                            dbProduct.getTaxonomyAttributeValues(includeDeleted = true)
                        } else {
                            dbProduct.getExcludedTaxonomyAttributeValues(includeDeleted = true)
                        }
                        ).filter {
                        it.taxonomyAttribute.token == dbAttribute.token && it.source == source
                    }

                    val dbProductTaxonomyAttributeValue = dbProductTaxonomyAttributeValues.singleOrNull {
                        it.taxonomyAttributeValue?.id == dbAttributeValue.id
                    }
                    // If already assigned, no-op
                    if (dbProductTaxonomyAttributeValue != null && !dbProductTaxonomyAttributeValue.deleted) {
                        continue
                    }

                    // If trying to add a normal value marked as forbidden, skip
                    // If trying to add a exclusion value, always allow
                    if (attributeValueToken in forbiddenValuesToken && source !in EXCLUSION_SOURCES) {
                        continue
                    }

                    // If the requested link is invalid, this will throw.
                    requireValidLink(session, dbAttribute, dbProductTaxonomyAttributeValues, source)

                    if (dbProductTaxonomyAttributeValue != null) {
                        dbProductTaxonomyAttributeValue.deleted = false
                        session.update(dbProductTaxonomyAttributeValue)
                    } else {
                        val newDbProductTaxonomyAttributeValue = dbProductTaxonomyAttributeValueFactory
                            .createConstrainedProductTaxonomyAttributeValue(
                                session = session,
                                dbTaxonomyAttributeValue = dbAttributeValue,
                                dbProduct = dbProduct,
                                source = source,
                            )
                        // Add to product so future iterations of this loop know about this attribute value
                        dbProduct.addTaxonomyAttributeValue(newDbProductTaxonomyAttributeValue)
                    }
                }
            }
        }
    }

    private fun requireValidLink(
        session: ReadSession,
        dbAttribute: DbTaxonomyAttribute,
        dbProductTaxonomyAttributeValues: List<DbCatalogProductTaxonomyAttributeValue>,
        source: ProductAttributeValueSource,
    ) {
        // Check if this source can be linked to this attribute
        val validSources = ATTRIBUTE_VALID_SOURCES_MAP[dbAttribute.dataSource] ?: setOf()
        if (source !in validSources) {
            throw badRequest("Attribute ${dbAttribute.name} cannot be linked to products with source $source.")
        }

        // Check if attribute has maxNumberOfValues set and attribute value(s) with same attribute name has already
        // been linked equal to or greater than maxNumberOfValues
        //
        if (dbAttribute.type == SELECT_CONSTRAINED_STRING &&
            dbAttribute.maxNumberOfValues != null &&
            dbProductTaxonomyAttributeValues.count { !it.deleted } >= dbAttribute.maxNumberOfValues!!.toInt() &&
            source !in EXCLUSION_SOURCES
        ) {
            throw badRequest(
                "Attribute ${dbAttribute.name} can only have ${dbAttribute.maxNumberOfValues!!} value(s) set",
            )
        }
    }
}
