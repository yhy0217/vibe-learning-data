package com.faire.catalogs.web_bridge.search

import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest.WebBridgeProductSortBy
import com.faire.catalogs.web_bridge.service.search.WebBridgeProductSortByResolver.resolve
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductSortBy as EsSortBy

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductSortByResolverTest {

    @Test
    fun `resolve maps TITLE_ASC`() {
        assertThat(resolve(WebBridgeProductSortBy.TITLE_ASC)).isEqualTo(EsSortBy.TITLE_ASC)
    }

    @Test
    fun `resolve maps TITLE_DESC`() {
        assertThat(resolve(WebBridgeProductSortBy.TITLE_DESC)).isEqualTo(EsSortBy.TITLE_DESC)
    }

    @Test
    fun `resolve maps BEST_SELLER_FIRST`() {
        assertThat(resolve(WebBridgeProductSortBy.BEST_SELLER_FIRST)).isEqualTo(EsSortBy.BEST_SELLER_FIRST)
    }

    @Test
    fun `resolve maps NEWEST_FIRST`() {
        assertThat(resolve(WebBridgeProductSortBy.NEWEST_FIRST)).isEqualTo(EsSortBy.NEWEST_FIRST)
    }

    @Test
    fun `resolve maps CONFIDENCE_DESC`() {
        assertThat(resolve(WebBridgeProductSortBy.CONFIDENCE_DESC)).isEqualTo(EsSortBy.CONFIDENCE_DESC)
    }

    @Test
    fun `resolve maps RTL_RANKING_ASC`() {
        assertThat(resolve(WebBridgeProductSortBy.RTL_RANKING_ASC)).isEqualTo(EsSortBy.RTL_RANKING_ASC)
    }

    @Test
    fun `resolve maps MOST_RELEVANT`() {
        assertThat(resolve(WebBridgeProductSortBy.MOST_RELEVANT)).isEqualTo(EsSortBy.MOST_RELEVANT)
    }

    @Test
    fun `resolve maps SCRAPED_AT_ASC`() {
        assertThat(resolve(WebBridgeProductSortBy.SCRAPED_AT_ASC)).isEqualTo(EsSortBy.SCRAPED_AT_ASC)
    }

    @Test
    fun `resolve maps SCRAPED_AT_DESC`() {
        assertThat(resolve(WebBridgeProductSortBy.SCRAPED_AT_DESC)).isEqualTo(EsSortBy.SCRAPED_AT_DESC)
    }

    @Test
    fun `resolve defaults WEB_BRIDGE_PRODUCT_SORT_BY_UNKNOWN to RTL_RANKING_ASC`() {
        assertThat(resolve(WebBridgeProductSortBy.WEB_BRIDGE_PRODUCT_SORT_BY_UNKNOWN)).isEqualTo(EsSortBy.RTL_RANKING_ASC)
    }

    @Test
    fun `resolve defaults null to RTL_RANKING_ASC`() {
        assertThat(resolve(null)).isEqualTo(EsSortBy.RTL_RANKING_ASC)
    }
}
