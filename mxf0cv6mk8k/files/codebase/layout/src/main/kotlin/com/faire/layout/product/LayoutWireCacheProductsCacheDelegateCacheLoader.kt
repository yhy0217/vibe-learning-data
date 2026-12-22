package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.DbProductTable
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.DelegateCacheProductsCache
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implements [DelegateCacheProductsCache.DelegateCacheLoader] in terms of [LayoutEntitiesProvider].
 */
@Singleton
internal class LayoutWireCacheProductsCacheDelegateCacheLoader @Inject constructor(
    private val transactor: Transactor,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : DelegateCacheProductsCache.DelegateCacheLoader {

    override fun getOwningBrands(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Token<BRAND>> {
        val owningBrandsFromCache = layoutEntitiesProvider.getLayoutProductsByToken(
            productTokens,
        ).values.associate { product -> product.token!!.toToken<PRODUCT>() to product.brandToken!!.toToken<BRAND>() }

        val missingTokens = productTokens.toSet() - owningBrandsFromCache.keys
        if (missingTokens.isEmpty()) return owningBrandsFromCache

        val owningBrandsFromDb = transactor.callPrimaryReadOnly { session ->
            queryOwningBrands(session, missingTokens.toSet())
        }
        return owningBrandsFromCache + owningBrandsFromDb
    }

    override fun getOwningBrandsForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun getProductsByTokens(
        localeKey: LocaleKey,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Product> {
        TODO("Not yet implemented")
    }

    override fun getOptionsByTokens(
        localeKey: LocaleKey,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOption> {
        TODO("Not yet implemented")
    }

    override fun getProductTokensForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<PRODUCT>> {
        TODO("Not yet implemented")
    }

    override fun getRawProductsByTokens(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        TODO("Not yet implemented")
    }

    @YawnProjection
    internal data class OwningBrandResult(
        val token: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
    )

    private fun queryOwningBrands(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        val results = session.createYawnProjectedCriteria(DbProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                LayoutWireCacheProductsCacheDelegateCacheLoader_OwningBrandResultProjection.create(
                    token = products.token,
                    brandToken = products.brandToken,
                ),
            )
        }.list()
        return results.associate { it.token to it.brandToken }
    }
}
