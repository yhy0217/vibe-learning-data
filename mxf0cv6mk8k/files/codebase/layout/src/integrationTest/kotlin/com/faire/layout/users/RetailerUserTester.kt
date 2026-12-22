package com.faire.layout.users

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.address.LegacyStateOrProvince.CA
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.TokenType.TREND
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.common.increment
import com.faire.common.test.ForTests
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.TestEventBus
import com.faire.core.inject.seedMapEntry
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.core.time.Clock
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.BatchFetchRetailerAssistantProductsAndBrandsAction
import com.faire.layout.actions.GetLayoutV3BrandPageAboutAction
import com.faire.layout.actions.GetLayoutV3BrandPageBannerAction
import com.faire.layout.actions.GetLayoutV3BrandPageCategoryNavigationAction
import com.faire.layout.actions.GetLayoutV3BrandPageGridAction
import com.faire.layout.actions.GetLayoutV3BrandPageHeaderAction
import com.faire.layout.actions.GetLayoutV3BrandPageLayoutAction
import com.faire.layout.actions.GetLayoutV3BrandPageSearchSuggestionsAction
import com.faire.layout.actions.GetLayoutV3BrowseTabAction
import com.faire.layout.actions.GetLayoutV3CartAction
import com.faire.layout.actions.GetLayoutV3FaireSourceAtcMiniShopAction
import com.faire.layout.actions.GetLayoutV3FaireSourceCheckoutInterstitialAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopBrandViewAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopPageHeaderAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopProductViewAction
import com.faire.layout.actions.GetLayoutV3FindSimilarAction
import com.faire.layout.actions.GetLayoutV3FlashSalesAction
import com.faire.layout.actions.GetLayoutV3HomepageAction
import com.faire.layout.actions.GetLayoutV3OrdersAction
import com.faire.layout.actions.GetLayoutV3PostAtcToastAction
import com.faire.layout.actions.GetLayoutV3ProductPageLayoutAction
import com.faire.layout.actions.GetLayoutV3RecommendationsLandingPageAction
import com.faire.layout.actions.GetLayoutV3RecommendationsSectionAction
import com.faire.layout.actions.GetLayoutV3ReorderHubAction
import com.faire.layout.actions.GetLayoutV3SearchPageAction
import com.faire.layout.actions.GetLayoutV3SearchSuggestionsEmptyPageAction
import com.faire.layout.actions.GetLayoutV3SeeMoreAction
import com.faire.layout.actions.GetLayoutV3SideCartRecommendationsAction
import com.faire.layout.actions.GetLayoutV3ThematicIdeaPageAction
import com.faire.layout.actions.GetLayoutV3TilesAction
import com.faire.layout.actions.GetLayoutV3TrendsAction
import com.faire.layout.actions.GetProductDetailPageAction
import com.faire.layout.actions.GetProductPromoMessagesAction
import com.faire.layout.actions.GetTopReorderedProductsAction
import com.faire.layout.actions.InternalLayoutServiceRpc
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.actions.insights.LayoutV3InsightsAction
import com.faire.layout.actions.logged_out.GetLayoutV3LoggedOutAction
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.actions.trends.TrendsAction
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint.GetLayoutV3BrandPageShippingDetailsAction
import com.faire.layout.cart.SideCartRecommendationsResponse
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.product_page.BrandPageSearchContextFactory
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.top_reordered.GetTopReorderedProductsRequest
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.Transactor
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Address
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.DismissSearchSuggestionResponse
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FetchBrandTilesRequest
import com.faire.proto.data.FetchBrandTilesResponse
import com.faire.proto.data.FetchLeanProductTilesRequest
import com.faire.proto.data.FetchLeanProductTilesResponse
import com.faire.proto.data.FlashSalesSearchRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.GetBulkBrandTilesRequest
import com.faire.proto.data.GetBulkBrandTilesResponse
import com.faire.proto.data.GetBulkProductTilesRequest
import com.faire.proto.data.GetBulkProductTilesResponse
import com.faire.proto.data.GetCategoryPageSDUIRefinementsRequest
import com.faire.proto.data.GetCategoryPageSDUIRefinementsResponse
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.GetFaireSourceAtcMiniShopResponse
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandViewLayoutResponse
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageRefinementsResponse
import com.faire.proto.data.GetFaireSourceShopPageViewLayoutResponse
import com.faire.proto.data.GetFindSimilarViewLayoutResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersResponse
import com.faire.proto.data.GetFlashSalesPageSDUIViewLayoutResponse
import com.faire.proto.data.GetLayoutRecommendationSectionRequest
import com.faire.proto.data.GetLayoutRecommendationSectionResponse
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsRequest
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsResponse
import com.faire.proto.data.GetLayoutV3SearchRecommendedQueriesResponse
import com.faire.proto.data.GetLayoutV3SearchSuggestionsRequest
import com.faire.proto.data.GetLayoutV3SearchSuggestionsResponse
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GetPostAtcToastResponse
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetReorderHubPageSDUIViewLayoutResponse
import com.faire.proto.data.GetReorderHubSDUIFiltersRequest
import com.faire.proto.data.GetReorderHubSDUIFiltersResponse
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSDUIFiltersRequest
import com.faire.proto.data.GetSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.GetSearchPageSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageSDUIRefinementsRequest
import com.faire.proto.data.GetSearchPageSDUIRefinementsResponse
import com.faire.proto.data.GetSearchSuggestionsEmptyPageResponse
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.GetSimilarProductsResponse
import com.faire.proto.data.GetStoreTypePageProductTilesRequest
import com.faire.proto.data.GetStoreTypePageProductTilesResponse
import com.faire.proto.data.GetTrendStatsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.proto.data.LoggedOutStoreTypePageLayoutResponse
import com.faire.proto.data.OrderItem
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.PageIdentifier.SearchMission
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutRequest.GridSize
import com.faire.proto.data.ProductPageLayoutRequest.LayoutSession
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.RankingBoost
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Tile
import com.faire.proto.data.TrendDetailsPageLayoutRequest
import com.faire.proto.data.User
import com.faire.proto.data.UserRole.ADMIN
import com.faire.proto.data.UserRole.RETAILER
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.fbf.GetFaireSourceShopPageHeaderResponse
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandUpdatesRequest
import com.faire.proto.retailer.RetailerBrandUpdatesResponse
import com.faire.retailers.RetailerEvent
import com.faire.retailers.boards.MarketListRetailerBrandEvent
import com.faire.retailers.boards.RetailerBoardEvent
import com.faire.search.settings.ProductTileGridSettingsAreConsumedValidator
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.google.inject.Injector
import com.google.inject.Provider
import com.squareup.wire.MessageSink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.web.FakeHttpCall
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import misk.web.sse.ServerSentEvent
import okhttp3.Headers
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.lang.IllegalArgumentException
import java.util.Optional
import java.util.UUID

private const val HOME_FEED_TEST_PAGE_SIZE = 10L // please update GetLayoutV3ActionHomepageComponentsTest if you change this

internal class RetailerUserTester(
    private val basicUser: BasicUser,
    originalRetailerEvent: RetailerEvent,
    private var impersonatorToken: Token<USER>?,
    private val factory: Factory,
    private val serviceAccountName: String? = null,
) : BaseUserTester() {
    override val actionScope = factory.actionScope
    override val sessionDataProvider = factory.sessionDataProvider
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val applicationInterceptorFactories: List<ApplicationInterceptor.Factory> =
        factory.applicationInterceptorFactoriesSet.toList()
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val networkInterceptorFactories: List<NetworkInterceptor.Factory> =
        listOf(factory.productTileGridSettingsAreConsumedValidatorFactory) +
            factory.testNetworkInterceptorFactories

    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    private val layoutV3BrandPageLayoutAction = wrapAuthenticated(factory.getLayoutV3BrandPageLayoutAction)
    private val layoutV3ProductPageLayoutAction = wrapAuthenticated(factory.getLayoutV3ProductPageLayoutAction)
    private val layoutV3SearchPageAction = wrapAuthenticated(factory.getLayoutV3SearchPageAction)
    private val layoutV3CartAction = wrapAuthenticated(factory.getLayoutV3CartAction)
    private val layoutV3SideCartRecommendationsAction = wrapAuthenticated(factory.getLayoutV3SideCartRecommendationsAction)
    private val layoutV3InsightsAction = wrapAuthenticated(factory.layoutV3InsightsAction)
    private val discoverPageAction = wrapAuthenticated(factory.discoverPageAction)
    private val layoutV3BrandPageCategoryNavigationAction = wrapAuthenticated(
        factory.getLayoutV3BrandPageCategoryNavigationAction,
    )
    private val layoutV3BrandPageGridAction = wrapAuthenticated(factory.getLayoutV3BrandPageGridAction)
    private val layoutV3BrandPageBannerAction = wrapAuthenticated(factory.getLayoutV3BrandPageBannerAction)
    private val layoutV3BrandPageHeaderAction = wrapAuthenticated(factory.getLayoutV3BrandPageHeaderAction)
    private val layoutV3BrandPageAboutAction = wrapAuthenticated(factory.getLayoutV3BrandPageAboutAction)
    private val layoutV3BrandPageShippingDetailsAction = wrapAuthenticated(
        factory.getLayoutV3BrandPageShippingDetailsAction,
    )
    private val layoutV3BrandPageSearchSuggestionsAction = wrapAuthenticated(
        factory.getLayoutV3BrandPageSearchSuggestionsAction,
    )
    private val layoutV3SearchSuggestionsEmptyPageAction = wrapAuthenticated(
        factory.getLayoutV3SearchSuggestionsEmptyPageAction,
    )
    private val layoutV3TilesAction = wrapAuthenticated(factory.getLayoutV3TilesAction)
    private val layoutV3HomepageAction = wrapAuthenticated(factory.getLayoutV3HomepageAction)
    private val layoutV3BrowseTabAction = wrapAuthenticated(factory.getLayoutV3BrowseTabAction)
    private val internalLayoutServiceRpc = wrapAuthenticated(factory.internalLayoutServiceRpc)
    private val layoutV3LoggedOutAction = wrapAuthenticated(factory.getLayoutV3TilesLoggedOutAction)
    private val layoutV3TrendsAction = wrapAuthenticated(factory.getLayoutV3TrendsAction)
    private val layoutV3ReorderHubAction = wrapAuthenticated(factory.getLayoutV3ReorderHubAction)
    private val layoutV3OrdersAction = wrapAuthenticated(factory.getLayoutV3OrdersAction)
    private val layoutV3FaireSourceAtcMiniShopAction = wrapAuthenticated(factory.getLayoutV3FaireSourceAtcMiniShopAction)
    private val layoutV3PostAtcToastAction = wrapAuthenticated(factory.getLayoutV3PostAtcToastAction)
    private val layoutV3FaireSourceCheckoutInterstitialAction =
        wrapAuthenticated(factory.getLayoutV3FaireSourceCheckoutInterstitialAction)
    private val layoutV3FaireSourceShopProductViewAction = wrapAuthenticated(factory.getLayoutV3FaireSourceShopProductViewAction)
    private val layoutV3FaireSourceShopBrandViewAction = wrapAuthenticated(factory.getLayoutV3FaireSourceShopBrandViewAction)
    private val layoutV3FaireSourceShopPageHeaderAction = wrapAuthenticated(factory.getLayoutV3FaireSourceShopPageHeaderAction)
    private val layoutV3FindSimilarAction = wrapAuthenticated(factory.getLayoutV3FindSimilarAction)
    private val layoutV3FlashSalesAction = wrapAuthenticated(factory.getLayoutV3FlashSalesAction)
    private val layoutV3RecommendationsSectionAction = wrapAuthenticated(factory.getLayoutV3RecommendationsSectionAction)
    private val layoutV3RecommendationsLandingPageAction =
        wrapAuthenticated(factory.getLayoutV3RecommendationsLandingPageAction)
    private val layoutV3SeeMoreAction = wrapAuthenticated(factory.getLayoutV3SeeMoreAction)
    private val layoutV3ThematicIdeaPageAction = wrapAuthenticated(factory.getLayoutV3ThematicIdeaPageAction)
    private val productDetailPageAction = wrapAuthenticated(factory.getProductDetailPageAction)
    private val productPromoMessagesAction = wrapAuthenticated(factory.getProductPromoMessagesAction)
    private val topReorderedProductsAction = wrapAuthenticated(factory.getTopReorderedProductsAction)
    private val batchFetchRetailerAssistantProductsAndBrandsAction =
        wrapAuthenticated(factory.batchFetchRetailerAssistantProductsAndBrandsAction)

    private val trendsAction = wrapAuthenticated(factory.trendsAction)

    private val layoutBrowseAndCategoryPageAction = factory.layoutBrowseAndCategoryPageAction

    private val boardVersions = mutableMapOf<Token<RETAILER_BOARD>, Long>()
    private val mostRecentRetailerEvent = originalRetailerEvent

    val token: Token<RETAILER> = originalRetailerEvent.token

    override fun setSessionData(): SessionData {
        return factory.sessionDataProvider.set(
            basicUser,
            impersonatorToken = impersonatorToken,
            serviceAccountName = serviceAccountName,
        )
    }

    @Suppress("DEPRECATION")
    fun getSDUIFilteredComponents(
        pathIdentity: String,
        pageNumber: Long,
        pageSize: Long,
        filterKeys: List<String> = listOf(),
        returnDebugInfo: Boolean = false,
    ): GetSDUIFilteredComponentsResponse {
        return inSession {
            layoutBrowseAndCategoryPageAction.apiFetchSDUIFilteredComponents(
                GetSDUIFilteredComponentsRequest(
                    pageIdentifier = PageIdentifier(categoryPage = PageIdentifier.CategoryPageIdentifier(pathIdentity)),
                    paginationData = RequestPaginationData(
                        pageNumber = pageNumber,
                        pageSize = pageSize,
                    ),
                    filterKeys = filterKeys,
                    returnDebugInfo = returnDebugInfo,
                ),
            )
        }
    }

    @Suppress("DEPRECATION")
    fun getSDUIFilters(
        pathIdentity: String,
        filterKeys: List<String>,
    ): GetSDUIFiltersResponse {
        return inSession {
            layoutBrowseAndCategoryPageAction.apiGetSDUIFilters(
                GetSDUIFiltersRequest(
                    pageIdentifier = PageIdentifier(categoryPage = PageIdentifier.CategoryPageIdentifier(pathIdentity)),
                    filterKeys = filterKeys,
                ),
            )
        }
    }

    fun getCategoryPageLayout(
        request: CategoryPageLayoutRequest,
    ): CategoryPageLayoutResponse {
        return inSession {
            layoutBrowseAndCategoryPageAction.categoryPage(request)
        }
    }

    fun fetchBrowsePageViewLayout(
        navigationPath: String,
        filterKeys: List<String> = listOf(),
    ): ViewLayout {
        return layoutBrowseAndCategoryPageAction.browsePage(
            navigationPath = navigationPath,
            filterKeys = filterKeys,
        )
    }

    fun fetchBrowsePageViewLayoutByPlacement(
        placement: ViewLayoutPlacement,
        navigationPath: String,
        filterKeys: List<String> = listOf(),
    ): ViewLayout {
        return layoutBrowseAndCategoryPageAction.browsePageByPlacement(
            navigationPath = navigationPath,
            placement = placement,
            filterKeys = filterKeys,
            version = null,
        )
    }

    @Suppress("DEPRECATION")
    fun getSearchPageSDUIFilteredComponents(
        query: String?,
        pageNumber: Long,
        filterKeys: List<String> = listOf(),
        containerName: String? = null,
        doQuerySpellCheck: Boolean = true,
        referrerType: SearchRequestReferrerType = SearchRequestReferrerType.NONE,
        inputType: SearchInputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
        returnRetrievalAndRankingDebugInfo: Boolean = false,
        enableBrandOffFaireQueryRewrite: Boolean = false,
        imageId: String? = null,
        resultType: SearchPageResultType? = null,
        missionToken: String? = null,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        val pageIdentifier = when {
            query != null -> PageIdentifier(searchQuery = PageIdentifier.SearchQuery(query))
            missionToken != null -> PageIdentifier(searchMission = SearchMission(missionToken))
            else -> throw IllegalArgumentException("Either mission token or query must be passed")
        }
        return layoutV3SearchPageAction.apiFetchSearchPageSDUIFilteredComponents(
            GetSearchPageSDUIFilteredComponentsRequest(
                pageIdentifier = pageIdentifier,
                paginationData = RequestPaginationData(
                    pageNumber = pageNumber,
                ),
                filterKeys = filterKeys,
                containerName = containerName,
                doQuerySpellCheck = doQuerySpellCheck,
                referrerType = referrerType,
                inputType = inputType,
                returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
                enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                imageId = imageId,
                resultType = resultType,
            ),
        )
    }

    fun getSearchPageSDUIFilters(
        query: String? = null,
        filterKeys: List<String> = listOf(),
        doQuerySpellCheck: Boolean = true,
        enableBrandOffFaireQueryRewrite: Boolean = false,
        resultType: SearchPageResultType? = null,
        missionToken: String? = null,
    ): GetSearchPageSDUIFiltersResponse {
        return layoutV3SearchPageAction.apiGetSearchPageSDUIFilters(
            GetSearchPageSDUIFiltersRequest(
                query = query,
                missionToken = missionToken,
                filterKeys = filterKeys,
                doQuerySpellCheck = doQuerySpellCheck,
                enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                resultType = resultType,
            ),
        )
    }

    fun getSearchPageSDUIStream(
        query: String?,
        pageNumber: Long,
        filterKeys: List<String> = listOf(),
        doQuerySpellCheck: Boolean = true,
        enableBrandOffFaireQueryRewrite: Boolean = false,
        skipRefinements: Boolean? = null,
        missionToken: String? = null,
    ): List<ServerSentEvent> {
        val received = mutableListOf<ServerSentEvent>()
        val sink = object : MessageSink<ServerSentEvent> {
            override fun write(message: ServerSentEvent) { received.add(message) }
            override fun close() {}
            override fun cancel() {}
        }
        layoutV3SearchPageAction.apiFetchSearchPageSDUIStream(
            request = GetSearchPageSDUIFilteredComponentsRequest(
                pageIdentifier = PageIdentifier(
                    searchQuery = query?.let { PageIdentifier.SearchQuery(it) },
                    searchMission = missionToken?.let { SearchMission(it) },
                ),
                paginationData = RequestPaginationData(pageNumber = pageNumber),
                filterKeys = filterKeys,
                doQuerySpellCheck = doQuerySpellCheck,
                enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                skipRefinements = skipRefinements,
            ),
            sink = sink,
        )
        return received
    }

    fun getSearchPageSDUIRefinements(
        query: String? = null,
        filterKeys: List<String> = listOf(),
        doQuerySpellCheck: Boolean = true,
        enableBrandOffFaireQueryRewrite: Boolean = false,
        resultType: SearchPageResultType? = null,
        missionToken: String? = null,
    ): GetSearchPageSDUIRefinementsResponse {
        return layoutV3SearchPageAction.apiGetSearchPageSDUIRefinements(
            GetSearchPageSDUIRefinementsRequest(
                query = query,
                missionToken = missionToken,
                filterKeys = filterKeys,
                doQuerySpellCheck = doQuerySpellCheck,
                enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                resultType = resultType,
            ),
        )
    }

    fun getCategoryPageSDUIRefinements(
        navigationPath: String,
        filterKeys: List<String> = listOf(),
    ): GetCategoryPageSDUIRefinementsResponse {
        return inSession {
            layoutBrowseAndCategoryPageAction.apiGetCategoryPageSDUIRefinements(
                GetCategoryPageSDUIRefinementsRequest(
                    navigationPath = navigationPath,
                    filterKeys = filterKeys,
                ),
            )
        }
    }

    fun getSearchPageSDUIViewLayout(
        viewLayoutPlacement: ViewLayoutPlacement,
        query: String = "query",
        missionToken: String? = null,
    ): ViewLayout {
        return layoutV3SearchPageAction.apiGetSearchPageSDUIViewLayout(
            placement = viewLayoutPlacement,
            query = query,
            missionToken = missionToken,
        )
    }

    fun getDiscoverPage(
        request: DiscoverPageLayoutRequest,
    ): DiscoverPageLayoutResponse {
        return discoverPageAction.apiGetDiscoverPageLayout(request)
    }

    fun getDiscoverPageSDUI(
        query: String? = null,
        featuredProductToken: String? = null,
        filterKeys: List<String> = listOf(),
        layoutElementsDataLimit: Int? = null,
        brandToken: String? = null,
    ): ViewLayout {
        return discoverPageAction.apiGetDiscoverPageSDUI(
            query = query,
            featuredProductToken = featuredProductToken,
            filterKeys = filterKeys,
            layoutElementsDataLimit = layoutElementsDataLimit,
            brandToken = brandToken,
        )
    }

    fun getDiscoverPageFilteredSections(
        request: DiscoverPageFilteredSectionsRequest,
    ): DiscoverPageFilteredSectionsResponse {
        return discoverPageAction.apiGetDiscoverPageFilteredSections(request)
    }

    fun getHomepagePaginatedComponents(
        pageNumber: Long?,
        pageSize: Long = HOME_FEED_TEST_PAGE_SIZE,
    ): GetSDUIFilteredComponentsResponse {
        val request = GetSDUIFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
            ),
        )
        return layoutV3HomepageAction.apiFetchHomepageSDUIComponents(
            request = request,
        )
    }

    fun getHomepagePaginatedComponentsWithDebugInfo(
        pageNumber: Long?,
    ): GetSDUIFilteredComponentsResponse {
        val request = GetSDUIFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = pageNumber,
                pageSize = HOME_FEED_TEST_PAGE_SIZE,
            ),
            returnDebugInfo = true,
        )
        return layoutV3HomepageAction.apiFetchHomepageSDUIComponents(
            request = request,
        )
    }

    fun getHomepageSDUIViewLayout(returnDebugInfo: Boolean? = null): ViewLayout {
        return layoutV3HomepageAction.apiGetHomepageSDUI(version = null, returnDebugInfo = returnDebugInfo)
    }

    /**
     * [appOs], when non-null, mirrors [com.faire.layout.actions.GetLayoutV3Action.GetBrowseTabSDUI]
     * delegating with the RPC caller's explicit App-OS override, rather than the direct `@Get`
     * webaction's no-override overload.
     */
    fun getBrowseTabSDUIViewLayout(appOs: String? = null): ViewLayout {
        return layoutV3BrowseTabAction.apiGetBrowseTabSDUI(appOsOverride = appOs)
    }

    fun addProductsToBoard(productTokens: Set<Token<PRODUCT>>, boardToken: Token<RETAILER_BOARD>) {
        factory.eventBus.simulatePublish(
            RetailerBoardEvent(
                version = boardVersions.increment(boardToken),
                retailerToken = token,
                token = boardToken,
                productTokens = productTokens,
                deleted = false,
            ),
        )
    }

    fun addBrandsToMarketList(
        brandTokens: Set<Token<BRAND>>,
        eventType: PromotionalEventType,
    ) {
        for (brandToken in brandTokens) {
            factory.eventBus.simulatePublish(
                MarketListRetailerBrandEvent(
                    version = 1L,
                    retailerToken = token,
                    brandToken = brandToken,
                    eventType = eventType,
                    deleted = false,
                ),
            )
        }
    }

    fun getRetailer(): LayoutRetailer {
        return factory.transactor.callReplicaReadOnly { session ->
            factory.wireAdapter.toWire(RetailerQueries.findByToken(session, token))
        }
    }

    fun orderProduct(productToken: Token<PRODUCT>, brandToken: Token<BRAND>, state: OrderItem.State = OrderItem.State.DELIVERED) {
        factory.eventBus.simulatePublish(
            OrderItemEvent(
                token = Token.generate(),
                type = OrderItem.Type.PRODUCT,
                retailerToken = token,
                productToken = productToken,
                productOptionToken = Token.generate(),
                brandToken = brandToken,
                quantity = 5,
                state = state,
                version = 0L,
                createdAt = factory.clock.currentDateTime(),
                updatedAt = factory.clock.currentDateTime(),
                brandPriceMinor = 14L,
                brandCurrency = "USD",
                brandOrderToken = Token.generate(),
                productCollectionToken = null,
            ),
        )
    }

    fun fetchProductTiles(
        productTokens: Set<Token<PRODUCT>>,
    ): FetchLeanProductTilesResponse {
        val request = FetchLeanProductTilesRequest(
            productTokens = productTokens.map { it.id },
        )
        return internalLayoutServiceRpc.InternalFetchLeanProductTiles(request = request)
    }

    fun fetchBrandTiles(
        brandTokens: Set<Token<BRAND>>,
        brandSurfaceContainer: BrandSurfaceContainer? = null,
        brandContainerVariant: BrandContainerVariant? = null,
    ): FetchBrandTilesResponse {
        val request = FetchBrandTilesRequest(
            brandTokens = brandTokens.map { it.id },
            brandContainerDefinition = if (brandSurfaceContainer != null || brandContainerVariant != null) {
                BrandContainerDefinition(
                    brandSurfaceContainer = brandSurfaceContainer,
                    brandContainerVariant = brandContainerVariant,
                )
            } else {
                null
            },
        )
        return internalLayoutServiceRpc.InternalFetchBrandTiles(request = request)
    }

    fun getBulkProductTiles(
        productTokens: Set<Token<PRODUCT>>,
        renderableProductTileVariant: Tile.ProductTileVariant? = null,
    ): GetBulkProductTilesResponse {
        val request = GetBulkProductTilesRequest(
            productTokens = productTokens.map { it.id },
            renderableProductTileVariant = renderableProductTileVariant,
        )
        return layoutV3TilesAction.getLayoutV3BulkProductTiles(request = request)
    }

    fun getBulkBrandTiles(
        brandTokens: Set<Token<BRAND>>,
        brandSurfaceContainer: BrandSurfaceContainer? = null,
        brandContainerVariant: BrandContainerVariant? = null,
    ): GetBulkBrandTilesResponse {
        val request = GetBulkBrandTilesRequest(
            brandTokens = brandTokens.map { it.id },
            brandContainerDefinition = if (brandSurfaceContainer != null || brandContainerVariant != null) {
                BrandContainerDefinition(
                    brandSurfaceContainer = brandSurfaceContainer,
                    brandContainerVariant = brandContainerVariant,
                )
            } else {
                null
            },
        )
        return layoutV3TilesAction.getLayoutV3BulkBrandTiles(request = request)
    }

    fun apiLoggedOutFetchSearchPageProductTiles(
        request: GetSearchPageProductTilesRequest,
    ): GetSearchPageProductTilesResponse {
        return layoutV3LoggedOutAction.apiLoggedOutFetchSearchPageProductTiles(request)
    }

    fun apiLoggedOutFetchStoreTypePageProductTiles(
        request: GetStoreTypePageProductTilesRequest,
    ): GetStoreTypePageProductTilesResponse {
        return layoutV3LoggedOutAction.apiLoggedOutFetchStoreTypePageProductTiles(request)
    }

    fun apiGetLoggedOutRelatedSearchContent(
        request: GetLoggedOutRelatedSearchContentRequest,
    ): GetLoggedOutRelatedSearchContentResponse {
        return layoutV3LoggedOutAction.apiGetLoggedOutRelatedSearchContent(request)
    }

    fun apiLoggedOutStoreTypePage(
        request: LoggedOutStoreTypePageLayoutRequest,
    ): LoggedOutStoreTypePageLayoutResponse {
        return layoutV3LoggedOutAction.apiLoggedOutStoreTypePage(request)
    }

    fun getBrandPage(
        brandToken: Token<BRAND>?,
        minimumSimilarBrands: Int? = null,
        layoutElementsDataLimit: Int? = null,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn? = null,
    ): BrandPageLayoutResponse {
        return getBrandPage(
            BrandPageLayoutRequest(
                brandToken = brandToken?.id,
                minimumSimilarBrands = minimumSimilarBrands,
                layoutElementsDataLimit = layoutElementsDataLimit,
                carouselsToReturn = carouselsToReturn,
            ),
        )
    }

    fun getBrandPage(request: BrandPageLayoutRequest): BrandPageLayoutResponse {
        return layoutV3BrandPageLayoutAction.apiBrandPageLayout(request)
    }

    fun getBrandPageSDUIComponents(
        brandToken: Token<BRAND>?,
        minimumSimilarBrands: Int? = null,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn? = null,
    ): ViewLayout {
        return getBrandPageSDUIComponents(
            brandTokenString = brandToken?.id,
            minimumSimilarBrands = minimumSimilarBrands,
            carouselsToReturn = carouselsToReturn,
        )
    }

    fun getBrandPageSDUIComponents(
        brandTokenString: String?,
        minimumSimilarBrands: Int? = null,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn? = null,
    ): ViewLayout {
        return layoutV3BrandPageLayoutAction.apiBrandPageSDUI(
            brandTokenString = brandTokenString,
            minimumSimilarBrands = minimumSimilarBrands,
            carouselsToReturn = carouselsToReturn,
        )
    }

    fun getBrandPageGridSDUI(
        brandToken: Token<BRAND>?,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface? = null,
    ): ViewLayout {
        return layoutV3BrandPageGridAction.brandPageGrid(brandToken = brandToken, surface = surface)
    }

    fun getBrandPageBanner(
        brandTokenString: String,
        surface: BrandViewBannerResponse.Surface? = null,
    ): BrandViewBannerResponse {
        return layoutV3BrandPageBannerAction.apiGetBrandPageBanner(brandToken = brandTokenString, surface = surface)
    }

    fun getBrandPageFilteredComponents(
        brandToken: Token<BRAND>?,
        pageNumber: Long?,
        pageSize: Long? = null,
        filterKeys: List<String> = listOf(),
        query: String? = null,
        rankingBoost: RankingBoost? = null,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        return layoutV3BrandPageGridAction.apiFetchBrandPageSDUIFilteredComponents(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = brandToken?.id,
                query = query,
                filterKeys = filterKeys,
                paginationData = pageNumber?.let {
                    RequestPaginationData(pageNumber = it, pageSize = pageSize)
                },
                rankingBoost = rankingBoost,
            ),
        )
    }

    fun getBrandPageRefinements(
        brandToken: Token<BRAND>?,
        query: String? = null,
        filterKeys: List<String> = listOf(),
    ): GetBrandPageSDUIRefinementsResponse {
        return layoutV3BrandPageGridAction.apiGetBrandPageSDUIRefinements(
            GetBrandPageSDUIRefinementsRequest(
                brandToken = brandToken?.id,
                query = query,
                filterKeys = filterKeys,
            ),
        )
    }

    fun getCartDetails(brandToken: Token<BRAND>): ViewLayout {
        return layoutV3CartAction.apiCartDetailsSDUI(brandToken = brandToken)
    }

    fun getCartList(): ViewLayout {
        return layoutV3CartAction.apiCartListSDUI()
    }

    fun getBrandUpdates(
        request: RetailerBrandUpdatesRequest,
        sortBy: BrandUpdatesSortBy,
    ): RetailerBrandUpdatesResponse {
        return layoutV3InsightsAction.getBrandUpdates(request, sortBy)
    }

    fun getSideCartRecommendations(
        brandToken: Token<BRAND>,
        productSurfaceContainer: ProductSurfaceContainer? = null,
        productContainerVariant: ProductContainerVariant? = null,
    ): SideCartRecommendationsResponse {
        return layoutV3SideCartRecommendationsAction.apiSideCartRecommendations(
            brandToken = brandToken,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )
    }

    fun getProductPage(
        productToken: Token<PRODUCT>?,
        gridSize: GridSize? = null,
        layoutElementsDataLimit: Int? = null,
        layoutSession: LayoutSession? = null,
        parentImpressionId: String? = null,
    ): ProductPageLayoutResponse {
        return layoutV3ProductPageLayoutAction.apiProductPageLayout(
            ProductPageLayoutRequest(
                productToken = productToken?.id,
                gridSize = gridSize,
                layoutElementsDataLimit = layoutElementsDataLimit,
                layoutSession = layoutSession,
                parentImpressionId = parentImpressionId,
            ),
        )
    }

    fun getProductPageSDUIComponents(
        productToken: Token<PRODUCT>?,
        referringProductBasedCollectionToken: Token<TokenType.PRODUCT_BASED_COLLECTION>? = null,
        gridSize: GridSize = GridSize.MOBILE,
        layoutElementsDataLimit: Int? = null,
        parentImpressionId: String? = null,
        brandPageSearchContext: BrandPageSearchContext? = null,
    ): ViewLayout {
        return layoutV3ProductPageLayoutAction.apiProductPageSDUI(
            productToken = productToken?.id,
            gridSize = gridSize,
            layoutElementsDataLimit = layoutElementsDataLimit,
            sduiVersion = null,
            referringProductBasedCollectionToken = referringProductBasedCollectionToken,
            parentImpressionId = parentImpressionId,
            brandSearchQuery = brandPageSearchContext?.query,
            brandSearchFilters = brandPageSearchContext?.filterKeys,
            brandSearchOrigin = BrandPageSearchContextFactory.originParamValue(brandPageSearchContext?.origin),
        )
    }

    fun getProductPageMoreFromBrand(
        productToken: Token<PRODUCT>?,
        maxResults: Int? = null,
        productCollectionToken: Token<TokenType.PRODUCT_BASED_COLLECTION>? = null,
    ): ProductPageMoreFromBrandWithLeanResponse {
        return layoutV3ProductPageLayoutAction.apiProductPageMoreFromBrand(
            productToken = productToken,
            maxResults = maxResults,
            productCollectionToken = productCollectionToken,
        )
    }

    fun getSearchSuggestionsEmptyPage(
        retailerToken: Token<RETAILER>,
    ): GetSearchSuggestionsEmptyPageResponse {
        return layoutV3SearchSuggestionsEmptyPageAction.apiGetLayoutV3SearchSuggestionsEmptyPage(
            retailerToken.id,
        )
    }

    fun dismissSearchSuggestions(request: DismissSearchSuggestionRequest): DismissSearchSuggestionResponse {
        return layoutV3SearchSuggestionsEmptyPageAction.apiDismissLayoutV3SearchSuggestions(request)
    }

    fun dismissSearchSuggestionsItem(
        request: DismissSearchSuggestionRequest,
    ): DismissSearchSuggestionResponse {
        return layoutV3SearchSuggestionsEmptyPageAction.apiDismissLayoutV3SearchSuggestionsItem(request)
    }

    fun getSearchSuggestions(
        query: String,
    ): GetLayoutV3SearchSuggestionsResponse {
        return layoutV3SearchSuggestionsEmptyPageAction.apiGetLayoutV3SearchSuggestions(
            GetLayoutV3SearchSuggestionsRequest(query = query),
        )
    }

    fun getSearchRecommendedQueries(): GetLayoutV3SearchRecommendedQueriesResponse {
        return layoutV3SearchSuggestionsEmptyPageAction.apiGetLayoutV3SearchRecommendedQueries()
    }

    fun getLayoutRecommendationsSection(
        request: GetLayoutRecommendationSectionRequest = GetLayoutRecommendationSectionRequest(),
    ): GetLayoutRecommendationSectionResponse {
        return layoutV3RecommendationsSectionAction.getLayoutRecommendationsSection(request)
    }

    fun getRecommendationsLandingPage(type: String, seedToken: String? = null): ViewLayout {
        return layoutV3RecommendationsLandingPageAction.getRecommendationsLandingPage(type = type, seedToken = seedToken)
    }

    fun getBrandPageCategoryNavigation(
        brandToken: Token<BRAND>,
        clientSize: ClientSize?,
        selectedCategoryKey: String? = null,
        query: String? = null,
    ): GetBrandCategoryNavigationResponse {
        return layoutV3BrandPageCategoryNavigationAction.getCategoryNavigation(
            brandToken = brandToken,
            clientSize = clientSize,
            selectedCategoryKey = selectedCategoryKey,
            query = query,
        )
    }

    fun getBrandPageHeader(brandToken: Token<BRAND>): BrandViewHeaderResponse {
        return layoutV3BrandPageHeaderAction.apiGetBrandPageHeader(brandToken)
    }

    fun getBrandPageAbout(brandToken: Token<BRAND>): BrandViewAboutResponse {
        return layoutV3BrandPageAboutAction.apiGetBrandPageAbout(brandToken)
    }

    fun getBrandPageShippingDetails(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): GetShippingDetailsForAddressResponse {
        return layoutV3BrandPageShippingDetailsAction.apiGetBrandPageShippingDetails(brandToken, addressToken)
    }

    fun getBrandPageSearchSuggestions(
        brandToken: Token<BRAND>,
        query: String? = null,
    ): GetLayoutV3BrandPageSearchSuggestionsResponse {
        return layoutV3BrandPageSearchSuggestionsAction.apiGetLayoutV3BrandPageSearchSuggestions(
            GetLayoutV3BrandPageSearchSuggestionsRequest(
                brandToken = brandToken.id,
                query = query,
            ),
        )
    }

    fun getTrendsPageLayout(trendToken: Token<TREND>): ViewLayout {
        return layoutV3TrendsAction.apiTrendDetailsPageLayout(TrendDetailsPageLayoutRequest(trendToken = trendToken.id))
    }

    fun getTrendsPageLayout(trendTokenString: String?): ViewLayout {
        return layoutV3TrendsAction.apiTrendDetailsPageLayout(TrendDetailsPageLayoutRequest(trendToken = trendTokenString))
    }

    fun getTrendStats(trendToken: Token<TREND>): GetTrendStatsResponse {
        return trendsAction.getTrend(trendToken)
    }

    fun getReorderHubViewLayout(): GetReorderHubPageSDUIViewLayoutResponse {
        return layoutV3ReorderHubAction.getReorderHubViewLayout()
    }

    fun getOrdersViewLayout(): ViewLayout {
        return layoutV3OrdersAction.getOrdersViewLayout()
    }

    fun getReorderHubFilteredComponents(
        request: GetReorderHubPageSDUIFilteredComponentsRequest,
    ): GetReorderHubPageSDUIFilteredComponentsResponse {
        return layoutV3ReorderHubAction.getReorderHubFilteredComponents(request)
    }

    fun getReorderHubFilters(
        request: GetReorderHubSDUIFiltersRequest,
    ): GetReorderHubSDUIFiltersResponse {
        return layoutV3ReorderHubAction.getReorderHubFilterSections(request)
    }

    fun getFaireSourceAtcMiniShop(
        cartToken: Token<CART>,
        productTokens: List<Token<PRODUCT>>,
    ): GetFaireSourceAtcMiniShopResponse {
        val request = GetFaireSourceAtcMiniShopRequest(
            cartToken = cartToken.id,
            productTokens = productTokens.map { it.id },
        )
        return layoutV3FaireSourceAtcMiniShopAction.getFaireSourceAtcMiniShop(request)
    }

    fun getPostAtcToast(
        brandToken: Token<BRAND>,
        addedProductTokens: List<Token<PRODUCT>> = listOf(),
        isFaireSourceMinimumReached: Boolean? = null,
    ): GetPostAtcToastResponse {
        return layoutV3PostAtcToastAction.getPostAtcToast(
            GetPostAtcToastRequest(
                brandToken = brandToken.id,
                productTokens = addedProductTokens.map { it.id },
                isFaireSourceMinimumReached = isFaireSourceMinimumReached,
            ),
        )
    }

    fun getFaireSourceCheckoutInterstitial(
        checkoutBrandToken: Token<BRAND>? = null,
    ): GetFaireSourceCheckoutInterstitialResponse {
        return layoutV3FaireSourceCheckoutInterstitialAction.getFaireSourceCheckoutInterstitial(
            checkoutBrandToken = checkoutBrandToken,
        )
    }

    fun getFaireSourceShopBrandViewLayout(): GetFaireSourceShopPageBrandViewLayoutResponse {
        return layoutV3FaireSourceShopBrandViewAction.getFaireSourceShopBrandViewLayout()
    }

    fun getFaireSourceShopPageHeader(refreshInsiderMembership: Boolean? = null): GetFaireSourceShopPageHeaderResponse {
        return layoutV3FaireSourceShopPageHeaderAction.getFaireSourceShopPageHeader(refreshInsiderMembership)
    }

    fun getFaireSourceShopBrandFilteredComponents(
        request: GetFaireSourceShopPageBrandFilteredComponentsRequest,
    ): GetFaireSourceShopPageBrandFilteredComponentsResponse {
        return layoutV3FaireSourceShopBrandViewAction.getFaireSourceShopBrandFilteredComponents(request)
    }

    fun getFaireSourceShopBrandFilters(
        request: GetFaireSourceShopPageBrandFiltersRequest,
    ): GetFaireSourceShopPageBrandFiltersResponse {
        return layoutV3FaireSourceShopBrandViewAction.getFaireSourceShopBrandFilters(request)
    }

    fun getFaireSourceShopBrandRefinements(
        request: GetFaireSourceShopPageBrandRefinementsRequest,
    ): GetFaireSourceShopPageBrandRefinementsResponse {
        return layoutV3FaireSourceShopBrandViewAction.getFaireSourceShopBrandRefinements(request)
    }

    fun getFaireSourceShopProductViewLayout(
        displayPageType: DisplayPageType? = null,
    ): GetFaireSourceShopPageViewLayoutResponse {
        return layoutV3FaireSourceShopProductViewAction.getFaireSourceShopViewLayout(displayPageType)
    }

    fun getFaireSourceShopProductFilteredComponents(
        request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): GetFaireSourceShopPageFilteredComponentsResponse {
        return layoutV3FaireSourceShopProductViewAction.getFaireSourceShopFilteredComponents(request)
    }

    fun getFaireSourceShopProductFilters(
        request: GetFaireSourceShopPageFiltersRequest,
    ): GetFaireSourceShopPageFiltersResponse {
        return layoutV3FaireSourceShopProductViewAction.getFaireSourceShopFilters(request)
    }

    fun getFaireSourceShopProductRefinements(
        request: GetFaireSourceShopPageRefinementsRequest,
    ): GetFaireSourceShopPageRefinementsResponse {
        return layoutV3FaireSourceShopProductViewAction.getFaireSourceShopRefinements(request)
    }

    fun getFindSimilarProducts(
        request: GetSimilarProductsRequest,
    ): GetSimilarProductsResponse {
        return layoutV3FindSimilarAction.apiFetchSDUISimilarProducts(request)
    }

    fun getFlashSalesViewLayout(
        query: String? = null,
        source: FlashSalesSearchRequest.FlashSalesSearchSource? = null,
    ): GetFlashSalesPageSDUIViewLayoutResponse {
        return layoutV3FlashSalesAction.getFlashSalesViewLayout(query = query, source = source)
    }

    fun getFlashSalesFilteredComponents(
        request: GetFlashSalesPageSDUIFilteredComponentsRequest,
    ): GetFlashSalesPageSDUIFilteredComponentsResponse {
        return layoutV3FlashSalesAction.getFlashSalesFilteredComponents(request)
    }

    fun getFlashSalesFilters(
        request: GetFlashSalesPageSDUIFiltersRequest,
    ): GetFlashSalesPageSDUIFiltersResponse {
        return layoutV3FlashSalesAction.getFlashSalesFilterSections(request)
    }

    fun getSeeMoreViewLayout(seeMoreType: String): ViewLayout {
        return layoutV3SeeMoreAction.apiGetSeeMoreSDUI(seeMoreType = seeMoreType)
    }

    fun getThematicIdeaPageViewLayout(ideaToken: String? = null): ViewLayout {
        return layoutV3ThematicIdeaPageAction.apiThematicIdeaPageSDUI(ideaToken = ideaToken)
    }

    fun getProductDetailPage(productToken: Token<PRODUCT>): ProductPageResponse {
        return productDetailPageAction.apiGetProduct(productToken = productToken)
    }

    fun getProductPromoMessages(productToken: Token<PRODUCT>): ProductPromoMessagesResponse {
        return productPromoMessagesAction.apiGetProductPromoMessages(productToken = productToken)
    }

    fun getTopReorderedProducts(request: GetTopReorderedProductsRequest): GetTopReorderedProductsResponse {
        return topReorderedProductsAction.getTopReorderedProducts(request = request)
    }

    fun batchFetchRetailerAssistantProductsAndBrands(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        return batchFetchRetailerAssistantProductsAndBrandsAction.batchFetchRetailerAssistantProductsAndBrands(
            request = request,
        )
    }

    fun getFindSimilarViewLayout(
        parentProductToken: String? = null,
    ): GetFindSimilarViewLayoutResponse {
        return layoutV3FindSimilarAction.getFindSimilarViewLayout(parentProductToken)
    }

    fun <T> inSession(
        isEmployeeImpersonating: Boolean = false,
        block: () -> T,
    ): T {
        return try {
            val sessionData = if (isEmployeeImpersonating) {
                factory.sessionDataProvider.set(
                    basicUser,
                    isEmployeeImpersonating = true,
                )
            } else {
                setSessionData()
            }
            actionScope.create(
                mapOf(
                    keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                    seedMapEntry(Optional.empty<Action>()),
                    seedMapEntry(Optional.of(sessionData)),
                ).filterNotNullValues() + localeKey?.seedMap().orEmpty() + requestInformationProvider.get()
                    .toSeedData(),
            ).inScope {
                block()
            }
        } finally {
            sessionDataProvider.remove()
        }
    }

    internal fun getBasicUser(): BasicUser {
        return this.basicUser
    }

    @OpenForTesting
    @Singleton
    internal class Factory @Inject constructor(
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val clock: Clock,
        internal val actionScope: ActionScope,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val testSetupHelper: TestSetupHelper,
        internal val eventBus: TestEventBus,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val getLayoutV3BrandPageLayoutAction: GetLayoutV3BrandPageLayoutAction,
        internal val getLayoutV3ProductPageLayoutAction: GetLayoutV3ProductPageLayoutAction,
        internal val getLayoutV3SearchPageAction: GetLayoutV3SearchPageAction,
        internal val getLayoutV3CartAction: GetLayoutV3CartAction,
        internal val getLayoutV3SideCartRecommendationsAction: GetLayoutV3SideCartRecommendationsAction,
        internal val layoutV3InsightsAction: LayoutV3InsightsAction,
        internal val discoverPageAction: DiscoverPageAction,
        internal val getLayoutV3BrandPageCategoryNavigationAction: GetLayoutV3BrandPageCategoryNavigationAction,
        internal val getLayoutV3BrandPageGridAction: GetLayoutV3BrandPageGridAction,
        internal val getLayoutV3BrandPageBannerAction: GetLayoutV3BrandPageBannerAction,
        internal val getLayoutV3BrandPageHeaderAction: GetLayoutV3BrandPageHeaderAction,
        internal val getLayoutV3BrandPageAboutAction: GetLayoutV3BrandPageAboutAction,
        internal val getLayoutV3BrandPageShippingDetailsAction: GetLayoutV3BrandPageShippingDetailsAction,
        internal val getLayoutV3BrandPageSearchSuggestionsAction: GetLayoutV3BrandPageSearchSuggestionsAction,
        internal val getLayoutV3SearchSuggestionsEmptyPageAction: GetLayoutV3SearchSuggestionsEmptyPageAction,
        internal val getLayoutV3TilesAction: GetLayoutV3TilesAction,
        internal val internalLayoutServiceRpc: InternalLayoutServiceRpc,
        internal val transactor: Transactor,
        internal val wireAdapter: WireAdapter,
        internal val settings: Settings,
        internal val getLayoutV3HomepageAction: GetLayoutV3HomepageAction,
        internal val getLayoutV3BrowseTabAction: GetLayoutV3BrowseTabAction,
        internal val getLayoutV3TilesLoggedOutAction: GetLayoutV3LoggedOutAction,
        internal val getLayoutV3TrendsAction: GetLayoutV3TrendsAction,
        internal val getLayoutV3ReorderHubAction: GetLayoutV3ReorderHubAction,
        internal val getLayoutV3OrdersAction: GetLayoutV3OrdersAction,
        internal val getLayoutV3FaireSourceAtcMiniShopAction: GetLayoutV3FaireSourceAtcMiniShopAction,
        internal val getLayoutV3PostAtcToastAction: GetLayoutV3PostAtcToastAction,
        internal val getLayoutV3FaireSourceCheckoutInterstitialAction: GetLayoutV3FaireSourceCheckoutInterstitialAction,
        internal val getLayoutV3FaireSourceShopProductViewAction: GetLayoutV3FaireSourceShopProductViewAction,
        internal val getLayoutV3FaireSourceShopBrandViewAction: GetLayoutV3FaireSourceShopBrandViewAction,
        internal val getLayoutV3FaireSourceShopPageHeaderAction: GetLayoutV3FaireSourceShopPageHeaderAction,
        internal val getLayoutV3FindSimilarAction: GetLayoutV3FindSimilarAction,
        internal val getLayoutV3FlashSalesAction: GetLayoutV3FlashSalesAction,
        internal val getLayoutV3RecommendationsSectionAction: GetLayoutV3RecommendationsSectionAction,
        internal val getLayoutV3RecommendationsLandingPageAction: GetLayoutV3RecommendationsLandingPageAction,
        internal val getLayoutV3SeeMoreAction: GetLayoutV3SeeMoreAction,
        internal val getLayoutV3ThematicIdeaPageAction: GetLayoutV3ThematicIdeaPageAction,
        internal val getProductDetailPageAction: GetProductDetailPageAction,
        internal val getProductPromoMessagesAction: GetProductPromoMessagesAction,
        internal val getTopReorderedProductsAction: GetTopReorderedProductsAction,
        internal val batchFetchRetailerAssistantProductsAndBrandsAction:
        BatchFetchRetailerAssistantProductsAndBrandsAction,
        internal val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
        internal val trendsAction: TrendsAction,
        internal val jobPublisher: JobPublisher,
        internal val injectorProvider: Provider<Injector>,
        internal val productTileGridSettingsAreConsumedValidatorFactory: ProductTileGridSettingsAreConsumedValidator.Factory,
        @JvmSuppressWildcards internal val applicationInterceptorFactoriesSet: Set<ApplicationInterceptor.Factory>,
        @ForTests @JvmSuppressWildcards internal val testNetworkInterceptorFactories: Set<NetworkInterceptor.Factory>,
    ) {
        internal fun createImpersonated(
            adminUserTester: AdminUserTester,
            retailerUserTester: RetailerUserTester,
        ): RetailerUserTester {
            return RetailerUserTester(
                basicUser = retailerUserTester.basicUser,
                originalRetailerEvent = retailerUserTester.mostRecentRetailerEvent,
                impersonatorToken = adminUserTester.userToken,
                factory = this,
            )
        }

        internal fun createDelegatedToServiceAccount(
            retailerUserTester: RetailerUserTester,
            serviceAccountName: String,
        ): RetailerUserTester {
            return RetailerUserTester(
                basicUser = retailerUserTester.basicUser,
                originalRetailerEvent = retailerUserTester.mostRecentRetailerEvent,
                impersonatorToken = null,
                factory = this,
                serviceAccountName = serviceAccountName,
            )
        }

        fun create(
            country: Country = USA,
            state: LegacyStateOrProvince? = CA,
            identityConfirmed: Boolean = true,
            currency: CurrencyUnit = CurrencyUnit.USD,
            isEmployee: Boolean = false,
            retailerAudience: RetailerAudienceInfo.RetailerCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            emailAddress: String? = null,
            bestPostalCode: String? = null,
            shippingAddress: Address? = null,
            firstOrderAt: DateTime? = null,
            lastOrderAt: DateTime? = null,
            firstOrderFreeShippingEnabled: Boolean? = null,
            language: Language? = null,
            bestAddressH3Index: FaireEncodedH3Index? = null,
            businessType: String? = null,
            impersonatorToken: Token<USER>? = null,
            websiteUrl: String? = null,
            url: String? = null,
            reportedCreationTime: Retailer.ReportedCreationTime? = null,
        ): RetailerUserTester {
            val supportedLocaleKeys = settings.get(LocalizationSetting.SUPPORTED_LOCALES)
            val localeKeyToUse = language?.let { LocaleKey(country, it).broadenToSupportedLocale(supportedLocaleKeys) }
                ?: LocaleKey.ENGLISH
            val user = generateUser(isEmployee = isEmployee, emailAddress = emailAddress, localeKey = localeKeyToUse)
            val originalEvent = testSetupHelper.createRetailer(
                token = user.retailerToken!!.toToken(),
                ownerTokens = listOf(user.token!!.toToken()),
                isEmployee = isEmployee,
                country = country,
                state = state,
                identityConfirmed = identityConfirmed,
                currencyUnit = currency,
                retailerAudience = retailerAudience,
                bestPostalCode = bestPostalCode,
                shippingAddress = shippingAddress,
                firstOrderAt = firstOrderAt,
                lastOrderAt = lastOrderAt,
                firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
                bestAddressH3Index = bestAddressH3Index,
                businessType = businessType,
                websiteUrl = websiteUrl,
                url = url,
                reportedCreationTime = reportedCreationTime,
            )

            return RetailerUserTester(
                basicUser = user,
                originalRetailerEvent = originalEvent,
                impersonatorToken = impersonatorToken,
                factory = this,
            )
        }

        private fun generateUser(isEmployee: Boolean, emailAddress: String? = null, localeKey: LocaleKey?): BasicUser {
            return BasicUser(
                type = User.Type.USER,
                token = Token.generate<USER>().id,
                retailerToken = Token.generate<RETAILER>().id,
                firstName = "Test",
                lastName = "User",
                emailAddress = emailAddress ?: (UUID.randomUUID().toString() + "+testuser@faire.com"),
                active = true,
                blacklisted = false,
                isEmployee = isEmployee,
                roles = if (isEmployee) listOf(ADMIN) else listOf(RETAILER),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "http://faire.com",
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
                language = localeKey?.language,
                localeKey = localeKey?.toProto(),
            )
        }
    }
}
