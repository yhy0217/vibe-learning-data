@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.entities.DbCatalogProductOption.Companion.getProductOptionsByTokens
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.DelegateCacheProductsCache
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Implements [DelegateCacheProductsCache.DelegateCacheLoader]. Product and option lookups are served
 * from [WireCache]; owning-brand and option-to-product lookups are resolved with projected token reads of
 * the products / product_options tables, since hydrating a full Product proto to read one token would
 * be wasted work.
 */
@Singleton
internal class CatalogsWireCacheProductsCacheDelegateCacheLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val dynamoLocalizableWireCache: DynamoLocalizableWireCache,
    private val settings: Settings,
) : DelegateCacheProductsCache.DelegateCacheLoader {

    override fun getOwningBrands(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Token<BRAND>> {
        if (productTokens.isEmpty()) return mapOf()
        return transactor.callPrimaryReadOnly { session ->
            queryOwningBrands(session, productTokens.toSet())
        }
    }

    override fun getOwningBrandsForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
        if (optionTokens.isEmpty()) return mapOf()
        return transactor.callPrimaryReadOnly { session ->
            queryOwningBrandForOptions(session, optionTokens.toSet())
        }
    }

    override fun getProductsByTokens(
        localeKey: LocaleKey,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Product> {
        return wireCache.getProductsByTokens(localeKey, productTokens)
    }

    override fun getOptionsByTokens(
        localeKey: LocaleKey,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOption> {
        return wireCache.getProductOptionsByTokens(localeKey, optionTokens)
    }

    override fun getProductTokensForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<PRODUCT>> {
        if (optionTokens.isEmpty()) return mapOf()
        return transactor.callPrimaryReadOnly { session ->
            queryProductTokensForOptions(session, optionTokens.toSet())
        }
    }

    override fun getRawProductsByTokens(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        return dynamoLocalizableWireCache.getRawEntitiesBatchedToken(
            cacheName = DbCatalogProduct.WIRE_CACHE_NAME,
            entityClass = DbCatalogProduct::class.java,
            adapter = Product.ADAPTER,
            cacheKeys = productTokens,
        )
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
        return productTokens.asSequence()
            .chunked(settings.get(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE)) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                    addIn(products.token, chunk)
                    project(
                        CatalogsWireCacheProductsCacheDelegateCacheLoader_OwningBrandResultProjection.create(
                            token = products.token,
                            brandToken = products.brandToken,
                        ),
                    )
                }.list()
            }
            .flatten()
            .associate { it.token to it.brandToken }
    }

    @YawnProjection
    internal data class OwningBrandOptionResult(
        val token: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
    )

    private fun queryOwningBrandForOptions(
        session: ReadSession,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
        return optionTokens.asSequence()
            .chunked(settings.get(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE)) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                    addIn(options.token, chunk)
                    project(
                        CatalogsWireCacheProductsCacheDelegateCacheLoader_OwningBrandOptionResultProjection.create(
                            token = options.token,
                            brandToken = options.brandToken,
                        ),
                    )
                }.list()
            }
            .flatten()
            .associate { it.token to it.brandToken }
    }

    @YawnProjection
    internal data class OptionProductResult(
        val token: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
    )

    private fun queryProductTokensForOptions(
        session: ReadSession,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<PRODUCT>> {
        return optionTokens.asSequence()
            .chunked(settings.get(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE)) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                    addIn(options.token, chunk)
                    project(
                        CatalogsWireCacheProductsCacheDelegateCacheLoader_OptionProductResultProjection.create(
                            token = options.token,
                            productToken = options.productToken,
                        ),
                    )
                }.list()
            }
            .flatten()
            .associate { it.token to it.productToken }
    }
}
