package com.faire.catalogs.persistence.queries

import com.faire.api.ApiException.Companion.notFound
import com.faire.brand.BrandsBatchJobProcessor.Companion.FetchBrandsMode
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.DbCatalogBrandTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.persistence.EntityWithTokenIdQueriesImpl
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import org.hibernate.criterion.MatchMode
import org.joda.money.CurrencyUnit

object BrandQueries : EntityWithTokenIdQueriesImpl<DbCatalogBrand, BRAND>(DbCatalogBrand::class.java) {
    fun getNameAndShopCurrencyByToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): BrandNameAndShopCurrency {
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            addEq(brands.token, brandToken)
            project(
                BrandNameAndShopCurrencyProjection.create(
                    name = brands.name,
                    shopCurrency = brands.shopCurrency,
                ),
            )
        }.uniqueResult() ?: throw notFound("Brand not found: $brandToken")
    }

    fun getBrandOwnerLocaleKey(session: ReadSession, brandToken: Token<BRAND>): LocaleKey? {
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            val owners = join(brands.owner)
            addEq(brands.token, brandToken)
            project(owners.localeKey)
        }.uniqueResult()
    }

    fun findCatalogBuildLocaleKeysByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, LocaleKey?> {
        if (brandTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            addIn(brands.token, brandTokens)
            project(
                BrandQueries_BrandTokenAndCatalogBuildLocaleKeyProjection.create(
                    brandToken = brands.token,
                    catalogBuildLocaleKey = brands.catalogBuildLocaleKey,
                ),
            )
        }.list().associate { it.brandToken to it.catalogBuildLocaleKey }
    }

    fun isActiveByToken(session: ReadSession, brandToken: Token<BRAND>): Boolean {
        return session.createYawnCriteria(DbCatalogBrandTable) { brand ->
            addEq(brand.token, brandToken)
            addEq(brand.active, true)
        }.exists()
    }

    /**
     * Returns the `shopCurrency` for each requested brand.
     */
    fun findShopCurrenciesByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, CurrencyUnit> {
        if (brandTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            addIn(brands.token, brandTokens)
            project(
                BrandQueries_BrandTokenAndShopCurrencyProjection.create(
                    brandToken = brands.token,
                    shopCurrency = brands.shopCurrency,
                ),
            )
        }.list().associate { it.brandToken to it.shopCurrency }
    }

    fun findNamesByTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, String> {
        if (brandTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            addIn(brands.token, brandTokens)
            project(
                BrandQueries_BrandTokenAndNameProjection.create(
                    brandToken = brands.token,
                    name = brands.name,
                ),
            )
        }.list().associate { it.brandToken to it.name }
    }

    fun cursorBasedFindBrandTokens(
        session: ReadSession,
        previousCursorBrandId: Id<DbCatalogBrand>?,
        batchSize: Int,
        ignoreTestBrands: Boolean,
        fetchBrandsMode: FetchBrandsMode,
    ): List<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            if (ignoreTestBrands) {
                addNotLike(brands.name, TEST_BRAND_NAME_PREFIX, MatchMode.START)
            }
            if (previousCursorBrandId != null) {
                addGt(brands.id, previousCursorBrandId)
            }
            when (fetchBrandsMode) {
                FetchBrandsMode.ALL -> {}
                FetchBrandsMode.CURRENTLY_ACTIVE -> {
                    addEq(brands.active, true)
                }
                FetchBrandsMode.EVER_ACTIVE -> {
                    throw IllegalArgumentException(
                        "firstActiveAt is not supported in catalogs, so EVER_ACTIVE is not supported",
                    )
                }
            }
            orderAsc(brands.id)
            project(brands.token)
        }.maxResults(batchSize).list()
    }

    @YawnProjection
    internal data class BrandTokenAndName(
        val brandToken: Token<BRAND>,
        val name: String,
    )

    @YawnProjection
    internal data class BrandTokenAndShopCurrency(
        val brandToken: Token<BRAND>,
        val shopCurrency: CurrencyUnit,
    )

    @YawnProjection
    internal data class BrandTokenAndCatalogBuildLocaleKey(
        val brandToken: Token<BRAND>,
        val catalogBuildLocaleKey: LocaleKey?,
    )

    private const val TEST_BRAND_NAME_PREFIX = "Some Test Brand"
}

@YawnProjection
data class BrandNameAndShopCurrency(
    val name: String,
    val shopCurrency: CurrencyUnit,
)
