package com.faire.layout.category_page

import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse

internal fun RetailerUserTester.categoryPage(
    pathIdentifier: String? = null,
    navigationPath: String? = null,
): CategoryPageLayoutResponse {
    return getCategoryPageLayout(
        CategoryPageLayoutRequest(
            pathIdentifier = pathIdentifier,
            navigationPath = navigationPath,
            pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
        ),
    )
}
