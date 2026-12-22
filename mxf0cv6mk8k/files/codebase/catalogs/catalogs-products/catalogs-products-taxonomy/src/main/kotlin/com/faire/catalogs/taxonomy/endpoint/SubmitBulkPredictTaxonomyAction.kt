package com.faire.catalogs.taxonomy.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisSubmitBulkPredictTaxonomyBlockingServer
import com.faire.catalogs.proto.MigratingSubmitBulkPredictTaxonomyRequest
import com.faire.catalogs.taxonomy.service.AdminBulkTaxonomyPrediction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.admin.PredictTaxonomyRequest
import com.faire.proto.admin.PredictTaxonomyResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
@OpenForTesting
internal class SubmitBulkPredictTaxonomyAction @Inject constructor(
    private val adminBulkTaxonomyPrediction: AdminBulkTaxonomyPrediction,
) : WebAction, CatalogsRPCServiceMigratingApisSubmitBulkPredictTaxonomyBlockingServer {
    @Post("/api/catalogs/admin/brand/{brandToken}/predict-taxonomy")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @LogRequest
    fun submitBulkPredictTaxonomy(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @RequestBody request: PredictTaxonomyRequest,
    ): PredictTaxonomyResponse {
        return SubmitBulkPredictTaxonomy(
            MigratingSubmitBulkPredictTaxonomyRequest(
                brandToken = brandToken.id,
                request = request,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @LogRequest
    override fun SubmitBulkPredictTaxonomy(
        request: MigratingSubmitBulkPredictTaxonomyRequest,
    ): PredictTaxonomyResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }

        return adminBulkTaxonomyPrediction.submitBulkPredictTaxonomy(
            brandToken = brandToken,
            request = requireRequestNotNull(request.request) { "request" },
        )
    }
}
