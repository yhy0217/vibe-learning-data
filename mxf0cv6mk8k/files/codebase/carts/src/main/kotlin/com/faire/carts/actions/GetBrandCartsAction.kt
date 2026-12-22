package com.faire.carts.actions

import com.faire.api.DarkReads
import com.faire.api.NotFoundException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.SourceValues.CART_LIST
import com.faire.carts.producers.BrandCartDetailsDiscrepancyCheckConfig.Disabled
import com.faire.carts.producers.BrandCartDetailsDiscrepancyCheckConfig.Enabled
import com.faire.carts.producers.GetBrandCartPreviewsListResponseProducerGraph
import com.faire.carts.sessions.CurrentSessionInfo
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CriticalUserJourney.ADD_TO_CART
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.protos.flatSubOptions
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.EventRecorder
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.GetBrandCartPreviewsListResponse
import com.faire.proto.data.RecordClientEventRequest
import com.faire.proto.data.UserRole.RETAILER
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

private val logger = Logger.getLogger(CART)

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class GetBrandCartsAction @Inject constructor(
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val getBrandCartPreviewsListResponseProducerGraph: GetBrandCartPreviewsListResponseProducerGraph,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val settings: Settings,
    private val eventRecorder: EventRecorder,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Get("/api/v2/carts/brand-carts")
    @DarkReads
    @TagCriticalUserJourney([ADD_TO_CART])
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    fun getBrandCarts(
        @QueryParam("filter_brand_carts_by_keys") filterBrandCartsByKeys: List<String>?,
        @QueryParam("cursor") cursor: String?,
        @QueryParam("max_results") maxResults: Int?,
        @QueryParam("query") query: String?,
    ): GetBrandCartPreviewsListResponse {
        val retailerSessionInfo = try {
            (currentSessionInfoProvider.getOrThrow() as? RetailerSessionInfo)
                ?: return GetBrandCartPreviewsListResponse()
        } catch (e: NotFoundException) {
            logger.error(e, "Retailer not found")
            return GetBrandCartPreviewsListResponse()
        }

        val validatedGetCartRequest = getCartRequestValidator.validatePaginatedBrandCartsRequest(
            retailerSessionInfo = retailerSessionInfo,
            filterBrandCartsByKeys = filterBrandCartsByKeys,
            cursor = cursor,
            maxResults = maxResults,
            query = query,
        ) ?: return GetBrandCartPreviewsListResponse()

        val enableDarkReads = settings.get(LoggingMdc.rootOperationIdOrNew(), ENABLE_BRAND_CART_DETAILS_DARK_READ_COMPARISON_260211)
        val discrepancyCheckMode = if (enableDarkReads) Enabled(source = CART_LIST, logDiscrepancies = true) else Disabled

        val response = getBrandCartPreviewsListResponseProducerGraph.produce(
            cartRetailer = retailerSessionInfo.retailer,
            validatedGetCartRequest = validatedGetCartRequest,
            discrepancyCheckMode = discrepancyCheckMode,
        )

        recordFirstPageFiltersAndQuery(cursor, filterBrandCartsByKeys, query, response)

        return response
    }

    private fun recordFirstPageFiltersAndQuery(
        cursor: String?,
        filterBrandCartsByKeys: List<String>?,
        query: String?,
        response: GetBrandCartPreviewsListResponse,
    ) {
        // only record for first page
        if (cursor != null) return
        val sessionData = sessionDataProvider.get() ?: return

        val responseFilterOptionKeys = response.filterSections
            .flatMap { it.options }
            .flatSubOptions()
            .mapNotNull { it.key }
            .joinToString(",")

        eventRecorder.recordPeteEvent(
            sessionData = sessionData,
            request = RecordClientEventRequest(
                eventKey = BRAND_CARTS_REQUEST_EVENT_KEY,
                parameterTokens = listOf(
                    filterBrandCartsByKeys?.joinToString(",").orEmpty(),
                    query.orEmpty(),
                    responseFilterOptionKeys,
                ),
            ),
            clientInitiated = false,
        )
    }

    companion object {
        const val BRAND_CARTS_REQUEST_EVENT_KEY = "cart-brand_carts_request-action_category_unknown"
    }
}
