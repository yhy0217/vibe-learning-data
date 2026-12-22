package com.faire.layout.actions

import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.proto.data.Component
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.Tile
import com.faire.search.LayoutSDUISearchPageMetric
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_IDENTIFIER
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_OS
import com.faire.search.LayoutSDUISearchPageMetric.Labels.ERROR_STAGE
import com.faire.search.LayoutSDUISearchPageMetric.Labels.PATH

internal fun GetSearchPageSDUIFilteredComponentsResponse.mainGridProductComponents(): List<Component> {
    return layoutComponents!!.components.filter { it.tileWrapperComponent?.tile?.productWithBrandInfoTile != null }
}

internal fun GetSearchPageSDUIFilteredComponentsResponse.irrelevanceProductComponents(): List<Tile> {
    return layoutComponents!!.components
        .single { it.loggingData?.componentName == ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name }
        .carouselComponent!!
        .tiles
}

internal fun GetSearchPageSDUIFilteredComponentsResponse.brandProductComponents(): List<Component> {
    return aboveFilterBarLayoutComponents!!.components.filter { it.tileWrapperComponent?.tile?.productTile != null }
}

internal fun assertNoErrorMetrics() {
    assertThatMetric(LayoutSDUISearchPageMetric).withLabels(
        ERROR_STAGE.withAnyValue,
        APP_OS.withAnyValue,
        APP_IDENTIFIER.withAnyValue,
        PATH.withAnyValue,
    ).recordedNoMetrics()
}
