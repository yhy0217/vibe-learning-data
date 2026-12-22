package com.faire.layout.actions.trends

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.persistence.FaireForecastQueries
import com.faire.layout.services.FaireForecastManager
import com.faire.persistence.Transactor
import com.faire.proto.data.AdminFaireForecastResponse
import com.faire.proto.data.CreateOrUpdateFaireForecastRequest
import com.faire.proto.data.DeleteFaireForecastResponse
import com.faire.proto.data.ListFaireForecastsRequest
import com.faire.proto.data.ListFaireForecastsResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TRENDS)
@OpenForTesting
internal class AdminFaireForecastAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val faireForecastManager: FaireForecastManager,
) : WebAction {

    @Post("/api/admin/faire-forecasts/list")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun listForecasts(
        @RequestBody request: ListFaireForecastsRequest,
    ): ListFaireForecastsResponse {
        return transactor.callReplicaReadOnly { session ->
            val forecastsWithPaginationData = FaireForecastQueries.getWithPaginationData(
                session = session,
                paginationData = request.paginationData ?: RequestPaginationData(pageSize = 25, pageNumber = 1),
                sortOrder = SortOrder.DESC,
                sortColumnName = "updatedAt",
            ) { it.addEq("deleted", false) }
            ListFaireForecastsResponse(
                forecasts = forecastsWithPaginationData.results.map { wireAdapter.toWire(it) },
                paginationData = forecastsWithPaginationData.paginationData,
            )
        }
    }

    @Post("/api/admin/faire-forecasts")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun createForecast(
        @RequestBody request: CreateOrUpdateFaireForecastRequest,
    ): AdminFaireForecastResponse {
        val createdForecast = faireForecastManager.createForecast(request)
        return AdminFaireForecastResponse(
            forecast = createdForecast,
        )
    }

    @Get("/api/admin/faire-forecasts/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    fun getForecast(
        @PathParam("token") token: Token<FAIRE_FORECAST>,
    ): AdminFaireForecastResponse {
        return transactor.callReplicaReadOnly { session ->
            val forecast = FaireForecastQueries.findActiveByToken(
                session = session,
                token = token,
            )
            AdminFaireForecastResponse(
                forecast = forecast?.let { wireAdapter.toWire(it) },
            )
        }
    }

    @Post("/api/admin/faire-forecasts/{token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun updateForecast(
        @PathParam("token") token: Token<FAIRE_FORECAST>,
        @RequestBody request: CreateOrUpdateFaireForecastRequest,
    ): AdminFaireForecastResponse {
        val updatedForecast = faireForecastManager.updateForecast(token, request)
        return AdminFaireForecastResponse(
            forecast = updatedForecast,
        )
    }

    @Delete("/api/admin/faire-forecasts/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    fun deleteForecast(
        @PathParam("token") token: Token<FAIRE_FORECAST>,
    ): DeleteFaireForecastResponse {
        val isSuccess = faireForecastManager.deleteForecast(token)
        return DeleteFaireForecastResponse(
            isSuccess = isSuccess,
        )
    }
}
