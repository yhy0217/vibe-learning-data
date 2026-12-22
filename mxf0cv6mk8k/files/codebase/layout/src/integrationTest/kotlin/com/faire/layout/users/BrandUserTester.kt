package com.faire.layout.users

import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.test.ForTests
import com.faire.common.toToken
import com.faire.core.inject.seedMapEntry
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.core.time.Clock
import com.faire.layout.actions.GetLayoutV3BrandPageGridAction
import com.faire.layout.actions.GetLayoutV3CartAction
import com.faire.layout.actions.GetLayoutV3OrdersAction
import com.faire.layout.actions.GetLayoutV3PostAtcToastAction
import com.faire.layout.actions.GetProductDetailPageAction
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.actions.seo.SeoMetadataAction
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint.GetLayoutV3BrandPageShippingDetailsAction
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.data.BasicUser
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GetPostAtcToastResponse
import com.faire.proto.data.Image
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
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
import java.util.Optional
import java.util.UUID

internal class BrandUserTester(
    private val factory: Factory,
    private val basicUser: BasicUser,
) : BaseUserTester(),
    SeoActionsUserTester {
    override val actionScope = factory.actionScope
    override val sessionDataProvider = factory.sessionDataProvider
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val networkInterceptorFactories: List<NetworkInterceptor.Factory> =
        factory.testNetworkInterceptorFactories.toList()

    override val discoverPageAction = wrapAuthenticated(factory.discoverPageAction)
    override val seoMetadataAction = wrapAuthenticated(factory.seoMetadataAction)
    private val layoutV3OrdersAction = wrapAuthenticated(factory.getLayoutV3OrdersAction)
    private val layoutV3CartAction = wrapAuthenticated(factory.getLayoutV3CartAction)
    private val layoutV3PostAtcToastAction = wrapAuthenticated(factory.getLayoutV3PostAtcToastAction)
    private val layoutV3BrandPageGridAction = wrapAuthenticated(factory.getLayoutV3BrandPageGridAction)
    private val productDetailPageAction = wrapAuthenticated(factory.getProductDetailPageAction)
    private val layoutV3BrandPageShippingDetailsAction = wrapAuthenticated(
        factory.getLayoutV3BrandPageShippingDetailsAction,
    )

    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    val brandToken: Token<BRAND> = basicUser.brandToken!!.toToken()

    override fun setSessionData(): SessionData {
        return factory.sessionDataProvider.set(basicUser)
    }

    fun getOrdersViewLayout(): ViewLayout {
        return layoutV3OrdersAction.getOrdersViewLayout()
    }

    fun getPostAtcToast(brandToken: Token<BRAND>): GetPostAtcToastResponse {
        return layoutV3PostAtcToastAction.getPostAtcToast(GetPostAtcToastRequest(brandToken = brandToken.id))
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

    fun getBrandPageGridSDUI(
        brandToken: Token<BRAND>,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface? = null,
    ): ViewLayout {
        return layoutV3BrandPageGridAction.brandPageGrid(brandToken = brandToken, surface = surface)
    }

    fun getBrandPageFilteredComponents(
        request: GetBrandPageSDUIFilteredComponentsRequest,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        return layoutV3BrandPageGridAction.apiFetchBrandPageSDUIFilteredComponents(request)
    }

    fun getBrandPageRefinements(request: GetBrandPageSDUIRefinementsRequest): GetBrandPageSDUIRefinementsResponse {
        return layoutV3BrandPageGridAction.apiGetBrandPageSDUIRefinements(request)
    }

    fun getProductDetailPage(productToken: Token<PRODUCT>): ProductPageResponse {
        return productDetailPageAction.apiGetProduct(productToken = productToken)
    }

    fun <T> inSession(block: () -> T): T {
        return try {
            val sessionData = setSessionData()
            actionScope.create(
                mapOf(
                    keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                    seedMapEntry(Optional.empty<Action>()),
                    seedMapEntry(Optional.of(sessionData)),
                ) + localeKey?.seedMap().orEmpty() + requestInformationProvider.get().toSeedData(),
            ).inScope {
                block()
            }
        } finally {
            sessionDataProvider.remove()
        }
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
        internal val discoverPageAction: DiscoverPageAction,
        internal val seoMetadataAction: SeoMetadataAction,
        internal val getLayoutV3OrdersAction: GetLayoutV3OrdersAction,
        internal val getLayoutV3CartAction: GetLayoutV3CartAction,
        internal val getLayoutV3PostAtcToastAction: GetLayoutV3PostAtcToastAction,
        internal val getLayoutV3BrandPageGridAction: GetLayoutV3BrandPageGridAction,
        internal val getProductDetailPageAction: GetProductDetailPageAction,
        internal val getLayoutV3BrandPageShippingDetailsAction: GetLayoutV3BrandPageShippingDetailsAction,
        @ForTests @JvmSuppressWildcards internal val testNetworkInterceptorFactories: Set<NetworkInterceptor.Factory>,
    ) {
        fun create(
            brandToken: Token<BRAND>,
            localeKey: LocaleKey = LocaleKey.ENGLISH,
        ): BrandUserTester {
            val basicUser = BasicUser(
                type = User.Type.BRAND_USER,
                token = Token.generate<USER>().id,
                brandToken = brandToken.id,
                firstName = "Test",
                lastName = "Brand User",
                localeKey = localeKey.toProto(),
                emailAddress = UUID.randomUUID().toString() + "+branduser@faire.com",
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(UserRole.MAKER),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/fastly/profile_image.png",
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
            )

            return BrandUserTester(this, basicUser)
        }
    }
}
