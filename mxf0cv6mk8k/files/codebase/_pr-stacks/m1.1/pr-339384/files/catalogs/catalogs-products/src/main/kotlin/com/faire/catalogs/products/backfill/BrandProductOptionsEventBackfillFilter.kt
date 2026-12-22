package com.faire.catalogs.products.backfill

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.proto.BrandBackfillFilterParams
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.NamedEventBackfillFilter
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
internal class BrandProductOptionsEventBackfillFilter @Inject constructor() :
    NamedEventBackfillFilter<DbCatalogProductOption, Token<PRODUCT_OPTION>, BrandBackfillFilterParams> {

    override val name: String = FILTER_NAME
    override val entityClass: KClass<DbCatalogProductOption> = DbCatalogProductOption::class
    override val parametersClass: KClass<BrandBackfillFilterParams> = BrandBackfillFilterParams::class

    override fun buildCriteria(
        session: ReadSession,
        params: BrandBackfillFilterParams,
    ): EntityYawnQueryBuilder<DbCatalogProductOption, *> {
        val brandTokens = params.brandTokens.map { it.toToken<BRAND>() }
        return session.createYawnCriteria(DbCatalogProductOptionTable) { options ->
            addIn(options.brandToken, brandTokens)
        }
    }

    companion object {
        const val FILTER_NAME = "BRAND_PRODUCT_OPTIONS"
    }
}
