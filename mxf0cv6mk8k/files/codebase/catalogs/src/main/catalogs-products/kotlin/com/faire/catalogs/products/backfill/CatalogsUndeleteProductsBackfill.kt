package com.faire.catalogs.products.backfill

import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.service.RealProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

/**
 * This backfill is intended to be used by #pod-brand-catalog-completeness when we need to restore
 * accidentally-deleted products.
 *
 * See https://www.notion.so/faire/Brand-Onboarding-FAQ-9efd3968da55418aa26c971dca090b1d?p=a4fb5f47f39749c9b4313d1c838f7265&pm=s
 * for details.
 */
@MovedFrom("com.faire.catalogs.products.CatalogsUndeleteProductsBackfill")
@Singleton
@TagProductArea(ProductArea.PRODUCTS)
@NeverNotify
internal class CatalogsUndeleteProductsBackfill @Inject internal constructor(
    private val productLifecycleStateService: RealProductLifecycleStateService,
) : YawnExposedEntityParametrizedBackfill<DbCatalogProduct, PRODUCT, CatalogsUndeleteProductsBackfill.Parameters>() {

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        val dbProductOptions = entity.optionsIncludingDeleted
            .filter { it.states.isDeleted }

        if (dbProductOptions.isEmpty()) {
            logger.warn("Could not find any options to undelete for ${entity.token}")
            return
        }

        if (dryRun) {
            return
        }

        if (entity.states.isDeleted) {
            // Undelete the product
            val updated = productLifecycleStateService.internalUndeleteProductAsUnpublished(session, entity)
            if (updated.hasProductUpdates) {
                session.update(entity)
            }
        }

        // Undelete Options
        for (dbProductOption in dbProductOptions) {
            productLifecycleStateService.updateOptionLifecycleState(
                session = session,
                dbOption = dbProductOption,
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            )
            session.update(dbProductOption)
        }

        logger.info("Undeleted ${dbProductOptions.size} options for ${entity.token}")

        // TODO support undeleting prepacks. e.g. Undo what happens in
        // prePackUtils.deleteAllPrePacksForProduct(session, dbProduct)
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokens = parameters.productTokens
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, productTokens)
        }
    }

    /**
     * Parameters for backfill.
     */
    data class Parameters(
        val productTokensString: String,
    ) {
        /** The list of product tokens to undelete, whitespace separated. */
        val productTokens: Set<Token<PRODUCT>> = productTokensString.splitToSequence(" ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapToSet { it.toToken() }

        constructor(
            vararg productTokens: Token<PRODUCT>,
        ) : this(productTokens.joinToString(" "))
    }
}
