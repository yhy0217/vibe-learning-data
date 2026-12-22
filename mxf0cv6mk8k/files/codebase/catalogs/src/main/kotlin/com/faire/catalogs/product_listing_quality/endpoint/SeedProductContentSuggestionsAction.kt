package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DoNotMarkAsUnused
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_listing_quality.service.DataSeederProductContentSuggestionService
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsRequest
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsResponse
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class SeedProductContentSuggestionsAction @Inject constructor(
    private val dataSeederProductContentSuggestionService: DataSeederProductContentSuggestionService,
    private val env: Env,
) : WebAction {
    @Post("/api/catalogs/internal/seed-product-content-suggestions")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.CI_TOOL, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_QUALITY_REVIEWS])
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @DoNotLogRequest
    fun seedContentSuggestions(
        @RequestBody request: SeedProductContentSuggestionsRequest,
    ): SeedProductContentSuggestionsResponse {
        if (!env.isStagingOrPrerelease && !env.isLocal) {
            throw notFound()
        }

        return dataSeederProductContentSuggestionService.seedContentSuggestions(request)
    }
}
