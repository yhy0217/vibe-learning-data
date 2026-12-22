package com.faire.catalogs.brand.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.catalogs.brand.service.RecentlyOosProductsService
import com.faire.catalogs.proto.GetRecentlyOosProductOptionsResponse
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
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@OpenForTesting
internal class GetRecentlyOosProductOptionsAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val recentlyOosProductsService: RecentlyOosProductsService,
) : WebAction {
    @Get("/api/catalogs/brand/recently-oos-product-options")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.LOW)
    fun getRecentlyOosProductOptions(): GetRecentlyOosProductOptionsResponse {
        val userSession = sessionDataProvider.getOrThrow()
        val brandToken = userSession.brandToken
            ?: userSession.editingAsBrandToken
            ?: throw forbidden()
        return recentlyOosProductsService.getRecentlyOosProductOptions(brandToken)
    }
}
