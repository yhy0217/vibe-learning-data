package com.faire.catalogs.taxonomy.backfill

import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * This backfill is intended to be used by ##pod-listing-quality-product-attributes when we need to delete
 * product attributes that were added by GPT. This backfill will remove all GPT attributes from all products of a brand.
 */

@MovedFrom("com.faire.catalogs.taxonomy.BrandProductsRemoveGptAttributesBackfill")
@TagProductArea(ProductArea.TAXONOMY)
@NeverNotify
internal class BrandProductsRemoveGptAttributesBackfill @Inject constructor() :
    YawnExposedEntityParametrizedBackfill<
        DbCatalogProduct,
        PRODUCT,
        BrandProductsRemoveGptAttributesBackfill.Parameters,
        >() {

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val brandToken = parameters.brandToken
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, SOFT_DELETED)
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        val dbExistingGptAttributeValues = entity.getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.source == GPT_TAG }

        val attributeValueTokens = dbExistingGptAttributeValues.mapNotNull { it.taxonomyAttributeValueToken }
            .joinToString(",")
        logger.info(
            message = "Removing GPT attributes from product ${entity.token} (dryRun=$dryRun)",
            metadata = mapOf(
                "attributeValueTokens" to attributeValueTokens,
            ),
        )

        if (dryRun) return

        for (dbExistingGptAttributeValue in dbExistingGptAttributeValues) {
            dbExistingGptAttributeValue.deleted = true
        }
    }

    /**
     * Parameters for backfill.
     */
    data class Parameters(
        val brandTokenString: String,
    ) {
        val brandToken: Token<BRAND> = brandTokenString.trim().toToken()

        constructor(
            brandToken: Token<BRAND>,
        ) : this(brandToken.id)
    }
}
