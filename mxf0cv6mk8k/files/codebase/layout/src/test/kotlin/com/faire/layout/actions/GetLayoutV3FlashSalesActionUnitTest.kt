package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.FlashSalesPageFetcher
import com.faire.proto.data.FlashSalesSearchRequest.FlashSalesSearchSource
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersResponse
import com.faire.proto.data.ViewLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FLASH_SALES)
internal class GetLayoutV3FlashSalesActionUnitTest {

    private val mockFlashSalesPageFetcher = mockk<FlashSalesPageFetcher>()
    private lateinit var action: GetLayoutV3FlashSalesAction

    @BeforeEach
    fun setUp() {
        action = GetLayoutV3FlashSalesAction(
            flashSalesPageFetcher = mockFlashSalesPageFetcher,
        )
    }

    @Test
    fun `getFlashSalesViewLayout returns view layout from fetcher`() {
        val mockViewLayout = mockk<ViewLayout>()
        every { mockFlashSalesPageFetcher.getViewLayout(query = null, source = null) } returns mockViewLayout

        val result = action.getFlashSalesViewLayout(query = null, source = null)

        assertThat(result.viewLayout).isEqualTo(mockViewLayout)
    }

    @Test
    fun `getFlashSalesViewLayout forwards query parameter to fetcher`() {
        val mockViewLayout = mockk<ViewLayout>()
        val query = "candles"
        every { mockFlashSalesPageFetcher.getViewLayout(query = query, source = null) } returns mockViewLayout

        val result = action.getFlashSalesViewLayout(query = query, source = null)

        assertThat(result.viewLayout).isEqualTo(mockViewLayout)
    }

    @Test
    fun `getFlashSalesViewLayout forwards source parameter to fetcher`() {
        val mockViewLayout = mockk<ViewLayout>()
        every {
            mockFlashSalesPageFetcher.getViewLayout(query = null, source = FlashSalesSearchSource.SEASONAL_SALE)
        } returns mockViewLayout

        val result = action.getFlashSalesViewLayout(query = null, source = FlashSalesSearchSource.SEASONAL_SALE)

        assertThat(result.viewLayout).isEqualTo(mockViewLayout)
    }

    @Test
    fun `getFlashSalesFilteredComponents returns response from fetcher`() {
        val request = mockk<GetFlashSalesPageSDUIFilteredComponentsRequest>()
        val expectedResponse = mockk<GetFlashSalesPageSDUIFilteredComponentsResponse>()
        every { mockFlashSalesPageFetcher.getFilteredComponents(request) } returns expectedResponse

        val result = action.getFlashSalesFilteredComponents(request)

        assertThat(result).isEqualTo(expectedResponse)
    }

    @Test
    fun `getFlashSalesFilterSections returns response from fetcher`() {
        val request = mockk<GetFlashSalesPageSDUIFiltersRequest>()
        val expectedResponse = mockk<GetFlashSalesPageSDUIFiltersResponse>()
        every { mockFlashSalesPageFetcher.getFilters(request) } returns expectedResponse

        val result = action.getFlashSalesFilterSections(request)

        assertThat(result).isEqualTo(expectedResponse)
    }
}
