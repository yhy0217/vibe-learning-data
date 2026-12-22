package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.browse_landing_page.BrowseTabTopGridInsightImageResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class BrowseTabTopGridBrandUpdatesImage

/**
 * Fetches the retailer's Brand Updates tile image as its own producer graph node. Fetches nothing
 * unless the top grid renders that tile and its insights are produced in the graph.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTopGridBrandUpdatesImageProducer @Inject constructor(
    private val browseTabTopGridInsightImageResolver: BrowseTabTopGridInsightImageResolver,
) : Producer {
    @Produces
    fun produces(topGridEntries: Result<BrowseTabTopGridEntries?>): Image? {
        val entries = topGridEntries.getOrNull()
        if (entries == null || !entries.producesInsightFor(BRAND_UPDATES_IDENTIFIER)) return null
        return browseTabTopGridInsightImageResolver.brandUpdatesImage(entries.retailerToken)
    }
}
