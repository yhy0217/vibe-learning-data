package com.faire.catalogs.products.backfill

import com.faire.catalogs.persistence.DbCatalogProduct
import com.faire.catalogs.persistence.DbCatalogProductTable
import com.faire.catalogs.proto.BrandBackfillFilterParams
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.NamedEventBackfillFilter
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
internal class BrandNonDeletedProductsEventBackfillFilter @Inject constructor() :
    NamedEventBackfillFilter<DbCatalogProduct, Token<PRODUCT>, BrandBackfillFilterParams> {

    override val name: String = FILTER_NAME
    override val entityClass: KClass<DbCatalogProduct> = DbCatalogProduct::class
    override val parametersClass: KClass<BrandBackfillFilterParams> = BrandBackfillFilterParams::class

    override fun buildCriteria(
        session: ReadSession,
        params: BrandBackfillFilterParams,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val brandTokens = params.brandTokens.map { it.toToken<BRAND>() }
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.brandToken, brandTokens)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }
    }

    companion object {
        const val FILTER_NAME = "BRAND_NON_DELETED_PRODUCTS"
    }
}
