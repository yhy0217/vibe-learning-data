package com.faire.carts.actions

import com.faire.carts.context_panel.CartContextPanelService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.context_panel.ContextPanelUserTypeValidator
import com.faire.core.context_panel.GetCartContextPanelResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.localization.LocaleKey
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

/**
 * This returns the data of a retailer cart for a specific brand. This is displayed in the Messenger Context Panel.
 */
@Singleton
@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
@OpenForTesting
internal class GetCartContextPanelAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val userTypeValidator: ContextPanelUserTypeValidator,
    private val cartContextPanelService: CartContextPanelService,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : WebAction {
    @Get("/api/v2/carts/context-panel/brands/{brand_token}/retailers/{retailer_token}")
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER])
    fun getCartContextPanel(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("retailer_token") retailerToken: Token<RETAILER>,
    ): GetCartContextPanelResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val userType = userTypeValidator.validateAndGetUserType(sessionData, brandToken, retailerToken)
        val localeKey = localeKeyProvider.get()

        val cartSection = cartContextPanelService.buildCartSection(userType, brandToken, retailerToken, localeKey)
        return GetCartContextPanelResponse(cartSection)
    }
}
