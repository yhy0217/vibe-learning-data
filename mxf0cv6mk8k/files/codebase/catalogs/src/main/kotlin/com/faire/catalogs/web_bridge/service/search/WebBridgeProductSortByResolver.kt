package com.faire.catalogs.web_bridge.service.search

import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest.WebBridgeProductSortBy
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductSortBy as EsSortBy

internal object WebBridgeProductSortByResolver {
    fun resolve(sortBy: WebBridgeProductSortBy?): EsSortBy {
        return when (sortBy) {
            WebBridgeProductSortBy.TITLE_ASC -> EsSortBy.TITLE_ASC
            WebBridgeProductSortBy.TITLE_DESC -> EsSortBy.TITLE_DESC
            WebBridgeProductSortBy.BEST_SELLER_FIRST -> EsSortBy.BEST_SELLER_FIRST
            WebBridgeProductSortBy.NEWEST_FIRST -> EsSortBy.NEWEST_FIRST
            WebBridgeProductSortBy.CONFIDENCE_DESC -> EsSortBy.CONFIDENCE_DESC
            WebBridgeProductSortBy.RTL_RANKING_ASC -> EsSortBy.RTL_RANKING_ASC
            WebBridgeProductSortBy.MOST_RELEVANT -> EsSortBy.MOST_RELEVANT
            WebBridgeProductSortBy.SCRAPED_AT_ASC -> EsSortBy.SCRAPED_AT_ASC
            WebBridgeProductSortBy.SCRAPED_AT_DESC -> EsSortBy.SCRAPED_AT_DESC
            WebBridgeProductSortBy.WEB_BRIDGE_PRODUCT_SORT_BY_UNKNOWN, null -> EsSortBy.RTL_RANKING_ASC
        }
    }
}
