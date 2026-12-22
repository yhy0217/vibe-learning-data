package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.PreorderSyncClassifiedOptionsService
import com.faire.catalogs.products.service.toClassifiedAfter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product.GetBrandPreorderSyncClassifiedOptionsCountResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@OpenForTesting
internal class GetBrandPreorderSyncClassifiedOptionsCountAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val preorderSyncClassifiedOptionsService: PreorderSyncClassifiedOptionsService,
) : WebAction {
    @Get("/api/catalogs/brand/preorder-sync/classified-options-count")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun getBrandPreorderSyncClassifiedOptionsCount(
        @QueryParam("classificationLastUpdatedAt") classificationLastUpdatedAt: Long?,
    ): GetBrandPreorderSyncClassifiedOptionsCountResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken
            ?: throw forbidden()

        val result = preorderSyncClassifiedOptionsService.getProductCount(
            brandToken = brandToken,
            classifiedAfter = classificationLastUpdatedAt.toClassifiedAfter(),
        )
        return GetBrandPreorderSyncClassifiedOptionsCountResponse(
            count = result.draftCount + result.publishedCount,
            draftCount = result.draftCount,
            publishedCount = result.publishedCount,
            notAppliedCount = result.notAppliedCount,
        )
    }
}
