package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationAttributeOptimisticLocks
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationAttributeOptimisticLocksTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttributeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValueTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute.Companion.asServiceEntity
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue.Companion.asServiceEntity
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.catalogs.taxonomy.service.ProductTaxonomyConstrainedAttributesLinker
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.metrics.MetricsClient
import com.faire.metrics.simpleTrackExecutionTimeV2
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductAttributeValueSource.VARIANT_JOB_DELETE_TAG
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.DbTaxonomyAttributeValue
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.REGULAR_SOURCES
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * Service for managing product variation attributes. Each product variation can map to 0..1 taxonomy attributes,
 * and each variation value within it can map to 0..n taxonomy attribute values, where n is the number of values
 * allowed by that attribute.
 *
 * Variation attributes are distinct from product attributes.
 */
@Singleton
class ProductVariationAttributeEditor @Inject internal constructor(
    private val variationAttributeFactory: DbCatalogProductVariationMapEntryAttribute.Factory,
    private val variationAttributeValueFactory: DbCatalogProductVariationMapEntryValueAttributeValue.Factory,
    private val optimisticLockFactory: DbCatalogProductVariationAttributeOptimisticLocks.Factory,
    private val productFetcher: CatalogProductFetcher,
    private val metricsClient: MetricsClient,
    private val transactor: Transactor,
    private val taxonomyAttributeFetcher: CatalogTaxonomyAttributeFetcher,
    private val wireAdapter: WireAdapter,
    private val productInformationAndAttributesUpdater: ProductInformationAndAttributesUpdater,
    private val productTaxonomyConstrainedAttributesLinker: ProductTaxonomyConstrainedAttributesLinker,
) {

    /**
     * If [expectedOptimisticLockVersion] is non-null, then the optimistic lock version will be asserted as part of this
     * call. If it has changed, then an [OptimisticLockException] will be thrown and no change will be applied.
     *
     * If [expectedOptimisticLockVersion] matches the database version or is null, then
     * [updatedAttributeValuesRequest] will be written to the database, overwriting all existing values.
     *
     * In all cases, the underlying optimistic lock table is used to prevent lost writes.
     */
    fun updateProductVariationAttributes(
        productToken: Token<PRODUCT>,
        requestedAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
        expectedOptimisticLockVersion: Long?,
    ): List<ProductVariationMapTaxonomyAttributes> {
        return transactor.callPrimary { session ->
            updateProductVariationAttributes(
                session,
                productToken,
                requestedAttributeValues,
                expectedOptimisticLockVersion,
            )
        }
    }

    /**
     * A null [expectedOptimisticLockVersion] means that this will clobber any existing variation attributes that are
     * set.
     */
    fun updateProductVariationAttributes(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        requestedAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
        expectedOptimisticLockVersion: Long?,
    ): List<ProductVariationMapTaxonomyAttributes> {
        return metricsClient.simpleTrackExecutionTimeV2("updateProductVariationAttributes") {
            val validatedRequestedAttributeValues = validateVariationAttributes(session, requestedAttributeValues)

            val dbProduct = productFetcher.findMutableByToken(session, productToken)

            if (expectedOptimisticLockVersion != null) {
                val lockVersion = getOrCreateOptimisticVersionLock(session, dbProduct)
                if (lockVersion != expectedOptimisticLockVersion) {
                    throw OptimisticLockException(
                        "Variant attribute lock version mismatch for product $productToken. " +
                            "Expected version $expectedOptimisticLockVersion, got version $lockVersion.",
                    )
                }
            }

            updateProductVariationAttributes(
                session = session,
                dbProduct = dbProduct,
                requestedAttributeValues = validatedRequestedAttributeValues,
            )

            updateOptimisticLockVersion(
                session = session,
                dbProduct = dbProduct,
            )

            getProductVariationAttributes(session, productToken)
        }
    }

    fun getProductVariationAttributes(
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<ProductVariationMapTaxonomyAttributes>> {
        return transactor.callPrimaryReadOnly { session ->
            productTokens.associateWith { getProductVariationAttributes(session, it) }
        }
    }

    fun getOrCreateOptimisticVersionLock(session: WriteSession, dbProduct: DbCatalogProduct): Long {
        return getOrCreateOptimisticVersionLockInternal(
            session,
            dbProduct,
        ).attributeSetVersion
    }

    /**
     * The optimistic lock is used to prevent losing brand writes.
     *
     * When a product is updated, a job [TODO: Insert class name] is enqueued that automatically updates the product's
     * variant attributes, as not every surface allows the brand to specify variant attributes (eg. bulk
     * upload, external API).
     *
     * The single and bulk product editors allow brands to edit the variant attributes, and any manual attributes
     * specified by them should not be overwritten by the job. This optimistic lock allows the job to be a
     * No-op when the brand has edited the variant attributes.
     */
    private fun updateOptimisticLockVersion(session: WriteSession, dbProduct: DbCatalogProduct) {
        val dbOptimisticLock = getOrCreateOptimisticVersionLockInternal(session, dbProduct)
        dbOptimisticLock.attributeSetVersion++
        session.update(dbOptimisticLock)
    }

    /**
     * Returns the product's variation attributes, excluding any listed in [excludeVariations].
     */
    private fun getVariationAttributesForProduct(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        includeDeleted: Boolean,
        excludeVariations: Set<String> = setOf(),
    ): List<DbCatalogProductVariationMapEntryAttribute> {
        return session.createYawnCriteria(
            DbCatalogProductVariationMapEntryAttributeTable,
        ) { entryAttribute ->
            addEq(entryAttribute.productToken, dbProduct.token)
            addNotIn(entryAttribute.productVariationName, excludeVariations)

            if (!includeDeleted) {
                addEq(entryAttribute.deleted, false)
            }
        }
            .list()
    }

    private fun upsertVariationAttributeForProduct(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        variationName: String,
        dbTaxonomyAttribute: DbTaxonomyAttribute,
        deleted: Boolean,
    ): DbCatalogProductVariationMapEntryAttribute {
        val dbProductReference = ProductQueries.referenceByToken(session, dbProduct.token)

        val dbEntry = session.createYawnCriteria(
            DbCatalogProductVariationMapEntryAttributeTable,
        ) { entryAttributes ->
            addEq(entryAttributes.productToken, dbProduct.token)
            addILike(entryAttributes.productVariationName, variationName)
        }.uniqueResult()
            ?: variationAttributeFactory.create(
                session,
                dbProductReference,
                variationName,
                dbTaxonomyAttribute.asServiceEntity(),
            )

        return dbEntry.apply {
            // need to update the name to match the current casing so it isn't considering hanging
            this.productVariationName = variationName
            this.setTaxonomyAttribute(session, dbTaxonomyAttribute.asServiceEntity())
            this.deleted = deleted
            session.update(this)
        }
    }

    private fun getVariationAttributeValuesForProduct(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        includeDeleted: Boolean,
    ): List<DbCatalogProductVariationMapEntryValueAttributeValue> {
        return session.createYawnCriteria(
            DbCatalogProductVariationMapEntryValueAttributeValueTable,
        ) { valueAttribute ->
            addEq(valueAttribute.productToken, dbProduct.token)

            if (!includeDeleted) {
                addEq(valueAttribute.deleted, false)
            }
        }
            .list()
    }

    private fun createVariationAttributeValueForProduct(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        variationName: String,
        variationValue: String,
        dbTaxonomyAttributeValue: DbTaxonomyAttributeValue,
    ) {
        variationAttributeValueFactory.create(
            session = session,
            product = dbProduct,
            productVariationName = variationName,
            productVariationValue = variationValue,
            taxonomyAttributeValue = dbTaxonomyAttributeValue.asServiceEntity(),
        )
    }

    private fun updateProductVariationAttributes(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        requestedAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
    ) {
        val updatedAttributeValues = parseRequestFormat(requestedAttributeValues)

        val groupedDbEntities = getVariationAttributeValuesForProduct(
            session,
            dbProduct,
            includeDeleted = true,
        ).groupBy {
            VariationNameAndValue(name = it.productVariationName, value = it.productVariationValue)
        }

        for (entry in requestedAttributeValues) {
            // Update the variation attributes
            updateVariationAttributes(
                session = session,
                variationName = entry.productVariationName!!,
                dbProduct = dbProduct,
                taxonomyAttributeToken = entry.taxonomyAttribute!!.token!!.toToken(),
            )
        }

        for ((nameAndValue, attributeValues) in updatedAttributeValues) {
            val existingAttributeValues = groupedDbEntities[nameAndValue] ?: listOf()

            updateVariationValueAttributeValues(
                session = session,
                nameAndValue = nameAndValue,
                dbProduct = dbProduct,
                existingEntities = existingAttributeValues,
                updatedEntities = attributeValues.attributeValues,
            )
        }

        val hangingReferences = getVariationAttributesForProduct(
            session,
            dbProduct,
            includeDeleted = false,
            excludeVariations = requestedAttributeValues.mapToSet { it.productVariationName!! },
        )

        for (hangingReference in hangingReferences) {
            hangingReference.setDeleted(session, true)
        }

        // Delete attribute values for variations that have been deleted
        groupedDbEntities.asSequence()
            .filterNot { it.key in updatedAttributeValues.keys }
            .forEach { (_, entities) ->
                for (entity in entities) {
                    entity.deleted = true
                    session.update(entity)
                }
            }

        updateProductLevelAttributeExclusions(session, dbProduct, updatedAttributeValues)
    }

    /**
     * Sets up product attribute value tags so that the brand cannot use the variant-level attribute tags at the product
     * level.
     */
    private fun updateProductLevelAttributeExclusions(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        variationLevelTags: Map<VariationNameAndValue, AttributeTokenAndValueTokens>,
    ) {
        val variationLevelAttributeTokens = variationLevelTags.values.mapToSet { it.attributeToken }

        val attributeValuesToKeep = dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.taxonomyAttribute.token !in variationLevelAttributeTokens }

        // Delete all values for this attribute
        // To do that we need to pass all attribute values to keep, separated by source
        for (source in REGULAR_SOURCES) {
            // FD-265876: This is safe as we only utilize this within the source of truth.
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = dbProduct.token,
                attributeValueTokens = attributeValuesToKeep
                    .filter { it.source == source }
                    .mapNotNullToSet { it.taxonomyAttributeValueToken },
                source = source,
            )
        }

        val attributesAndValuesToCreateExclusion = taxonomyAttributeFetcher
            .getAttributesByToken(session, variationLevelAttributeTokens)
            .map { it.toProductTaxonomyAttributeValues { wireAdapter } }

        // Create exclusion tags in product level for all variant level attribute values
        // to prevent linking these values at product level
        productInformationAndAttributesUpdater.updateProductAttributes(
            session,
            dbProduct,
            attributesAndValuesToCreateExclusion,
            VARIANT_JOB_DELETE_TAG,
            localeKey = LocaleKey.ENGLISH,
        )
    }

    fun getProductVariationAttributes(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<ProductVariationMapTaxonomyAttributes> {
        val dbProduct = productFetcher.findByToken(session, productToken)

        val attributes = getVariationAttributesForProduct(session, dbProduct, includeDeleted = false)
            .associateBy { it.productVariationName }
        val attributeValues = getVariationAttributeValuesForProduct(session, dbProduct, includeDeleted = false)
            .groupBy { it.productVariationName }

        // Group the attribute values by variant name and then variant value, and transform the result into the proto
        return attributes
            .map { (variationName, attribute) ->
                val entries = attributeValues[variationName] ?: listOf()
                // Group the attribute values by the corresponding variant values, then transform the
                // result into the proto
                val valuesAndAttributeValues = entries.groupBy { it.productVariationValue }
                    .map { (variationValue, dbRecords) ->
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = variationValue,
                            taxonomyAttributeValues = dbRecords.map {
                                it.taxonomyAttributeValue.toProductTaxonomyAttributeValue(wireAdapter)
                            },
                        )
                    }

                ProductVariationMapTaxonomyAttributes(
                    productVariationName = variationName,
                    taxonomyAttribute = attribute.taxonomyAttribute.toProductTaxonomyAttribute(wireAdapter),
                    variationValuesAndAttributeValues = valuesAndAttributeValues,
                )
            }
    }

    private fun parseRequestFormat(
        requestedAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
    ): Map<VariationNameAndValue, AttributeTokenAndValueTokens> {
        return requestedAttributeValues
            .flatMap { outer ->
                val attributeToken = outer.taxonomyAttribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()

                outer.variationValuesAndAttributeValues.map { variationValueAndAttributeValues ->
                    val nameAndValue = VariationNameAndValue(
                        outer.productVariationName!!,
                        variationValueAndAttributeValues.productVariationValue!!,
                    )
                    val attributeTokenAndValueTokens = AttributeTokenAndValueTokens(
                        attributeToken,
                        variationValueAndAttributeValues.taxonomyAttributeValues.mapToSet { it.token!!.toToken() },
                    )

                    nameAndValue to attributeTokenAndValueTokens
                }
            }.toMap()
    }

    private fun updateVariationAttributes(
        session: WriteSession,
        variationName: String,
        dbProduct: DbCatalogProduct,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ) {
        val dbAttribute = taxonomyAttributeFetcher.getAttributesByToken(
            session,
            listOf(taxonomyAttributeToken),
        ).singleOrNull() ?: throw notFound(message = "Could not find taxonomy attribute ${taxonomyAttributeToken.id}")

        upsertVariationAttributeForProduct(
            session,
            dbProduct,
            variationName,
            dbAttribute,
            deleted = false,
        )
    }

    private fun updateVariationValueAttributeValues(
        session: WriteSession,
        nameAndValue: VariationNameAndValue,
        dbProduct: DbCatalogProduct,
        existingEntities: List<DbCatalogProductVariationMapEntryValueAttributeValue>,
        updatedEntities: Set<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
    ) {
        val groupedExistingValues = existingEntities.associateBy { it.taxonomyAttributeValue.token }

        for (updatedEntity in updatedEntities) {
            val existingEntity = groupedExistingValues[updatedEntity]
            if (existingEntity == null) {
                val dbTaxonomyAttributeValue = taxonomyAttributeFetcher.getAttributeValuesByToken(
                    session,
                    listOf(
                        updatedEntity,
                    ),
                ).singleOrNull() ?: throw notFound(updatedEntity, "Could not find taxonomy attribute")
                createVariationAttributeValueForProduct(
                    session = session,
                    dbProduct = dbProduct,
                    variationName = nameAndValue.name,
                    variationValue = nameAndValue.value,
                    dbTaxonomyAttributeValue = dbTaxonomyAttributeValue,
                )
            } else {
                existingEntity.deleted = false
                session.update(existingEntity)
            }
        }

        // Delete attribute values that have been removed
        groupedExistingValues.asSequence()
            .filterNot { it.key in updatedEntities }
            .forEach { (_, entity) ->
                entity.deleted = true
                session.update(entity)
            }
    }

    /**
     * Validates the request. This intentionally doesn't validate that the variation entries/values in the request match
     * the ones on the product, as that can be expensive to do given how many product variations some have.
     *
     * The worst case scenario is that attribute values are created for variations that don't exist,
     * which is low risk and is only likely to present issues when listing all variation attribute values for a product.
     * This would require programmer error or a malicious user to trigger.
     */
    fun validateVariationAttributes(
        session: ReadSession,
        requestedAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
    ): List<ProductVariationMapTaxonomyAttributes> {
        requireRequest(requestedAttributeValues.size <= 3) {
            "A product can have at most 3 variation map entries"
        }

        val attributeTokens = requestedAttributeValues.mapNotNull {
            it.taxonomyAttribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()
        }

        val attributeToAttributeValueMap = taxonomyAttributeFetcher.getAttributesByToken(session, attributeTokens)
            .associate { taxonomyAttribute ->
                taxonomyAttribute.token to taxonomyAttribute.taxonomyAttributeValues.mapToSet { it.token }
            }

        val validatedRequestedAttributeValues = mutableListOf<ProductVariationMapTaxonomyAttributes>()
        for (entryAttributes in requestedAttributeValues) {
            requireRequestNotNullOrBlank(entryAttributes.productVariationName) {
                "Variation name must be set"
            }

            val attributeToken = entryAttributes.taxonomyAttribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()
            requireRequestNotNullOrBlank(attributeToken?.id) {
                "Taxonomy attribute token must be set for ${entryAttributes.productVariationName}"
            }

            if (attributeToken !in attributeToAttributeValueMap) {
                logger.warn(
                    "Attribute token $attributeToken is not a valid attribute." +
                        "Map of variation ${entryAttributes.productVariationName} to this attribute will not be saved.",
                )
                continue
            }

            val validatedVariationValuesAndAttributeValues =
                mutableListOf<ProductVariationValueTaxonomyAttributeValues>()
            for (variationValueAndAttributes in entryAttributes.variationValuesAndAttributeValues) {
                requireRequestNotNullOrEmpty(variationValueAndAttributes.productVariationValue) {
                    "Variation value missing for value in ${entryAttributes.productVariationName}"
                }

                val validatedAttributeValues = mutableListOf<ProductTaxonomyAttributeValue>()
                for (attributeValue in variationValueAndAttributes.taxonomyAttributeValues) {
                    requireRequestNotNullOrEmpty(attributeValue.token) {
                        "Attribute value token missing for ${entryAttributes.productVariationName}:" +
                            "${variationValueAndAttributes.productVariationValue}"
                    }

                    if (attributeValue.token!!.toToken() !in attributeToAttributeValueMap.getValue(attributeToken)) {
                        logger.error(
                            "Attribute value ${attributeValue.token} is not a valid value for " +
                                "attribute $attributeToken",
                        )
                        continue
                    }
                    validatedAttributeValues.add(attributeValue)
                }
                validatedVariationValuesAndAttributeValues.add(
                    variationValueAndAttributes.copy(taxonomyAttributeValues = validatedAttributeValues),
                )
            }

            validatedRequestedAttributeValues.add(
                entryAttributes.copy(
                    variationValuesAndAttributeValues = validatedVariationValuesAndAttributeValues,
                ),
            )
        }

        return validatedRequestedAttributeValues
    }

    private fun getOrCreateOptimisticVersionLockInternal(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): DbCatalogProductVariationAttributeOptimisticLocks {
        return session.createYawnCriteria(
            DbCatalogProductVariationAttributeOptimisticLocksTable,
        ) { locks ->
            addEq(locks.product.foreignKey, dbProduct.token)
        }.uniqueResult()
            ?: optimisticLockFactory.create(session, dbProduct)
    }

    private data class VariationNameAndValue(
        val name: String,
        val value: String,
    )

    private data class AttributeTokenAndValueTokens(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val attributeValues: Set<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
    )
}
