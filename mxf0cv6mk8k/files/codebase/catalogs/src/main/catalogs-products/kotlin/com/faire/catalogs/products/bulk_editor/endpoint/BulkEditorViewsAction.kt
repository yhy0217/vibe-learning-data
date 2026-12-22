package com.faire.catalogs.products.bulk_editor.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.products.bulk_editor.BulkEditorViewService
import com.faire.catalogs.proto.CreateBulkEditorViewRequest
import com.faire.catalogs.proto.CreateBulkEditorViewResponse
import com.faire.catalogs.proto.DeleteBulkEditorViewResponse
import com.faire.catalogs.proto.GetBulkEditorViewsResponse
import com.faire.catalogs.proto.UpdateBulkEditorViewRequest
import com.faire.catalogs.proto.UpdateBulkEditorViewResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.Put
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BulkEditorViewsAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val bulkEditorViewService: BulkEditorViewService,
) : WebAction {

    @Get("/api/catalogs/brand/{brand_token}/bulk-editor-views")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @EndpointPriority(Priority.NORMAL)
    fun getViews(
        @PathParam("brand_token") brandTokenString: String,
    ): GetBulkEditorViewsResponse {
        val brandToken = brandTokenString.toToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()
        return bulkEditorViewService.getViews(brandToken)
    }

    @Post("/api/catalogs/brand/{brand_token}/bulk-editor-views")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @EndpointPriority(Priority.NORMAL)
    @DoNotLogRequest
    fun createView(
        @PathParam("brand_token") brandTokenString: String,
        @RequestBody request: CreateBulkEditorViewRequest,
    ): CreateBulkEditorViewResponse {
        val brandToken = brandTokenString.toToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()
        val name = requireRequestNotNull(request.name) { "Name is required to create a bulk editor view." }
        val columnKeys = requireRequestNotNullOrEmpty(request.columnKeys) { "Column keys are required to create a bulk editor view." }
        return bulkEditorViewService.createView(
            brandToken = brandToken,
            name = name,
            columnKeys = columnKeys.toList(),
        )
    }

    @Put("/api/catalogs/brand/{brand_token}/bulk-editor-views")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @EndpointPriority(Priority.NORMAL)
    @DoNotLogRequest
    fun updateView(
        @PathParam("brand_token") brandTokenString: String,
        @RequestBody request: UpdateBulkEditorViewRequest,
    ): UpdateBulkEditorViewResponse {
        val brandToken = brandTokenString.toToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()
        val updatedName = requireRequestNotNull(request.updatedName) { "Name is required to update a bulk editor view." }
        val updatedColumnKeys =
            requireRequestNotNullOrEmpty(request.updatedColumnKeys) { "Column keys are required to update a bulk editor view." }
        return bulkEditorViewService.updateView(
            brandToken = brandToken,
            token = request.token!!.toToken<BULK_EDITOR_VIEW>(),
            updatedName = updatedName,
            updatedColumnKeys = updatedColumnKeys.toList(),
        )
    }

    @Delete("/api/catalogs/brand/{brand_token}/bulk-editor-views/{view_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @EndpointPriority(Priority.NORMAL)
    fun deleteView(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("view_token") viewTokenString: String,
    ): DeleteBulkEditorViewResponse {
        val brandToken = brandTokenString.toToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()
        bulkEditorViewService.deleteView(
            brandToken = brandToken,
            token = viewTokenString.toToken<BULK_EDITOR_VIEW>(),
        )
        return DeleteBulkEditorViewResponse()
    }
}
