package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse
import com.faire.shop_integration.faire.brand.admin.diagnostics.AdminShopifyProductDiagnosticsService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OperationalDoc(
    purpose = """
        Read-only admin2 diagnostic for CX. Given a Faire product option (variant) token, returns every rule that decides whether it syncs between
        Shopify and Faire, each marked pass, fail or can't verify, so CX can see why it didn't import without asking eng.
    """,
    failureImpact = """
        The Shopify Diagnostics tab in admin2 shows an error and CX falls back to escalating to eng. No sync job, product
        or link is affected because the endpoint never writes.
    """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminGetFaireOptionDiagnosticsAction @Inject constructor(
    private val diagnosticsService: AdminShopifyProductDiagnosticsService,
) : WebAction {
    @Get("${AdminConstants.BRAND_ADMIN_URL_ROOT}/{brand_token}/shopify-product-diagnostics/faire-options/{option_token}")
    @EndpointPriority(Priority.LOW)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    fun getFaireOptionDiagnostics(
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
        @PathParam("option_token") optionToken: String,
    ): AdminShopifyProductDiagnosticsResponse {
        return diagnosticsService.diagnoseFaireOption(brandToken = brandToken, optionToken = optionToken)
    }
}
