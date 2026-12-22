package com.faire.catalogs.taxonomy.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.taxonomy_predictor.jobs.BookAdultLlmFallbackJob
import com.faire.common.Randoms
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.nullIfBlank
import com.faire.common.toToken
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
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

private const val DEFAULT_PUBLISH_SPREAD_HOURS = 480
private const val BOOKS_BY_SPLITSHOPS_BRAND_TOKEN = "b_4d6jvdz5w2"

@MovedFrom("com.faire.catalogs.taxonomy.BackfillBookAdultLlmFallbackJobs")
@TagProductArea(ProductArea.TAXONOMY)
@Singleton
@NeverNotify
internal class BackfillBookAdultLlmFallbackJobs @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val randoms: Randoms,
) : YawnParameterizedBackfill<DbCatalogProduct, BackfillBookAdultLlmFallbackJobs.Params>() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, config: BackfillConfig<Params>) {
        val productToken = entity.token

        if (config.dryRun) {
            logger.info("Dry run: would publish BookAdultLlmFallbackJob for $productToken")
            return
        }

        jobPublisher.publish(
            job = BookAdultLlmFallbackJob(
                productToken = productToken,
                expectedTaxonomyTypeToken = requireNotNull(entity.taxonomyTypeToken),
                purchasableOnly = config.parameters.purchasableOnly,
            ),
            delay = publishDelay(config.parameters),
        )
    }

    private fun publishDelay(params: Params): Duration {
        val spreadSeconds = Duration.ofHours(params.resolvedPublishSpreadHours().toLong()).seconds
        if (spreadSeconds == 0L) {
            return Duration.ZERO
        }
        return Duration.ofSeconds(randoms.nextLong(spreadSeconds))
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val taxonomyTypeToken = requireNotNull(config.parameters.taxonomyTypeToken.toTokenOrNull<TAXONOMY_TYPE>()) {
            "Invalid taxonomyTypeToken: ${config.parameters.taxonomyTypeToken}"
        }
        val brandToken = config.parameters.brandToken?.nullIfBlank()?.let { token ->
            requireNotNull(token.toTokenOrNull<BRAND>()) { "Invalid brandToken: $token" }
        }

        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.taxonomyTypeToken, taxonomyTypeToken)
            addEq(product.states.lifecycleState, Product.LifecycleState.PUBLISHED)
            if (config.parameters.purchasableOnly) {
                addEq(product.states.state, Product.State.FOR_SALE)
                val brands = join(product.brand)
                addEq(brands.active, true)
            }
            if (brandToken != null) {
                addEq(product.brandToken, brandToken)
            } else {
                addNotEq(product.brandToken, BOOKS_BY_SPLITSHOPS_BRAND_TOKEN.toToken<BRAND>())
            }
        }
    }

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        requireNotNull(config.parameters.taxonomyTypeToken.toTokenOrNull<TAXONOMY_TYPE>()) {
            "Invalid taxonomyTypeToken: ${config.parameters.taxonomyTypeToken}"
        }

        val brandToken = config.parameters.brandToken?.nullIfBlank()
        require(brandToken == null || brandToken.toTokenOrNull<BRAND>() != null) {
            "Invalid brandToken: $brandToken"
        }

        val publishSpreadHours = config.parameters.publishSpreadHours
        require(publishSpreadHours == null || publishSpreadHours >= 0) {
            "publishSpreadHours must not be negative: $publishSpreadHours"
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
        @Description("Taxonomy type token to re-predict. Defaults to Book - Adult (tt_65wyiikk67).")
        val taxonomyTypeToken: String = "tt_65wyiikk67",
        @Description(
            "Optional brand token to run a single brand, for example to canary before the full run. Full runs " +
                "skip Books by splitShops ($BOOKS_BY_SPLITSHOPS_BRAND_TOKEN), which Ops backfills separately. " +
                "Set this to that token to run it on its own.",
        )
        val brandToken: String? = null,
        @Description("When true, only published + for-sale products on active brands are selected.")
        val purchasableOnly: Boolean = true,
        @Description(
            "Hours to spread job publishes over, at a random delay per product. Size it so the cohort drains " +
                "at the queue's consumer rate (~600 jobs/hour per consumer). Defaults to 0 when brandToken is set, " +
                "otherwise $DEFAULT_PUBLISH_SPREAD_HOURS.",
        )
        val publishSpreadHours: Int? = null,
    ) {
        fun resolvedPublishSpreadHours(): Int =
            publishSpreadHours ?: if (brandToken.isNullOrBlank()) DEFAULT_PUBLISH_SPREAD_HOURS else 0
    }
}
