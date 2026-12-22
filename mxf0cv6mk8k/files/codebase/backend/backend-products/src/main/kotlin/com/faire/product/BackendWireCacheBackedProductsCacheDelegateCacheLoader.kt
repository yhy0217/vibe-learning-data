// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.BackendProductsCacheSettings.BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProductsByTokens
import com.faire.core.cache.getProductsByTokensIfPresent
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.http.HttpCallInTransactionChecker
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.DynamoLocalizationGates
import com.faire.localization.DynamoLocalizationReadGates
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.DbBackendProductOption.Companion.getProductOptionsByTokens
import com.faire.product.DbBackendProductOption.Companion.getProductOptionsByTokensIfPresent
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.time.Duration
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

private const val NOT_FOUND_FLAG = "NOT_FOUND"

/**
 * Implements [DelegateCacheProductsCache.DelegateCacheLoader] in terms of [WireCache]. When
 * [BackendDynamoLocalizedProductLoader] is bound, products opted into Dynamo localization and read in the current
 * user's locale are localized from their raw entries by it; other reads take the locale's wire-cache entries.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class BackendWireCacheBackedProductsCacheDelegateCacheLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val dynamoLocalizableWireCache: DynamoLocalizableWireCache,
    private val dynamoLocalizedProductLoader: Optional<BackendDynamoLocalizedProductLoader>,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val httpCallInTransactionChecker: HttpCallInTransactionChecker,
    private val settings: Settings,
    @DynamoLocalizationReadGates private val readGates: DynamoLocalizationGates,
    @CurrentUser private val currentLocaleKey: ActionScoped<LocaleKey>,
    caffeineProvider: CaffeineProvider,
) : DelegateCacheProductsCache.DelegateCacheLoader {

    /**
     * Acts as a rate limit, preventing repeated loads for a single product or option token for a short period of time.
     * This avoids unnecessary load on the DB while still allowing quick refresh when entities are created.
     */
    private val notFoundCache: LoadingCache<String, String> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = RATE_LIMIT_SINGLE_LOOKUP_TTL,
            cacheName = "${this::class.simpleName}.notFoundCache",
            valueTypeLiteral = typeLiteral<String>(),
            batchLoadFunction = { mapOf<String, String>() }, // this gets populated below in the loader methods.
            maximumSize = 1_000_000L, // This is in the worst case, 23MiB of data,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.PRODUCTS_API,
        )

    /**
     * This is called only after checking the redis cache
     * We use a number of fallbacks in order to avoid overloading the catalogs service and in order to avoid
     * as much unnecessary work as possible.
     *
     * First, check the wire cache to see if the product is there. If so, we can skip all DB accesses
     * Second, check the DB with an optimized query to load just the brand token
     * Finally, if we don't find the product at all locally, we check the catalogs service which is the source of truth.
     */
    override fun getOwningBrands(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Token<BRAND>> {
        // we don't care about the locale, so we use the most common one: EN.
        val requestedProductTokens = productTokens.toSet()
        val owningBrands = wireCache.getProductsByTokensIfPresent(LocaleKey.ENGLISH, requestedProductTokens)
            .values.associate { product -> product.token!!.toToken<PRODUCT>() to product.brandToken!!.toToken<BRAND>() }
            .toMutableMap()

        var missingTokens = requestedProductTokens - owningBrands.keys
        if (missingTokens.isEmpty()) return owningBrands

        owningBrands.putAll(
            transactor.callReplicaReadOnly { session ->
                queryOwningBrands(session, missingTokens)
            },
        )
        missingTokens = missingTokens - owningBrands.keys

        val knownNotFound = notFoundCache.getAll(missingTokens.map { it.id })
            .filter { it.value == NOT_FOUND_FLAG }
            .map { it.key.toToken<PRODUCT>() }
        missingTokens = missingTokens - knownNotFound
        if (missingTokens.isEmpty()) return owningBrands

        // Since we just checked above that we're not the source of truth, we know that this will RPC to catalogs.
        // This RPC is very fast and timed out appropriate, thus it's okay if we do it in a transaction.
        @Suppress("DEPRECATION")
        val owningBrandsFromCatalogs = httpCallInTransactionChecker.allowHttpCallInTransaction {
            try {
                catalogsServiceClient.internalGetOwningBrands(
                    request = InternalGetOwningBrandsRequest(productTokens = missingTokens.map { it.id }),
                    timeout = settings.get(BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT).duration,
                ).owningBrandProducts.associate { it.productToken!!.toToken<PRODUCT>() to it.brandToken!!.toToken<BRAND>() }
            } catch (ex: Exception) {
                // This implies the service is down in some capacity as the client already has retries built-in.
                logger.error(ex, "Failed to fetch brands from `catalogs` service as fallback: $missingTokens")
                mapOf()
            }
        }

        // Mark the tokens we didn't find as not found to prevent repeating the RPC many times for tokens that will
        // never exist.
        notFoundCache.putAll(
            (missingTokens - owningBrandsFromCatalogs.keys).map { it.id }
                .associateWith { NOT_FOUND_FLAG },
        )

        return owningBrands + owningBrandsFromCatalogs
    }

    /**
     * This is called only after checking the redis cache
     * We use a number of fallbacks in order to avoid overloading the catalogs service and in order to avoid
     * as much unnecessary work as possible.
     *
     * First, check the wire cache to see if the product is there. If so, we can skip all DB accesses
     * Second, check the DB with an optimized query to load just the brand token
     * Finally, if we don't find the product at all locally, we check the catalogs service which is the source of truth.
     */
    override fun getOwningBrandsForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
        // we don't care about the locale, so we use the most common one: EN.
        val requestedOptionTokens = optionTokens.toSet()
        val owningBrands = wireCache.getProductOptionsByTokensIfPresent(LocaleKey.ENGLISH, requestedOptionTokens)
            .values.associate { option -> option.token!!.toToken<PRODUCT_OPTION>() to option.brandToken!!.toToken<BRAND>() }
            .toMutableMap()

        var missingTokens = requestedOptionTokens - owningBrands.keys
        owningBrands.putAll(
            transactor.callReplicaReadOnly { session ->
                queryOwningBrandForOptions(session, missingTokens)
            },
        )
        missingTokens = missingTokens - owningBrands.keys

        val knownNotFound = notFoundCache.getAll(missingTokens.map { it.id }).entries.asSequence()
            .filter { it.value == NOT_FOUND_FLAG }
            .mapToSet { it.key.toToken<PRODUCT_OPTION>() }
        missingTokens = missingTokens - knownNotFound

        if (missingTokens.isEmpty()) return owningBrands

        @Suppress("DEPRECATION")
        val owningBrandsFromCatalogs = httpCallInTransactionChecker.allowHttpCallInTransaction {
            try {
                catalogsServiceClient.internalGetOwningBrands(
                    request = InternalGetOwningBrandsRequest(optionTokens = missingTokens.map { it.id }),
                    timeout = settings.get(BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT).duration,
                ).owningBrandOptions.associate {
                    it.optionToken!!.toToken<PRODUCT_OPTION>() to it.brandToken!!.toToken<BRAND>()
                }
            } catch (ex: Exception) {
                // This implies the service is down in some capacity as the client already has retries built-in.
                logger.error(ex, "Failed to fetch brands from `catalogs` service as fallback: $missingTokens")
                mapOf()
            }
        }

        // Mark the tokens we didn't find as not found to prevent repeating the RPC many times for tokens that will
        // never exist.
        notFoundCache.putAll(
            (missingTokens - owningBrandsFromCatalogs.keys).map { it.id }
                .associateWith { NOT_FOUND_FLAG },
        )

        return owningBrands + owningBrandsFromCatalogs
    }

    override fun getProductsByTokens(
        localeKey: LocaleKey,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Product> {
        val loader = dynamoLocalizedProductLoader.getOrNull()
        if (loader == null || !isCurrentLocale(localeKey)) return wireCache.getProductsByTokens(localeKey, productTokens)
        val dynamoLocalizedTokens = readGates.filterEnabled(settings, productTokens.toSet())
        if (dynamoLocalizedTokens.isEmpty()) return wireCache.getProductsByTokens(localeKey, productTokens)
        val (dynamoLocalized, others) = productTokens.partition { it in dynamoLocalizedTokens }
        return wireCache.getProductsByTokens(localeKey, others) +
            loader.getProductsByTokens(dynamoLocalized)
    }

    private fun isCurrentLocale(localeKey: LocaleKey): Boolean {
        return try {
            currentLocaleKey.get() == localeKey
        } catch (_: IllegalStateException) {
            false
        }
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
        return transactor.callReplicaReadOnly { session ->
            queryProductTokensForOptions(session, optionTokens.toSet())
        }
    }

    override fun getRawProductsByTokens(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        val loader = dynamoLocalizedProductLoader.getOrNull()
        if (loader != null) return loader.getRawProductsByTokens(productTokens)
        return dynamoLocalizableWireCache.getRawEntitiesBatchedToken(
            cacheName = DbBackendProduct.WIRE_CACHE_NAME,
            entityClass = DbBackendProduct::class.java,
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
        val results = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                BackendWireCacheBackedProductsCacheDelegateCacheLoader_OwningBrandResultProjection.create(
                    token = products.token,
                    brandToken = products.brandToken,
                ),
            )
        }.list()
        return results.associate { it.token to it.brandToken }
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
        val results = session.createYawnProjectedCriteria(DbBackendProductOptionTable) { options ->
            addIn(options.token, optionTokens)
            project(
                BackendWireCacheBackedProductsCacheDelegateCacheLoader_OwningBrandOptionResultProjection.create(
                    token = options.token,
                    brandToken = options.brandToken,
                ),
            )
        }.list()
        return results.associate { it.token to it.brandToken }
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
        val results = session.createYawnProjectedCriteria(DbBackendProductOptionTable) { options ->
            addIn(options.token, optionTokens)
            project(
                BackendWireCacheBackedProductsCacheDelegateCacheLoader_OptionProductResultProjection.create(
                    token = options.token,
                    productToken = options.productToken,
                ),
            )
        }.list()
        return results.associate { it.token to it.productToken }
    }

    companion object {
        val RATE_LIMIT_SINGLE_LOOKUP_TTL: Duration = Duration.ofSeconds(30)
    }
}
