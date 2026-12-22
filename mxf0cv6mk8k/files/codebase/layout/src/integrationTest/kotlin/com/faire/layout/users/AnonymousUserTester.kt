package com.faire.layout.users

import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.test.ForTests
import com.faire.core.inject.seedMapEntry
import com.faire.core.requests.RequestCookie
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.toSeedData
import com.faire.core.session.useragent.UserAgent
import com.faire.core.time.Clock
import com.faire.layout.LoggedOutHomepageCategoriesResponse
import com.faire.layout.actions.GetLayoutV3BrandPageAboutAction
import com.faire.layout.actions.GetLayoutV3BrandPageHeaderAction
import com.faire.layout.actions.GetLayoutV3BrandPageLayoutAction
import com.faire.layout.actions.GetLayoutV3CartAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopBrandViewAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopProductViewAction
import com.faire.layout.actions.GetLayoutV3OrdersAction
import com.faire.layout.actions.GetLayoutV3PostAtcToastAction
import com.faire.layout.actions.GetLayoutV3ProductPageLayoutAction
import com.faire.layout.actions.GetLayoutV3SearchPageAction
import com.faire.layout.actions.GetLayoutV3ThematicIdeaPageAction
import com.faire.layout.actions.GetLayoutV3TilesAction
import com.faire.layout.actions.GetProductDetailPageAction
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.actions.logged_out.GetLayoutV3LoggedOutAction
import com.faire.layout.actions.seo.AeoContentAction
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.actions.seo.HtmlSitemapAction
import com.faire.layout.actions.seo.PageJsonLdAction
import com.faire.layout.actions.seo.SeoMetadataAction
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint.GetLayoutV3BrandPageShippingDetailsAction
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.GetBulkProductTilesRequest
import com.faire.proto.data.GetBulkProductTilesResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsResponse
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageRefinementsRequest
import com.faire.proto.data.GetFaireSourceShopPageRefinementsResponse
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GetPostAtcToastResponse
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.GetSearchPageSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageSDUIRefinementsRequest
import com.faire.proto.data.GetSearchPageSDUIRefinementsResponse
import com.faire.proto.data.GetStoreTypePageProductTilesRequest
import com.faire.proto.data.GetStoreTypePageProductTilesResponse
import com.faire.proto.data.LoggedOutHomepageLayoutResponse
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.proto.data.LoggedOutStoreTypePageLayoutResponse
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ViewLayout
import com.faire.proto.seo.GetStoreTypesForSitemapResponse
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.web.FakeHttpCall
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import okhttp3.Headers
import okhttp3.HttpUrl
import java.util.Optional

/** Represents a logged-out user. */
internal class AnonymousUserTester(
    factory: Factory,
) : BaseUserTester(),
    SeoActionsUserTester,
    AeoContentUserTester,
    PageJsonLdUserTester {
    override val actionScope = factory.actionScope
    override val sessionDataProvider = factory.sessionDataProvider
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val networkInterceptorFactories: List<NetworkInterceptor.Factory> =
        factory.testNetworkInterceptorFactories.toList()

    override val userToken: Token<USER> = Token.generate()

    override val discoverPageAction = wrapAuthenticated(factory.discoverPageAction)
    override val seoMetadataAction = wrapAuthenticated(factory.seoMetadataAction)
    override val pageJsonLdAction = wrapAuthenticated(factory.pageJsonLdAction)
    private val htmlSitemapAction = wrapAuthenticated(factory.htmlSitemapAction)
    override val aeoContentAction = wrapAuthenticated(factory.aeoContentAction)
    private val layoutV3BrandPageLayoutAction = wrapAuthenticated(factory.getLayoutV3BrandPageLayoutAction)
    private val layoutV3BrandPageHeaderAction = wrapAuthenticated(factory.getLayoutV3BrandPageHeaderAction)
    private val layoutV3BrandPageAboutAction = wrapAuthenticated(factory.getLayoutV3BrandPageAboutAction)
    private val layoutV3BrandPageShippingDetailsAction = wrapAuthenticated(
        factory.getLayoutV3BrandPageShippingDetailsAction,
    )
    private val layoutV3ProductPageLayoutAction = wrapAuthenticated(factory.getLayoutV3ProductPageLayoutAction)
    private val layoutV3SearchPageAction = wrapAuthenticated(factory.getLayoutV3SearchPageAction)
    private val layoutV3LoggedOutAction = wrapAuthenticated(factory.getLayoutV3LoggedOutAction)
    private val layoutV3FaireSourceShopProductViewAction = wrapAuthenticated(factory.getLayoutV3FaireSourceShopProductViewAction)
    private val layoutV3FaireSourceShopBrandViewAction = wrapAuthenticated(factory.getLayoutV3FaireSourceShopBrandViewAction)
    private val layoutV3OrdersAction = wrapAuthenticated(factory.getLayoutV3OrdersAction)
    private val layoutV3CartAction = wrapAuthenticated(factory.getLayoutV3CartAction)
    private val layoutV3PostAtcToastAction = wrapAuthenticated(factory.getLayoutV3PostAtcToastAction)
    private val layoutV3ThematicIdeaPageAction = wrapAuthenticated(factory.getLayoutV3ThematicIdeaPageAction)
    private val layoutV3TilesAction = wrapAuthenticated(factory.getLayoutV3TilesAction)
    private val productDetailPageAction = wrapAuthenticated(factory.getProductDetailPageAction)
    private val layoutBrowseAndCategoryPageAction = factory.layoutBrowseAndCategoryPageAction

    override fun setSessionData(): SessionData {
        return if (requestInformationProvider.get().userAgent?.isRobot() == true) {
            sessionDataProvider.setRobotUser()
        } else {
            sessionDataProvider.setLoggedOutUser()
        }
    }

    fun <T> inSession(block: () -> T): T {
        return try {
            val sessionData = setSessionData()
            actionScope.create(
                mapOf(
                    keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                    seedMapEntry(Optional.empty<Action>()),
                    seedMapEntry(Optional.of(sessionData)),
                ) + requestInformationProvider.get().toSeedData(),
            ).inScope {
                block()
            }
        } finally {
            sessionDataProvider.remove()
        }
    }

    fun <T> withRequestInformationOverride(
        headers: Map<String, String>? = null,
        queryParams: Map<String, String>? = null,
        ipAddress: String? = null,
        currentUrl: HttpUrl? = null,
        userAgent: UserAgent? = null,
        cookies: List<RequestCookie>? = null,
        enterActionScope: Boolean = false,
        block: () -> T,
    ): T {
        return requestInformationProvider.withRequestInformationOverride(
            headers = headers,
            queryParams = queryParams,
            ipAddress = ipAddress,
            currentUrl = currentUrl,
            userAgent = userAgent,
            cookies = cookies,
            enterActionScope = enterActionScope,
        ) {
            block()
        }
    }

    fun getSearchPageSDUIFilters(
        query: String,
        filterKeys: List<String>,
        doQuerySpellCheck: Boolean = true,
    ): GetSearchPageSDUIFiltersResponse {
        return layoutV3SearchPageAction.apiGetSearchPageSDUIFilters(
            GetSearchPageSDUIFiltersRequest(
                query = query,
                filterKeys = filterKeys,
                doQuerySpellCheck = doQuerySpellCheck,
            ),
        )
    }

    fun getSearchPageSDUIRefinements(
        query: String,
        filterKeys: List<String> = listOf(),
        doQuerySpellCheck: Boolean = true,
    ): GetSearchPageSDUIRefinementsResponse {
        return layoutV3SearchPageAction.apiGetSearchPageSDUIRefinements(
            GetSearchPageSDUIRefinementsRequest(
                query = query,
                filterKeys = filterKeys,
                doQuerySpellCheck = doQuerySpellCheck,
            ),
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

    fun getCategoryPageLayout(
        request: CategoryPageLayoutRequest,
    ): CategoryPageLayoutResponse {
        return inSession {
            layoutBrowseAndCategoryPageAction.categoryPage(request)
        }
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

    fun getBrandPage(
        brandToken: String,
        layoutElementsDataLimit: Int? = null,
        minimumSimilarBrands: Int? = null,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn? = null,
        sduiVersion: Int? = null,
    ): BrandPageLayoutResponse {
        return layoutV3BrandPageLayoutAction.apiBrandPageLayout(
            BrandPageLayoutRequest(
                brandToken = brandToken,
                layoutElementsDataLimit = layoutElementsDataLimit,
                minimumSimilarBrands = minimumSimilarBrands,
                carouselsToReturn = carouselsToReturn,
                sduiVersion = sduiVersion,
            ),
        )
    }

    fun getBrandPageSDUIComponents(
        brandToken: Token<TokenType.BRAND>,
        minimumSimilarBrands: Int? = null,
        carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn? = null,
    ): ViewLayout {
        return layoutV3BrandPageLayoutAction.apiBrandPageSDUI(
            brandTokenString = brandToken.id,
            minimumSimilarBrands = minimumSimilarBrands,
            carouselsToReturn = carouselsToReturn,
        )
    }

    fun getProductPageSDUIComponents(
        productToken: Token<PRODUCT>?,
        referringProductBasedCollectionToken: Token<TokenType.PRODUCT_BASED_COLLECTION>? = null,
    ): ViewLayout {
        return layoutV3ProductPageLayoutAction.apiProductPageSDUI(
            productToken = productToken?.id,
            gridSize = null,
            layoutElementsDataLimit = null,
            sduiVersion = null,
            referringProductBasedCollectionToken = referringProductBasedCollectionToken,
            parentImpressionId = null,
            brandSearchQuery = null,
            brandSearchFilters = null,
            brandSearchOrigin = null,
        )
    }

    fun getProductPage(
        productToken: Token<PRODUCT>?,
    ): ProductPageLayoutResponse {
        return layoutV3ProductPageLayoutAction.apiProductPageLayout(
            ProductPageLayoutRequest(
                productToken = productToken?.id,
            ),
        )
    }

    fun apiLoggedOutHomepageCategories(): LoggedOutHomepageCategoriesResponse {
        return layoutV3LoggedOutAction.apiLoggedOutHomepageCategories()
    }

    fun apiGetLoggedOutHomepage(): LoggedOutHomepageLayoutResponse {
        return layoutV3LoggedOutAction.apiGetLoggedOutHomepage()
    }

    fun apiLoggedOutStoreTypePage(
        request: LoggedOutStoreTypePageLayoutRequest,
    ): LoggedOutStoreTypePageLayoutResponse {
        return layoutV3LoggedOutAction.apiLoggedOutStoreTypePage(request)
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

    fun getFaireSourceShopProductFilteredComponents(
        request: GetFaireSourceShopPageFilteredComponentsRequest,
    ): GetFaireSourceShopPageFilteredComponentsResponse {
        return layoutV3FaireSourceShopProductViewAction.getFaireSourceShopFilteredComponents(request)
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

    fun getStoreTypes(): GetStoreTypesForSitemapResponse {
        return htmlSitemapAction.getStoreTypes()
    }

    fun getOrdersViewLayout(): ViewLayout {
        return layoutV3OrdersAction.getOrdersViewLayout()
    }

    fun getPostAtcToast(brandToken: Token<BRAND>): GetPostAtcToastResponse {
        return layoutV3PostAtcToastAction.getPostAtcToast(GetPostAtcToastRequest(brandToken = brandToken.id))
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

    fun getCartList(): ViewLayout {
        return layoutV3CartAction.apiCartListSDUI()
    }

    fun getThematicIdeaPageViewLayout(ideaToken: String? = null): ViewLayout {
        return layoutV3ThematicIdeaPageAction.apiThematicIdeaPageSDUI(ideaToken = ideaToken)
    }

    fun getProductDetailPage(productToken: Token<PRODUCT>): ProductPageResponse {
        return productDetailPageAction.apiGetProduct(productToken = productToken)
    }

    fun getBulkProductTiles(productTokens: Set<Token<PRODUCT>>): GetBulkProductTilesResponse {
        return layoutV3TilesAction.getLayoutV3BulkProductTiles(
            request = GetBulkProductTilesRequest(productTokens = productTokens.map { it.id }),
        )
    }

    @Singleton
    internal class Factory @Inject constructor(
        internal val clock: Clock,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val actionScope: ActionScope,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val injectorProvider: Provider<Injector>,
        @ForTests @JvmSuppressWildcards internal val testNetworkInterceptorFactories: Set<NetworkInterceptor.Factory>,
        internal val getLayoutV3BrandPageLayoutAction: GetLayoutV3BrandPageLayoutAction,
        internal val getLayoutV3BrandPageHeaderAction: GetLayoutV3BrandPageHeaderAction,
        internal val getLayoutV3BrandPageAboutAction: GetLayoutV3BrandPageAboutAction,
        internal val getLayoutV3BrandPageShippingDetailsAction: GetLayoutV3BrandPageShippingDetailsAction,
        internal val getLayoutV3ProductPageLayoutAction: GetLayoutV3ProductPageLayoutAction,
        internal val getLayoutV3SearchPageAction: GetLayoutV3SearchPageAction,
        internal val discoverPageAction: DiscoverPageAction,
        internal val seoMetadataAction: SeoMetadataAction,
        internal val pageJsonLdAction: PageJsonLdAction,
        internal val htmlSitemapAction: HtmlSitemapAction,
        internal val aeoContentAction: AeoContentAction,
        internal val getLayoutV3LoggedOutAction: GetLayoutV3LoggedOutAction,
        internal val getLayoutV3FaireSourceShopProductViewAction: GetLayoutV3FaireSourceShopProductViewAction,
        internal val getLayoutV3FaireSourceShopBrandViewAction: GetLayoutV3FaireSourceShopBrandViewAction,
        internal val getLayoutV3OrdersAction: GetLayoutV3OrdersAction,
        internal val getLayoutV3CartAction: GetLayoutV3CartAction,
        internal val getLayoutV3PostAtcToastAction: GetLayoutV3PostAtcToastAction,
        internal val getLayoutV3ThematicIdeaPageAction: GetLayoutV3ThematicIdeaPageAction,
        internal val getLayoutV3TilesAction: GetLayoutV3TilesAction,
        internal val getProductDetailPageAction: GetProductDetailPageAction,
        internal val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
    ) {
        fun create(): AnonymousUserTester {
            return AnonymousUserTester(this)
        }
    }
}
