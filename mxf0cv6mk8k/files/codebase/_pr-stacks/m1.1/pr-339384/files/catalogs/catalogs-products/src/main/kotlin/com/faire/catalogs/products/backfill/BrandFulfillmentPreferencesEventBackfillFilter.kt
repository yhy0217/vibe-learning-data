package com.faire.catalogs.products.backfill

import com.faire.catalogs.persistence.fulfillment.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.DbCatalogProductOptionFulfillmentPreferencesTable
import com.faire.catalogs.proto.BrandBackfillFilterParams
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.NamedEventBackfillFilter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

@Singleton
internal class BrandFulfillmentPreferencesEventBackfillFilter @Inject constructor() :
    NamedEventBackfillFilter<
        DbCatalogProductOptionFulfillmentPreferences,
        Token<PRODUCT_OPTION>,
        BrandBackfillFilterParams,
        > {

    override val name: String = FILTER_NAME
    override val entityClass: KClass<DbCatalogProductOptionFulfillmentPreferences> =
        DbCatalogProductOptionFulfillmentPreferences::class
    override val parametersClass: KClass<BrandBackfillFilterParams> = BrandBackfillFilterParams::class

    override fun buildCriteria(
        session: ReadSession,
        params: BrandBackfillFilterParams,
    ): EntityYawnQueryBuilder<DbCatalogProductOptionFulfillmentPreferences, *> {
        val brandTokens = params.brandTokens.map { it.toToken<BRAND>() }
        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentPreferencesTable) { preferences ->
            addIn(preferences.brandToken, brandTokens)
        }
    }

    override fun loadBatch(
        session: ReadSession,
        keys: List<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOptionFulfillmentPreferences> {
        if (keys.isEmpty()) return listOf()

        val loaded = session.createYawnCriteria(DbCatalogProductOptionFulfillmentPreferencesTable) { preferences ->
            join(preferences.productOption, joinType = JoinType.LEFT_OUTER_JOIN)
            addIn(preferences.productOptionToken, keys)
        }.list()

        val (valid, orphans) = loaded.partition { it.productOption != null }
        if (orphans.isNotEmpty()) {
            logger.warn(
                "Skipping orphan fulfillment preferences missing productOption during event backfill",
                CustomLogDetails.metadata(
                    "filterName" to FILTER_NAME,
                    "skippedCount" to orphans.size,
                    "sampleProductOptionToken" to orphans.first().productOptionToken.id,
                ),
            )
        }
        return valid
    }

    companion object {
        const val FILTER_NAME = "BRAND_FULFILLMENT_PREFERENCES"
    }
}
