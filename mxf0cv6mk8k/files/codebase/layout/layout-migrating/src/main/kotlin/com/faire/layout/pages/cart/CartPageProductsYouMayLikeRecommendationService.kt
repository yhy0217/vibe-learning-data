package com.faire.layout.pages.cart

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventLayoutTakeover
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSetting.ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MARKETS
import com.faire.layout.ProductsYouMayLikeHelper
import com.faire.layout.ProductsYouMayLikeHelper.Companion.MIN_SIMILAR_PRODUCTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.product.ProductRecommendationHelper
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivityFetcher
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val MAX_PRODUCT_TOKENS_FOR_DISPLAY = 10
private val EMPTY_RESULT_TTL = Duration.ofMinutes(10L)

/**
 * Resolves the cart-page "Products You May Like" carousel as a [LayoutElement]-free [Carousel]
 * payload (ranked product tokens + copy + onClick event name) for
 * [CartPageProductsYouMayLikeSduiRecommender], including data fetching, real-time ranking, and
 * promotional-event takeover logic. On web the helper's tokens are returned unranked and uncapped
 * to match the legacy empty-cart endpoint.
 */
@Singleton
class CartPageProductsYouMayLikeRecommendationService @Inject internal constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val promotionalEventLayoutTakeover: PromotionalEventLayoutTakeover,
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val productsYouMayLikeHelper: ProductsYouMayLikeHelper,
    private val retailerPreSignupActivityFetcher: RetailerPreSignupActivityFetcher,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val clock: Clock,
    private val settings: Settings,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    /**
     * Carousel payload independent of [LayoutElement].
     */
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val productTokens: List<Token<PRODUCT>>,
    )

    private data class CachedHelperProductTokens(
        val productTokens: List<Token<PRODUCT>>,
        val loadedAtMillis: Long,
    )

    private val helperProductTokensCache: LoadingCacheClient<Token<RETAILER>, CachedHelperProductTokens> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "CartPagePYML.productTokensV2",
            expireAfter = Duration.ofDays(1),
            valueTypeLiteral = object : TypeLiteral<CachedHelperProductTokens>() {},
            loader = ::loadHelperProductTokens,
            cacheSerializationPerformance = CacheSerializationPerformance.V2,
            productArea = ProductArea.CART_RECOMMENDATIONS,
        )

    fun resolveCarousel(context: LayoutCompilerContext): Carousel? {
        if (context.retailer?.ownerUserToken == null) return null

        val helperProductTokens = resolveHelperProductTokens(context.retailerToken)
        if (helperProductTokens.isEmpty()) return null

        val isWeb = context.platform == LayoutElement.Platform.WEB
        val rankedProductTokens = when {
            isWeb -> helperProductTokens
            context.retailer != null && context.requestId != null -> productRecommendationHelper.rankProductsInRealTime(
                productTokens = helperProductTokens.map { it.id },
                retailerToken = context.retailerToken,
                retailer = RecommenderRetailer.fromLayoutRetailer(context.retailer!!),
                requestId = context.requestId!!,
                sourceName = javaClass.simpleName,
                minProducts = MIN_SIMILAR_PRODUCTS,
                maxProducts = MAX_PRODUCT_TOKENS_FOR_DISPLAY,
            ).map { it.toToken<PRODUCT>() }
            else -> helperProductTokens.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY)
        }

        val onClickEventName = if (resolveHomepageDisplayPage(context.retailerToken) == HOMEPAGE) {
            CART_PAGE_PRODUCTS_YOU_MAY_LIKE
        } else {
            CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MARKETS
        }

        return Carousel(
            mainText = productsYouMayLikeHelper.getProductsYouMayLikeMainText(),
            onClickEventName = onClickEventName,
            productTokens = rankedProductTokens,
        )
    }

    private fun resolveHomepageDisplayPage(retailerToken: Token<RETAILER>): LayoutElement.DisplayPage {
        val event = getNextPromotionalEvent(retailerToken)
        val takeOverDisplayPage = event?.let {
            promotionalEventLayoutTakeover.getHomepageTakeoverDisplayPage(it, retailerToken)
        }
        return takeOverDisplayPage ?: HOMEPAGE
    }

    private fun resolveHelperProductTokens(retailerToken: Token<RETAILER>): List<Token<PRODUCT>> {
        if (!settings.get(retailerToken, ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124)) {
            return getHelperProductTokens(retailerToken)
        }

        val cached = helperProductTokensCache.get(retailerToken)
        val isStaleEmptyResult = cached.productTokens.isEmpty() &&
            clock.currentTimeMillis() - cached.loadedAtMillis >= EMPTY_RESULT_TTL.toMillis()
        if (!isStaleEmptyResult) return cached.productTokens

        return helperProductTokensCache.refresh(retailerToken).productTokens
    }

    private fun loadHelperProductTokens(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, CachedHelperProductTokens> {
        return retailerTokens.associateWith { retailerToken ->
            CachedHelperProductTokens(
                productTokens = getHelperProductTokens(retailerToken),
                loadedAtMillis = clock.currentTimeMillis(),
            )
        }
    }

    private fun getHelperProductTokens(retailerToken: Token<RETAILER>): List<Token<PRODUCT>> {
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return listOf()
        val retailerPreSignUpActivity = retailerPreSignupActivityFetcher.getRetailerPreSignUpActivity(
            retailerToken = retailerToken,
            retailerCreatedAt = retailer.createdAtMillis?.toDateTime(),
        )
        return productsYouMayLikeHelper.getProductsYouMayLikeProductTokens(
            retailerToken = retailerToken,
            retailer = retailer,
            retailerPreSignUpActivity = retailerPreSignUpActivity,
        ).orEmpty()
    }

    private fun getNextPromotionalEvent(retailerToken: Token<RETAILER>): NullablePromotionalEvent.PromotionalEvent? {
        val identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken)
        return nextOrActivePromotionalEventFetcher.getNextOrActive(identifier).promotionalEvent
    }
}
