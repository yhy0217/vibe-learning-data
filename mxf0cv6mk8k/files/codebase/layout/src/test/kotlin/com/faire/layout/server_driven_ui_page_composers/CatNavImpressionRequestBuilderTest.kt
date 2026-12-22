package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchBrandsCatNavRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NAVIGATION_PATH = "home_decor"
private const val FILTER_KEY = "maker_minimum:100"
private const val RETAILER_TOKEN = "r_test"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CatNavImpressionRequestBuilderTest {
    @Test
    fun `product request on web uses the web grid container and the requested pagination`() {
        val request = CatNavImpressionRequestBuilder.buildProductRequest(
            navigationPath = NAVIGATION_PATH,
            requestPaginationData = RequestPaginationData(pageNumber = 3L, pageSize = 60L),
            filterKeys = listOf(FILTER_KEY),
            returnRetrievalAndRankingDebugInfo = true,
            requestInformation = requestInformation(isMobileApp = false),
        )

        assertThat(request).isEqualTo(
            ProductFirstCatNavRequest(
                category = NAVIGATION_PATH,
                paginationData = PaginationData(pageNumber = 3L, pageSize = 60L),
                containerName = "marketplace_maker_grid",
                filterKeys = listOf(FILTER_KEY),
                returnRetrievalAndRankingDebugInfo = true,
                returnOnlyNewProducts = false,
            ),
        )
    }

    @Test
    fun `product request defaults to page 1 of 36 without requested pagination`() {
        val request = CatNavImpressionRequestBuilder.buildProductRequest(
            navigationPath = NAVIGATION_PATH,
            requestPaginationData = null,
            filterKeys = listOf(),
            returnRetrievalAndRankingDebugInfo = false,
            requestInformation = null,
        )

        assertThat(request.paginationData).isEqualTo(PaginationData(pageNumber = 1L, pageSize = 36L))
        assertThat(request.containerName).isEqualTo("marketplace_maker_grid")
    }

    @Test
    fun `product request on the iOS app uses the iOS product container`() {
        val request = productRequest(requestInformation(isMobileApp = true, isAndroidApp = false))

        assertThat(request.containerName).isEqualTo("ios_search_results_grid")
    }

    @Test
    fun `product request on the Android app uses the Android product container`() {
        val request = productRequest(requestInformation(isMobileApp = true, isAndroidApp = true))

        assertThat(request.containerName).isEqualTo("android_search_results_grid")
    }

    @Test
    fun `brand request carries the retailer and defaults to page 1 of 36`() {
        val request = CatNavImpressionRequestBuilder.buildBrandRequest(
            navigationPath = NAVIGATION_PATH,
            requestPaginationData = RequestPaginationData(pageNumber = 2L),
            filterKeys = listOf(FILTER_KEY),
            retailerToken = RETAILER_TOKEN,
        )

        assertThat(request).isEqualTo(
            SearchBrandsCatNavRequest(
                navigationPathIdentifier = NAVIGATION_PATH,
                paginationData = PaginationData(pageNumber = 2L, pageSize = 36L),
                filterKeys = listOf(FILTER_KEY),
                retailerToken = RETAILER_TOKEN,
            ),
        )
    }

    private fun productRequest(requestInformation: RequestInformation): ProductFirstCatNavRequest {
        return CatNavImpressionRequestBuilder.buildProductRequest(
            navigationPath = NAVIGATION_PATH,
            requestPaginationData = null,
            filterKeys = listOf(),
            returnRetrievalAndRankingDebugInfo = false,
            requestInformation = requestInformation,
        )
    }

    private fun requestInformation(isMobileApp: Boolean, isAndroidApp: Boolean = false): RequestInformation {
        return mockk {
            every { this@mockk.isMobileApp } returns isMobileApp
            every { this@mockk.isAndroidApp } returns isAndroidApp
        }
    }
}
