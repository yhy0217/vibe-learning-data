package com.faire.layout.users

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.TREND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.actions.GetLayoutV3BrandPageGridAction
import com.faire.layout.actions.seo.AdminBotCaptureAction
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.actions.seo.PageJsonLdAction
import com.faire.layout.actions.trends.AdminFaireForecastAction
import com.faire.layout.actions.trends.AdminTrendsAction
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.CaptureBotTrafficResponse
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.data.AdminFaireForecastResponse
import com.faire.proto.data.AdminTrendResponse
import com.faire.proto.data.BasicUser
import com.faire.proto.data.CreateOrUpdateFaireForecastRequest
import com.faire.proto.data.CreateOrUpdateTrendRequest
import com.faire.proto.data.DeleteFaireForecastResponse
import com.faire.proto.data.DeleteTrendResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.ListFaireForecastsRequest
import com.faire.proto.data.ListFaireForecastsResponse
import com.faire.proto.data.ListTrendsRequest
import com.faire.proto.data.ListTrendsResponse
import com.faire.proto.data.User
import com.faire.proto.data.ViewLayout
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import java.util.UUID

internal class AdminUserTester(
    private val factory: Factory,
    private val basicUser: BasicUser,
    private val editingAsBrandToken: Token<BRAND>?,
) : BaseUserTester(),
    PageJsonLdUserTester {
    override val actionScope = factory.actionScope
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val sessionDataProvider = factory.sessionDataProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider

    private val adminTrendsAction = wrapAuthenticated(factory.adminTrendsAction)
    private val adminFaireForecastAction = wrapAuthenticated(factory.adminFaireForecastAction)
    private val adminBotCaptureAction = wrapAuthenticated(factory.adminBotCaptureAction)
    private val discoverPageAction = wrapAuthenticated(factory.discoverPageAction)
    override val pageJsonLdAction = wrapAuthenticated(factory.pageJsonLdAction)
    private val layoutV3BrandPageGridAction = wrapAuthenticated(factory.getLayoutV3BrandPageGridAction)

    override val userToken = basicUser.token!!.toToken<USER>()

    private val impersonatedRetailer: RetailerUserTester? = null

    override fun setSessionData(): SessionData {
        return if (impersonatedRetailer != null) {
            factory.sessionDataProvider.set(
                impersonatedRetailer.getBasicUser(),
                isEmployeeImpersonating = true,
            )
        } else {
            factory.sessionDataProvider.set(
                basicUser,
                isEmployeeImpersonating = false,
                editingAsBrandToken = editingAsBrandToken,
                isFaireWorker = true,
            )
        }
    }

    fun listForecasts(request: ListFaireForecastsRequest): ListFaireForecastsResponse {
        return adminFaireForecastAction.listForecasts(request)
    }

    fun createForecast(request: CreateOrUpdateFaireForecastRequest): AdminFaireForecastResponse {
        return adminFaireForecastAction.createForecast(request)
    }

    fun getForecast(token: Token<FAIRE_FORECAST>): AdminFaireForecastResponse {
        return adminFaireForecastAction.getForecast(token)
    }

    fun updateForecast(token: Token<FAIRE_FORECAST>, request: CreateOrUpdateFaireForecastRequest): AdminFaireForecastResponse {
        return adminFaireForecastAction.updateForecast(token, request)
    }

    fun deleteForecast(token: Token<FAIRE_FORECAST>): DeleteFaireForecastResponse {
        return adminFaireForecastAction.deleteForecast(token)
    }

    fun impersonateRetailer(retailerUserTester: RetailerUserTester): RetailerUserTester {
        return factory.retailerUserTesterFactory.createImpersonated(this, retailerUserTester)
    }

    @Singleton
    internal class Factory @Inject constructor(
        internal val actionScope: ActionScope,
        internal val clock: Clock,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val injectorProvider: Provider<Injector>,
        internal val retailerUserTesterFactory: RetailerUserTester.Factory,
        internal val adminTrendsAction: AdminTrendsAction,
        internal val adminFaireForecastAction: AdminFaireForecastAction,
        internal val adminBotCaptureAction: AdminBotCaptureAction,
        internal val discoverPageAction: DiscoverPageAction,
        internal val pageJsonLdAction: PageJsonLdAction,
        internal val getLayoutV3BrandPageGridAction: GetLayoutV3BrandPageGridAction,
    ) {
        fun create(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            editingAsBrandToken: Token<BRAND>? = null,
        ): AdminUserTester {
            val basicUser = BasicUser(
                type = User.Type.ADMIN,
                token = Token.generate<USER>().id,
                firstName = "Admin",
                lastName = "",
                localeKey = localeKey.toProto(),
                emailAddress = UUID.randomUUID().toString() + "+admin@faire.com",
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/fastly/profile_image.png",
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
            )

            return AdminUserTester(this, basicUser, editingAsBrandToken)
        }
    }

    fun listTrends(request: ListTrendsRequest): ListTrendsResponse {
        return adminTrendsAction.listTrends(request)
    }

    fun createTrend(request: CreateOrUpdateTrendRequest): AdminTrendResponse {
        return adminTrendsAction.createTrend(request)
    }

    fun getTrend(token: Token<TREND>): AdminTrendResponse {
        return adminTrendsAction.getTrend(token)
    }

    fun updateTrend(token: Token<TREND>, request: CreateOrUpdateTrendRequest): AdminTrendResponse {
        return adminTrendsAction.updateTrend(token, request)
    }

    fun deleteTrend(token: Token<TREND>): DeleteTrendResponse {
        return adminTrendsAction.deleteTrend(token)
    }

    fun captureBotTraffic(request: CaptureBotTrafficRequest): CaptureBotTrafficResponse {
        return adminBotCaptureAction.captureBotTraffic(request)
    }

    fun getDiscoverPage(
        request: DiscoverPageLayoutRequest,
    ): DiscoverPageLayoutResponse {
        return discoverPageAction.apiGetDiscoverPageLayout(request)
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
}
