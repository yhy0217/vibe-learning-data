package com.faire.layout.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.fbf.faire_source.FaireSourceShopPageHeaderBuilder
import com.faire.fbf.faire_source.FaireSourceShopPageHeaderVariant.BETTER_CONTROL
import com.faire.insider.InternalRetailerInsiderMembershipStateClient
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.proto.data.Retailer
import com.faire.proto.data.UserRole
import com.faire.proto.fbf.GetFaireSourceShopPageHeaderResponse
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.FAIRE_SOURCE))

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopPageHeaderAction @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val coreInsiderMembershipStateService: CoreInsiderMembershipStateService,
    private val faireSourceShopPageHeaderBuilder: FaireSourceShopPageHeaderBuilder,
    private val internalRetailerInsiderMembershipStateClient: InternalRetailerInsiderMembershipStateClient,
    private val sessionDataProvider: SessionDataProvider,
    private val wireCache: WireCache,
) : WebAction {

    @Get("/api/v3/layout/faire-source-shop/header")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getFaireSourceShopPageHeader(
        @QueryParam("refreshInsiderMembership") refreshInsiderMembership: Boolean?,
    ): GetFaireSourceShopPageHeaderResponse {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.getOrThrow())
            ?: throw unauthorized("No retailer token found")
        val retailerToken = retailerSessionData.retailerToken
        val freshInsiderMembershipState =
            if (refreshInsiderMembership == true) getFreshInsiderMembershipState(retailerToken) else null
        return GetFaireSourceShopPageHeaderResponse(
            shopPageHeader = faireSourceShopPageHeaderBuilder.build(
                variant = BETTER_CONTROL,
                isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
                insiderMembershipState = freshInsiderMembershipState
                    ?: coreInsiderMembershipStateService.getInsiderMembershipState(
                        retailerToken = retailerToken,
                        latestMembershipState = wireCache.getRetailer(retailerToken)?.latestMembershipState,
                    ),
                retailerSessionData = retailerSessionData,
            ),
            snapHeaderAndAboutPageEnabled = true,
        )
    }

    private fun getFreshInsiderMembershipState(retailerToken: Token<RETAILER>): Retailer.InsiderMembershipState? = try {
        internalRetailerInsiderMembershipStateClient.getInsiderMembershipState(retailerToken)
    } catch (e: Exception) {
        slowLogger.warn(
            key = "source-shop-header-insider-membership-state-fetch-failed",
            throwable = e,
            messageSupplier = { "Failed to fetch Insider membership state from the monolith, using replicated retailer" },
            metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
        )
        null
    }
}
