package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.catalogs.taxonomy.service.ProductTaxonomyConstrainedAttributesLinker
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * Job that updates Products Attributes Values of type SELECT_CONSTRAINED_STRING by matching VALUE NAME
 * Inputs:
 * productToken: affected product token
 * attributeTokenToUpdate: affected attribute token (other attributes are not changed)
 * attributeValuesNamesToUpdate: set of final attribute values names for product
 * source: source of attribute values to use
 */
data class MatchNameAndUpdateProductAttributeValuesJob(
    val productToken: Token<PRODUCT>,
    val attributeTokenToUpdate: Token<TAXONOMY_ATTRIBUTE>,
    val attributeValuesNamesToUpdate: Set<String>,
    val source: ProductAttributeValueSource,
    val limitMaxNumberOfValues: Boolean? = false,
    val checkAttributeSource: Boolean? = false,
    val clearWhenEmpty: Boolean = false,
) : MqJob

/**
 * Job that updates Products Attributes Values of type SELECT_CONSTRAINED_STRING by matching VALUE NAME
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class MatchNameAndUpdateProductAttributeValuesJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val productTaxonomyConstrainedAttributesLinker: ProductTaxonomyConstrainedAttributesLinker,
    private val productFetcher: CatalogProductFetcher,
    private val taxonomyAttributeFetcher: CatalogTaxonomyAttributeFetcher,
    private val wireAdapter: WireAdapter,
) : JobHandler<MatchNameAndUpdateProductAttributeValuesJob> {
    override fun handle(job: MatchNameAndUpdateProductAttributeValuesJob): JobRun {
        val message = transactor.callPrimary { session ->
            val dbProduct = productFetcher.findMutableByToken(session, job.productToken)

            // Validate attribute
            val dbTaxonomyAttribute = taxonomyAttributeFetcher
                .getAttributesByToken(session, setOf(job.attributeTokenToUpdate)).singleOrNull()
            if (dbTaxonomyAttribute == null) {
                logger.warn(
                    "MatchNameAndUpdateProductAttributeValuesJob: Attribute ${job.attributeTokenToUpdate} not found.",
                )
                return@callPrimary "Updated product ${job.productToken} with tags []"
            }
            // Validate source for this attribute
            val validSources = ProductTaxonomyAttributeValueSourceSelector.Companion
                .ATTRIBUTE_VALID_SOURCES_MAP[dbTaxonomyAttribute.dataSource] ?: setOf()
            if (job.checkAttributeSource == true && job.source !in validSources) {
                logger.warn(
                    "MatchNameAndUpdateProductAttributeValuesJob: Attribute ${dbTaxonomyAttribute.token} " +
                        "cannot be linked to products with source ${job.source}",
                )
                return@callPrimary "Updated product ${job.productToken} with tags []"
            }

            val attributeValueTokensToKeep = getAttributeValueTokensToKeep(session, job, dbProduct)
            val attributeValueTokensToAdd = getAttributeValueTokensToAdd(session, job, dbTaxonomyAttribute)
            val shouldClearExisting = job.clearWhenEmpty
                && job.attributeValuesNamesToUpdate.isEmpty()
                && dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
                    .asSequence()
                    .filter { it.source == job.source }
                    .any { it.taxonomyAttribute.token == job.attributeTokenToUpdate }

            if (attributeValueTokensToAdd.isNotEmpty() || shouldClearExisting) {
                // FD-265876: This is safe as we check that this is the source of truth before running this job.
                productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                    session = session,
                    productToken = dbProduct.token,
                    attributeValueTokens = attributeValueTokensToKeep + attributeValueTokensToAdd,
                    source = job.source,
                )
            }
            return@callPrimary "Updated product ${job.productToken} with tags $attributeValueTokensToAdd"
        }

        return JobRun.done("MatchNameAndUpdateProductAttributeValuesJob: $message")
    }

    @Suppress("UNUSED_PARAMETER")
    private fun getAttributeValueTokensToKeep(
        session: ReadSession,
        job: MatchNameAndUpdateProductAttributeValuesJob,
        dbProduct: DbCatalogProduct,
    ): Set<Token<TAXONOMY_ATTRIBUTE_VALUE>> {
        return dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
            .asSequence()
            .filter { it.source == job.source }
            .filter { it.taxonomyAttribute.token != job.attributeTokenToUpdate }
            .mapNotNullToSet { it.taxonomyAttributeValueToken }
    }

    private fun getAttributeValueTokensToAdd(
        session: ReadSession,
        job: MatchNameAndUpdateProductAttributeValuesJob,
        dbTaxonomyAttribute: DbTaxonomyAttribute,
    ): Set<Token<TAXONOMY_ATTRIBUTE_VALUE>> {
        val possibleAttributeValues = dbTaxonomyAttribute.taxonomyAttributeValues
        val maxNumberOfValues = dbTaxonomyAttribute.maxNumberOfValues?.toInt() ?: 0

        val lowercaseLimitedAttributeValuesNames = if (
            job.limitMaxNumberOfValues == true &&
            maxNumberOfValues > 0 &&
            job.attributeValuesNamesToUpdate.size > maxNumberOfValues
        ) {
            logger.warn(
                "MatchNameAndUpdateProductAttributeValuesJob: " +
                    "Dropping values exceeding limit of attribute ${job.attributeTokenToUpdate}. " +
                    "Only first $maxNumberOfValues values of ${job.attributeValuesNamesToUpdate} will be added.",
            )
            job.attributeValuesNamesToUpdate.take(maxNumberOfValues).mapToSet { it.lowercase() }
        } else {
            job.attributeValuesNamesToUpdate.mapToSet { it.lowercase() }
        }

        return possibleAttributeValues.asSequence()
            .filter { attrValue ->
                val lowercaseAttributeValuesName = attrValue.toProductTaxonomyAttributeValue(wireAdapter)
                    .value_
                    ?.lowercase()
                lowercaseAttributeValuesName in lowercaseLimitedAttributeValuesNames
            }
            .mapToSet { it.token }
    }
}
