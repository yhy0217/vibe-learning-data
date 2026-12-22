package com.faire.seo.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse.FilteredProductGrid
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class FilteredProductGridsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @Batched(1) relatedFilterKeys: List<String>,
        @FilterSectionTitle filterSectionTitles: Map<String, String?>,
        @ProductGridCtaLink productGridCtaLinks: Map<String, String?>,
        filterKeyToProductTileMap: Map<String, LeanProductTilesWithBrands>,
    ): List<FilteredProductGrid> {
        return relatedFilterKeys.mapNotNull { filterKey ->
            buildFilteredProductGrid(
                filterSectionTitles[filterKey],
                productGridCtaLinks[filterKey],
                filterKeyToProductTileMap[filterKey],
                filterKey,
            )
        }
    }

    private fun buildFilteredProductGrid(
        productGridTitle: String?,
        productGridCtaLink: String?,
        productTilesWithBrands: LeanProductTilesWithBrands?,
        filterKey: String,
    ): FilteredProductGrid? {
        return if (
            !productGridTitle.isNullOrBlank()
            && !productGridCtaLink.isNullOrBlank()
            && productTilesWithBrands?.products?.get(LegacyRenderingConfig.DISCOVER)?.isNotEmpty() == true
        ) {
            FilteredProductGrid(
                title = productGridTitle,
                ctaLink = productGridCtaLink,
                productTiles = productTilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty(),
                brandByToken = productTilesWithBrands.brands,
                filterKey = filterKey,
            )
        } else {
            null
        }
    }
}
