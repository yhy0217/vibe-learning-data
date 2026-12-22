package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.taxonomy.jobs.ImportProductTaxonomyAttributeValueJob
import com.faire.catalogs.taxonomy.service.LqImportProductTaxonomyAttributeValue
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.settings.CoreProductListingQualitySettings.LQ_PDP_ATTRIBUTE_IMPORT_APPROVED_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ImportProductTaxonomyAttributeValueJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val catalogProductFetcher: CatalogProductFetcher,
    private val productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory,
) : JobHandler<ImportProductTaxonomyAttributeValueJob> {

    override fun handle(job: ImportProductTaxonomyAttributeValueJob): JobRun {
        val approvedTokens = settings.get(LQ_PDP_ATTRIBUTE_IMPORT_APPROVED_ATTRIBUTE_TOKENS)
        if (job.attributeToken !in approvedTokens) {
            return JobRun.skip("Attribute token ${job.attributeToken} is not in LQ approved allowlist.")
        }

        val productToken = job.productToken.toToken<PRODUCT>()
        val attributeToken = job.attributeToken.toToken<TAXONOMY_ATTRIBUTE>()
        val cleanedValue = normalizeCommaSpacing(job.value)

        val preCheckResult = transactor.callReplicaReadOnly { session ->
            validate(session, job, productToken, attributeToken, cleanedValue)
        }

        if (preCheckResult != null) {
            return JobRun.skip(preCheckResult)
        }

        transactor.callPrimary { session ->
            upsertAttributeValue(session, productToken, attributeToken, cleanedValue)
        }

        logger.info {
            "Processed ImportProductTaxonomyAttributeValueJob: product=${job.productToken} " +
                "attribute=${job.attributeToken} modelVersion=${job.modelVersion} source=BRAND_TAG"
        }

        return JobRun.done()
    }

    private fun validate(
        session: ReadSession,
        job: ImportProductTaxonomyAttributeValueJob,
        productToken: Token<PRODUCT>,
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        cleanedValue: String,
    ): String? {
        val product = catalogProductFetcher.findByToken(session, productToken)
        if (product.states.isDeleted) {
            return "Product ${job.productToken} not found or deleted."
        }

        val attribute = TaxonomyAttributeQueries.findByTokenOrNull(session, attributeToken)
            ?: return "Attribute ${job.attributeToken} not found, skipping."

        if (attribute.type != TEXT) {
            return "Attribute ${job.attributeToken} is not a TEXT attribute, skipping."
        }

        if (cleanedValue.isBlank()) {
            return "Value for attribute ${job.attributeToken} is blank, skipping."
        }

        if (cleanedValue == LqImportProductTaxonomyAttributeValue.NOT_FOUND_SENTINEL_VALUE) {
            return "Value for attribute ${job.attributeToken} is NOT_FOUND, skipping."
        }

        val upperLimit = attribute.valueUpperLimit
        if (upperLimit != null && cleanedValue.length > upperLimit) {
            return "Value for attribute ${job.attributeToken} exceeds upper limit of $upperLimit chars, skipping."
        }

        val hasAdminOverrideConflict = product.getTaxonomyAttributeValues(includeDeleted = false)
            .any { it.taxonomyAttribute.name == attribute.name && it.source in ADMIN_OVERRIDE_SOURCES }
        if (hasAdminOverrideConflict) {
            return "Admin-set value for attribute '${attribute.name}' " +
                "already exists on product ${job.productToken}, skipping."
        }

        val existingBrandTagValue = product.getTaxonomyAttributeValues(includeDeleted = true)
            .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
        if (existingBrandTagValue != null && !existingBrandTagValue.deleted &&
            existingBrandTagValue.strValue == cleanedValue
        ) {
            return "Value for attribute ${job.attributeToken} is unchanged, skipping."
        }

        return null
    }

    private fun upsertAttributeValue(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        cleanedValue: String,
    ) {
        val product = catalogProductFetcher.findMutableByToken(session, productToken)
        val attribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)

        val existing = product.getTaxonomyAttributeValues(includeDeleted = true)
            .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }

        if (existing != null) {
            existing.deleted = false
            existing.setStrValue(session, cleanedValue, LocaleKey.ENGLISH)
            session.update(existing)
        } else {
            productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = attribute,
                dbProduct = product,
                stringValue = cleanedValue,
                source = BRAND_TAG,
                localeKey = LocaleKey.ENGLISH,
            )
        }
    }
}

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

private val ADMIN_OVERRIDE_SOURCES = setOf(ADMIN_TAG)

private fun normalizeCommaSpacing(value: String): String = value.replace(Regex(",(?!\\s)"), ", ")
