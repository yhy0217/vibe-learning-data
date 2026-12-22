package com.faire.reorder_hub.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ResponsiveSpacing
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ReorderHubFlowLayoutSpacing(
    val rowSpacing: ResponsiveSpacing,
    val columnSpacing: ResponsiveSpacing,
)

@Singleton
internal class FlowLayoutProducer @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): ReorderHubFlowLayoutSpacing {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val isGridImmersionEnabled = isMobileApp && retailerSessionData != null &&
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)

        return ReorderHubFlowLayoutSpacing(
            rowSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
            columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
        )
    }
}
