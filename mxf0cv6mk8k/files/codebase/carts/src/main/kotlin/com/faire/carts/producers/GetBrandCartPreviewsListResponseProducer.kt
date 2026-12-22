package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.BrandCartDetailsComparisonCompleted
import com.faire.carts.producers.qualifiers.InsiderTrialCartBanner
import com.faire.carts.producers.qualifiers.PromoAlertBanner
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartPreview
import com.faire.proto.carts.CartPromoAlertBanner
import com.faire.proto.carts.CartRetailerCoachBanner
import com.faire.proto.carts.GetBrandCartPreviewsListResponse
import com.faire.proto.data.FilterSection
import com.faire.proto.data.InformationMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GetBrandCartPreviewsListResponseProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        brandCartsPreviews: List<BrandCartPreview>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        filterSections: List<FilterSection>,
        @InsiderTrialCartBanner insiderBanner: InformationMessage?,
        retailerCoachBanner: CartRetailerCoachBanner?,
        @PromoAlertBanner promoAlertBanner: CartPromoAlertBanner?,
        // We want to block the response on the completing the comparison, but we have nothing to do with the result
        @Suppress("UNUSED_PARAMETER") @BrandCartDetailsComparisonCompleted brandCartDetailsComparisonCompleted: Boolean,
    ): GetBrandCartPreviewsListResponse {
        return GetBrandCartPreviewsListResponse(
            cartToken = validatedGetCartRequest.cartToken.id,
            brandCarts = brandCartsPreviews,
            filterSections = filterSections,
            cursor = paginatedBrandCartsData.nextCursor,
            insiderBanner = if (retailerCoachBanner != null) null else insiderBanner,
            retailerCoachBanner = retailerCoachBanner,
            promoAlertBanner = if (retailerCoachBanner != null) null else promoAlertBanner,
        )
    }
}
