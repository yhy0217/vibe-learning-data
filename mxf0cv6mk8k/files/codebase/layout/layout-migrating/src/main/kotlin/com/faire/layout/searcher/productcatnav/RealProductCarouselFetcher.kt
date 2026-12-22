package com.faire.layout.searcher.productcatnav

import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.fromLayoutBrand
import com.faire.brand.restrictions.fromLayoutRetailer
import com.faire.category.CategoryTreeService
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.migrating.ProductCarouselFetcher
import com.faire.localization.LocaleAwareCacheKey
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserGroup
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.time.Duration

private const val DEFAULT_PAGE_SIZE = 70L

@Singleton
@TagProductArea(ProductArea.CATEGORY_RESULTS)
class RealProductCarouselFetcher @Inject internal constructor(
    private val categoryTreeService: CategoryTreeService,
    private val catNavClient: ProductsCatNavClient,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    caffeineProvider: CaffeineProvider,
    private val brandRestrictions: BrandRestrictions,
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : ProductCarouselFetcher {
    // Pair(categoryPathIdentifier, filterKeys) to its corresponding top catnav search results (products)
    private val catnavSearchProductTokensCache: LoadingCache<CatnavSearchProductCacheKey, List<Token<PRODUCT>>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofHours(2),
            cacheName = "RealProductCarouselFetcher.catnavSearchProductTokensCache",
            valueTypeLiteral = object : TypeLiteral<List<Token<PRODUCT>>>() {},
            batchLoadFunction = this::getCatnavSearchProducts,
            maximumSize = 50_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CATEGORY_RESULTS,
        )

    override fun catnavSearchProductTokens(
        pathIdentifier: String,
        filterKeys: List<String>,
        retailerToken: String?,
    ): List<Token<PRODUCT>> {
        val treeTypeAndUserGroup = if (retailerToken != null) {
            categoryTreeService.getRetailerTreeTypeAndUserGroup(retailerToken.toToken())
        } else {
            null
        }

        val catnavSearchProductCacheKey = CatnavSearchProductCacheKey(
            pathIdentifier,
            filterKeys,
            localeKeyProvider.get(),
            treeTypeAndUserGroup?.userGroup,
        )
        return catnavSearchProductTokensCache[catnavSearchProductCacheKey] ?: listOf()
    }

    override fun filterEligibleProductForRetailer(
        retailer: LayoutRetailer?,
        products: List<LayoutProduct>,
    ): List<LayoutProduct> {
        if (retailer == null) {
            return products.filterNot { it.preorderable == true }
        }

        val brands = layoutEntitiesProvider.getLayoutBrandsByToken(products.mapNotNullToSet { it.brandToken?.toToken() })
        val retailerBrandRestrictions = BrandRestrictions.BrandRestrictionsRetailer.fromLayoutRetailer(retailer)
        val zipCodeProtectedBrandTokens = retailer.token?.toToken<RETAILER>()?.let { retailerToken ->
            retailerZipCodeProtector.getBrands(retailerToken)
        } ?: setOf()

        return products
            .asSequence()
            // filter out ineligible preorder products
            .filterNot { retailer.identityConfirmed == false && it.preorderable == true }
            // filter out ineligible brand restriction products
            .filterNot { product ->
                val brand = brands[product.brandToken!!.toToken()] ?: return@filterNot false
                brandRestrictions.isBrandForbidden(
                    BrandRestrictions.BrandRestrictionsBrand.fromLayoutBrand(brand),
                    retailerBrandRestrictions,
                )
            }
            // filter out ineligible zip code protection products
            .filterNot { product ->
                product.brandToken!!.toToken() in zipCodeProtectedBrandTokens
            }
            .toList()
    }

    private fun getCatnavSearchProducts(
        catnavSearchProductCacheKeys: Set<CatnavSearchProductCacheKey>,
    ): Map<CatnavSearchProductCacheKey, List<Token<PRODUCT>>> {
        return catnavSearchProductCacheKeys.associateWith { cacheKey ->
            catNavClient.search(
                cacheKey.categoryPathIdentifier,
                paginationData = RequestPaginationData(1, DEFAULT_PAGE_SIZE),
                filterKeys = cacheKey.filterKeys.map { supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(it) },
                retailerToken = retailerTokenProvider.getIfInScope()?.token,
            ).productTokens
        }
    }

    private data class CatnavSearchProductCacheKey(
        val categoryPathIdentifier: String,
        val filterKeys: List<String>,
        override val localeKey: LocaleKey,
        val userGroup: UserGroup?,
    ) : LocaleAwareCacheKey
}
