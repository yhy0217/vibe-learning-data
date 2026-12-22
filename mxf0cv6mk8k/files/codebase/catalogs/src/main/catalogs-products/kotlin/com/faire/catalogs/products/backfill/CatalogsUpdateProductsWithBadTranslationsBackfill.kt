package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.UpdateProductWithBadTranslationsJob
import com.faire.common.TokenType.PRODUCT
import com.faire.common.splitByWhitespace
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * Backfill to update products with bad translations.
 */
@MovedFrom("com.faire.catalogs.products.CatalogsUpdateProductsWithBadTranslationsBackfill")
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogsUpdateProductsWithBadTranslationsBackfill @Inject internal constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val jobPublisher: JobPublisher,
) : YawnExposedEntityParametrizedBackfill<DbCatalogProduct, PRODUCT, CatalogsUpdateProductsWithBadTranslationsBackfill.Parameters>() {
    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        logger.info(
            message = "Updating product with bad translations",
            metadata = mapOf(
                "dryRun" to dryRun,
                "product" to entity.toString(),
            ),
        )

        if (dryRun) {
            return
        }

        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(entity.brandToken)
        jobPublisher.publish(UpdateProductWithBadTranslationsJob(entity.token, localeKey))
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, parameters.productTokens.splitByWhitespace().map { it.trim().toToken() })
            addNotEq(products.states.lifecycleState, SOFT_DELETED)
        }
    }

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        require(config.parameters.productTokens.isNotBlank()) {
            "productTokens parameter must not be blank"
        }
        return super.validate(config)
    }

    /**
     * Parameters for the backfill. Allows running this over a specified set of products.
     */
    data class Parameters(
        @Description("Space-separated list of product tokens.")
        val productTokens: String,
    )
}
