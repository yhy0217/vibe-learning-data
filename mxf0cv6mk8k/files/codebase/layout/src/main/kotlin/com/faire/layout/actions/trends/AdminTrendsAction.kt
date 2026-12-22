package com.faire.layout.actions.trends

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.persistence.TrendQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.AdminTrendResponse
import com.faire.proto.data.CreateOrUpdateTrendRequest
import com.faire.proto.data.DeleteTrendResponse
import com.faire.proto.data.ListTrendsRequest
import com.faire.proto.data.ListTrendsResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.trends.TrendManager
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
internal class AdminTrendsAction @Inject constructor(
    private val trendManager: TrendManager,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction {

    @Post("/api/admin/trends/list")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun listTrends(
        @RequestBody request: ListTrendsRequest,
    ): ListTrendsResponse {
        return transactor.callReplicaReadOnly { session ->
            val trendsWithPaginationData = TrendQueries.getWithPaginationData(
                session = session,
                paginationData = request.paginationData ?: RequestPaginationData(pageSize = 25, pageNumber = 1),
                sortOrder = SortOrder.DESC,
                sortColumnName = "updatedAt",
            ) { it.addEq("isActive", true) }
            ListTrendsResponse(
                trends = trendsWithPaginationData.results.map { wireAdapter.toWire(it) },
                paginationData = trendsWithPaginationData.paginationData,
            )
        }
    }

    @Post("/api/admin/trends")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun createTrend(
        @RequestBody request: CreateOrUpdateTrendRequest,
    ): AdminTrendResponse {
        val trend = request.trend ?: throw IllegalArgumentException("Trend is required")
        val createdTrend = trendManager.createTrend(trend)
        return AdminTrendResponse(
            trend = createdTrend,
        )
    }

    @Get("/api/admin/trends/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    fun getTrend(
        @PathParam("token") token: Token<TREND>,
    ): AdminTrendResponse {
        return transactor.callReplicaReadOnly { session ->
            val trend = TrendQueries.findActiveByToken(
                session = session,
                token = token,
            )
            AdminTrendResponse(
                trend = trend?.let { wireAdapter.toWire(it) },
            )
        }
    }

    @Post("/api/admin/trends/{token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    @LogRequest
    fun updateTrend(
        @PathParam("token") token: Token<TREND>,
        @RequestBody request: CreateOrUpdateTrendRequest,
    ): AdminTrendResponse {
        val trend = request.trend ?: throw IllegalArgumentException("Trend is required")
        val updatedTrend = trendManager.updateTrend(token, trend)
        return AdminTrendResponse(
            trend = updatedTrend,
        )
    }

    @Delete("/api/admin/trends/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_TRENDS_AND_FORECAST])
    fun deleteTrend(
        @PathParam("token") token: Token<TREND>,
    ): DeleteTrendResponse {
        val isSuccess = trendManager.deleteTrend(token)
        return DeleteTrendResponse(
            isSuccess = isSuccess,
        )
    }
}
