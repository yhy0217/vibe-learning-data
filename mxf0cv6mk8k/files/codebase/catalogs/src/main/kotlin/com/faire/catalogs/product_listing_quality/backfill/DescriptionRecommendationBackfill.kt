package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Backfill that publishes [DescriptionRecommendationJob] for products published within a given time range
 * for a specific brand.
 *
 * Parameters:
 * - brandToken: The brand token to filter products by
 * - publishedAfter: Start of the published time range (format: yyyy-MM-ddTHH:mm:ss.SSSZ)
 * - publishedBefore: Optional end of the published time range (format: yyyy-MM-ddTHH:mm:ss.SSSZ)
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NotifyAfter("2026-09-27")
internal class DescriptionRecommendationBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
) : YawnParameterizedBackfill<DbCatalogProduct, DescriptionRecommendationBackfill.Params>() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, config: BackfillConfig<Params>) {
        val productToken = entity.token

        if (config.dryRun) {
            logger.info("Dry run mode: would have published DescriptionRecommendationJob for product $productToken")
            return
        }

        jobPublisher.publish(DescriptionRecommendationJob(productToken = productToken))
        logger.info("Published DescriptionRecommendationJob for product $productToken")
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val brandToken = config.parameters.brandToken.toToken<BRAND>()
        val publishedAfter = DateTime.parse(config.parameters.publishedAfter)
        val publishedBefore = config.parameters.publishedBefore?.let { DateTime.parse(it) }

        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
            addEq(product.states.lifecycleState, PUBLISHED)
            if (publishedBefore != null) {
                addBetween(product.firstPurchasableAt, publishedAfter, publishedBefore)
            } else {
                addGe(product.firstPurchasableAt, publishedAfter)
            }
        }
    }

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val publishedAfter = try {
            DateTime.parse(config.parameters.publishedAfter)
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Invalid publishedAfter format. Must be in format: yyyy-MM-ddTHH:mm:ss.SSSZ",
                e,
            )
        }

        val publishedBeforeString = config.parameters.publishedBefore
        if (publishedBeforeString != null) {
            val publishedBefore = try {
                DateTime.parse(publishedBeforeString)
            } catch (e: Exception) {
                throw IllegalArgumentException(
                    "Invalid publishedBefore format. Must be in format: yyyy-MM-ddTHH:mm:ss.SSSZ",
                    e,
                )
            }

            require(publishedAfter.isBefore(publishedBefore)) {
                "publishedAfter must be before publishedBefore ($publishedBefore)"
            }
        }

        require(config.parameters.brandToken.isNotBlank()) {
            "brandToken must not be blank"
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

    data class Params(
        @Description("Brand token to filter products by (e.g., b_12345678)")
        val brandToken: String,
        @Description("Start of the published time range (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val publishedAfter: String,
        @Description("Optional end of the published time range (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val publishedBefore: String? = null,
    )
}
