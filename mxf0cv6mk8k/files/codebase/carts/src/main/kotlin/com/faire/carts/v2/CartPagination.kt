package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

/**
 * Pagination logic for the cart page.
 */
internal object CartPagination {
    data class PageInfo(
        val brandTokens: Set<Token<BRAND>>,
        val pageCount: Long,
    )

    data class BrandCartInfo(
        val brandToken: Token<BRAND>,
        val itemCount: Long,
    )

    fun getCartPage(
        brandCartInfos: List<BrandCartInfo>,
        pageNumber: Long,
        cartItemsPerPage: Long,
    ): PageInfo {
        var currentPageNum = 1L
        var currentNumCartItemsInPage = 0L

        val brandTokensInTargetPage = mutableSetOf<Token<BRAND>>()
        for (brandCartData in brandCartInfos) {
            if (
                currentNumCartItemsInPage + brandCartData.itemCount > cartItemsPerPage &&
                currentNumCartItemsInPage != 0L
            ) {
                currentNumCartItemsInPage = 0
                currentPageNum += 1
            }

            // only add to list if we are on the target page number
            if (currentPageNum == pageNumber) {
                brandTokensInTargetPage.add(brandCartData.brandToken)
            }
            currentNumCartItemsInPage += brandCartData.itemCount
        }

        return PageInfo(
            brandTokens = brandTokensInTargetPage,
            pageCount = if (currentNumCartItemsInPage == 0L) currentPageNum - 1 else currentPageNum,
        )
    }
}
