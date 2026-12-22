package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.env.ConfigVars
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutConfigKey
import com.faire.layout_compiler.ComponentDisplayPage
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILTERED_OUT_PRODUCTS_LOG_KEY = "layout-product-tile-filtered-out"

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)
private val slowLogger = SlowLogger(logger)

@Singleton
internal class ProductTilesFilteredOutMonitor @Inject constructor(
    private val configVars: ConfigVars,
) {
    companion object {
        fun clearThrottlers() {
            slowLogger.clearThrottlers()
        }
    }

    fun record(
        originalCount: Int,
        filteredCount: Int,
        displayPage: ComponentDisplayPage,
        source: ProductTilesFilteredOutSource,
    ) {
        val filteredOutCount = originalCount - filteredCount
        val filteredOutPercentage = if (originalCount > 0) {
            (filteredOutCount.toDouble() / originalCount.toDouble()) * 100
        } else {
            0.0
        }

        LayoutProductTilesWithBrandsProducerMetric.record(
            filteredOutPercentage,
            LayoutProductTilesWithBrandsProducerMetric.Labels.DISPLAY_PAGE.withValue(displayPage),
        )

        if (filteredCount >= originalCount) return

        val threshold = getThreshold(displayPage)
        if (filteredOutPercentage > threshold) {
            slowLogger.warn(
                "$FILTERED_OUT_PRODUCTS_LOG_KEY:${source.name}:${displayPage.name}",
                { "Too many products were filtered out" },
            ) {
                CustomLogDetails.metadata(
                    "threshold" to threshold,
                    "originalCount" to originalCount,
                    "filteredCount" to filteredCount,
                    "filteredOutCount" to filteredOutCount,
                    "filteredOutPercentage" to filteredOutPercentage,
                    "displayPage" to displayPage.name,
                    "source" to source.name,
                )
            }
        }
    }

    private fun getThreshold(displayPage: ComponentDisplayPage): Double {
        // Search and find-similar results are already filtered upstream, so
        // we expect very little additional filtering during enrichment.
        val isSearchSurface = displayPage == ComponentDisplayPage.SEARCH_PAGE ||
            displayPage == ComponentDisplayPage.FIND_SIMILAR_PAGE

        return if (isSearchSurface) {
            configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_SEARCH_SURFACES)
        } else {
            configVars.getDouble(LayoutConfigKey.FILTERED_OUT_PERCENTAGE_THRESHOLD_DEFAULT)
        }
    }
}
