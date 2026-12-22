package com.faire.catalogs.taxonomy.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.common.TokenType.BRAND
import com.faire.common.nullIfBlank
import com.faire.common.toTokenOrNull
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * This backfill publishes [ProductTaxonomyTypePredictionJob] for all products that are:
 * - In PUBLISHED lifecycle state
 * - Have been updated within the specified date range
 * - Have null taxonomyTypeToken (no taxonomy type assigned)
 * - Unless purchasableOnly is false: are FOR_SALE on an active brand
 */
@MovedFrom("com.faire.catalogs.taxonomy.BackfillTaxonomyTypeLlavaPredictionJobs")
@TagProductArea(ProductArea.TAXONOMY)
@Singleton
@NeverNotify
internal class BackfillTaxonomyTypeLlavaPredictionJobs @Inject constructor(
    private val jobPublisher: JobPublisher,
) : YawnParameterizedBackfill<DbCatalogProduct, BackfillTaxonomyTypeLlavaPredictionJobs.Params>() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, config: BackfillConfig<Params>) {
        val productToken = entity.token

        if (config.dryRun) {
            logger.info("Dry run mode: would have published job for product token: $productToken")
            return
        }

        // Based on the construction from AdminBulkTaxonomyPrediction
        val productTaxonomyTypePredictionJob = ProductTaxonomyTypePredictionJob(
            productToken = productToken,
            // Fake the creation source to ensure eligibility for LMM prediction.
            source = ProductCreationSource(
                createdBy = Product.CreatedBy.FAIRE,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
            ),
            overrideExistingTaxonomyType = true,
        )

        jobPublisher.publish(productTaxonomyTypePredictionJob)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val cutoffDateStart = DateTime.parse(config.parameters.cutoffDateStart)
        val cutoffDateEnd = config.parameters.cutoffDateEnd?.let { DateTime.parse(it) }
        val brandToken = config.parameters.brandToken?.nullIfBlank()?.let { token ->
            requireNotNull(token.toTokenOrNull<BRAND>()) { "Invalid brandToken: $token" }
        }

        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.states.lifecycleState, Product.LifecycleState.PUBLISHED)
            if (cutoffDateEnd != null) {
                addBetween(product.updatedAt, cutoffDateStart, cutoffDateEnd)
            } else {
                addGe(product.updatedAt, cutoffDateStart)
            }
            addIsNull(product.taxonomyTypeToken)
            if (config.parameters.purchasableOnly) {
                addEq(product.states.state, Product.State.FOR_SALE)
                val brands = join(product.brand)
                addEq(brands.active, true)
            }
            if (brandToken != null) {
                addEq(product.brandToken, brandToken)
            }
        }
    }

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val cutoffDateStart = try {
            DateTime.parse(config.parameters.cutoffDateStart)
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Invalid cutoffDateStart format. Must be in format: yyyy-MM-ddTHH:mm:ss.SSSZ",
                e,
            )
        }
        val endDateString = config.parameters.cutoffDateEnd

        if (endDateString != null) {
            val cutoffDateEnd = try {
                DateTime.parse(endDateString)
            } catch (e: Exception) {
                throw IllegalArgumentException(
                    "Invalid cutoffDateEnd format. Must be in format: yyyy-MM-ddTHH:mm:ss.SSSZ",
                    e,
                )
            }

            require(cutoffDateStart.isBefore(cutoffDateEnd)) {
                "cutoffDateStart must be before cutoffDateEnd ($cutoffDateEnd)"
            }
        }

        val brandToken = config.parameters.brandToken?.nullIfBlank()
        require(brandToken == null || brandToken.toTokenOrNull<BRAND>() != null) {
            "Invalid brandToken: $brandToken"
        }

        return super.validate(config)
    }

    override fun loadEntity(
        session: WriteSession,
        entityClass: Class<DbCatalogProduct>,
        id: Id<DbCatalogProduct>,
    ): DbCatalogProduct {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.id, id)
        }.uniqueResult() ?: throw IllegalArgumentException("No DbCatalogProduct found with id $id")
    }

    companion object {
        const val CUTOFF_DATE_START_STRING = "cutoffDateStart"
        const val CUTOFF_DATE_END_STRING = "cutoffDateEnd"
        const val PURCHASABLE_ONLY_STRING = "purchasableOnly"
        const val BRAND_TOKEN_STRING = "brandToken"
    }

    data class Params(
        @Description("Start date for the range of when products were updated (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val cutoffDateStart: String,
        @Description("Optional end date for the range of when products were updated (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val cutoffDateEnd: String? = null,
        @Description("When true, only for-sale products on active brands are selected.")
        val purchasableOnly: Boolean = true,
        @Description("Optional brand token to canary a single brand before the full run.")
        val brandToken: String? = null,
    )
}
