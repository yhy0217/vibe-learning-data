package com.faire.catalogs.category

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BackfillParameter
import com.faire.catalogs.category.jobs.UpdateCategoryTreeNodeProductsJob
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.persistence.WriteSession
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.ExposedEntityBackfill
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/*
 * This backfill occasionally needs to be run to refresh all category mappings for the entire product catalog,
 * such as when we are creating a brand new category tree
 */
@TagProductArea(ProductArea.TAXONOMY)
@Singleton
@NeverNotify
internal class CatalogsBackfillCategoryTreeNodeProducts @Inject constructor(
    private val jobPublisher: JobPublisher,
) : ExposedEntityBackfill<DbCatalogProduct, PRODUCT>() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        require(false) { "This class implements the batched backfill instead" }
    }

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): TypedCriteria<DbCatalogProduct> {
        val activeBrandsOnly = config.parametersMap[PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY]
            ?.utf8()?.nullIfEmpty()?.toBoolean()

        val taxonomyTypeTokens = config.parametersMap[PARAMETER_TAXONOMY_TYPE_TOKENS]
            ?.utf8()?.nullIfEmpty()?.split(",")?.map { it.trim().toToken<TAXONOMY_TYPE>() }

        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            if (activeBrandsOnly == true) {
                val brands = join(products.brand)
                addEq(brands.active, true)
            }
            if (taxonomyTypeTokens != null) {
                addIn(products.taxonomyType, taxonomyTypeTokens)
            }
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }.asTypedCriteria()
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<NoParameters>) {
        // Since this job just enqueues jobs, run it in dry run mode to avoid invalidating the cache
        require(config.dryRun)
        jobPublisher.publishInBatch(
            keys.map { UpdateCategoryTreeNodeProductsJob(productToken = it) },
        )
    }

    @Deprecated("Use a data class generic argument")
    override fun parameters(): List<BackfillParameter> {
        return listOf(
            BackfillParameter(
                name = PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY,
                description = "backfill products from active brands",
                required = false,
            ),
            BackfillParameter(
                name = PARAMETER_TAXONOMY_TYPE_TOKENS,
                description = "backfill only products with one of the given taxonomy types",
                required = false,
            ),
        )
    }

    companion object {
        const val PARAMETER_BACKFILL_ACTIVE_BRANDS_ONLY = "backfillActiveBrandsOnly"
        const val PARAMETER_TAXONOMY_TYPE_TOKENS = "backfillTaxonomyTypeTokens"
    }
}
