package com.faire.catalogs.brand.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.catalogs.brand.service.CatalogsBrandProductsPageService
import com.faire.catalogs.proto.GetBackInStockSubscribedUsersCountResponse
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * API for brand catalog operations.
 *
 * This API allows brands to manage their out-of-stock retailer requests.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class GetBackInStockSubscribedUsersCountAction @Inject internal constructor(
    private val catalogsBrandOosService: CatalogsBrandProductsPageService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    /**
     * Gets the count of unique users who have back-in-stock subscriptions for out-of-stock products
     * belonging to the specified brand.
     *
     * @param brandToken The brand token to count subscriptions for
     * @return The number of unique users with active back-in-stock subscriptions
     */
    @Get("/api/catalogs/brands/{brand_token}/subscribed-users-count")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.LOW)
    fun getBackInStockSubscribedUsersCount(
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
    ): GetBackInStockSubscribedUsersCountResponse {
        val userSession = sessionDataProvider.getOrThrow()
        if (!userSession.isUserOf(brandToken)) {
            throw forbidden()
        }
        return GetBackInStockSubscribedUsersCountResponse(
            count = catalogsBrandOosService.getBackInStockSubscribedUsersCountForBrand(brandToken),
        )
    }
}
