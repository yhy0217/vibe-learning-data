package com.faire.layout.brand_page.producers

import com.faire.core.session.RequestInformation
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.search.filters.SearchFilterKeys.ALL_PRODUCTS_KEY
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
internal class GatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize?,
        @PageNumber pageNumber: Long,
        @SearchQuery query: String?,
        @FilterKeys filterKeys: List<String>,
        surface: Surface?,
        pageTemplates: BrandPageGridPageTemplates,
        requestInformation: RequestInformation,
    ): BrandPageGridGates {
        val isAllProductsTab = filterKeys
            .filter { it.startsWith(CATEGORY_KEY_PREFIX) }
            .all { it == ALL_PRODUCTS_KEY }
        val showNavCarousel = pageTemplates.isNavUxTreatment &&
            clientSize == GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE &&
            !requestInformation.isMobileApp &&
            pageNumber == 1L &&
            query.isNullOrBlank() &&
            surface == Surface.LANDING &&
            isAllProductsTab

        return BrandPageGridGates(showNavCarousel = showNavCarousel)
    }

    data class BrandPageGridGates(val showNavCarousel: Boolean)
}
