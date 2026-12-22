package com.faire.layout.brand_page

internal fun feedGate(
    catalogTotal: Long,
    pageNumber: Int = 1,
    pageSize: Int = 60,
): BrandPageCarouselGate.FeedPlan {
    return BrandPageCarouselGate.FeedPlan(
        BrandPageFeedPlacement.plan(catalogTotal = catalogTotal, pageNumber = pageNumber, pageSize = pageSize),
    )
}
