package com.faire.search.value_prop_banner

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.data.Component
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class SearchValuePropBannerHandlerTest {
    private val matchingProvider = mockk<ProgramSearchBannerProvider>()
    private val otherProvider = mockk<ProgramSearchBannerProvider>()
    private val handler = SearchValuePropBannerHandler(
        providers = listOf(matchingProvider, otherProvider),
    )

    private val retailerSessionData = mockk<RetailerSessionData>()

    @Test
    fun `returns banner from first matching provider`() {
        val banner = Component()
        every { matchingProvider.matchesQuery("faire source") } returns true
        every { matchingProvider.shouldShow(any()) } returns true
        every { matchingProvider.buildBanner(any()) } returns listOf(banner)
        every { otherProvider.matchesQuery("faire source") } returns false

        val result = handler.maybeBuildBanner(testContext(query = "faire source"))

        assertThat(result).containsExactly(banner)
    }

    @Test
    fun `skips provider when shouldShow is false`() {
        val banner = Component()
        every { matchingProvider.matchesQuery("faire source") } returns true
        every { matchingProvider.shouldShow(any()) } returns false
        every { otherProvider.matchesQuery("faire source") } returns true
        every { otherProvider.shouldShow(any()) } returns true
        every { otherProvider.buildBanner(any()) } returns listOf(banner)

        val result = handler.maybeBuildBanner(testContext(query = "faire source"))

        assertThat(result).containsExactly(banner)
    }

    @Test
    fun `returns empty list when no provider matches`() {
        every { matchingProvider.matchesQuery("candles") } returns false
        every { otherProvider.matchesQuery("candles") } returns false

        val result = handler.maybeBuildBanner(testContext(query = "candles"))

        assertThat(result).isEmpty()
    }

    private fun testContext(
        query: String = "faire source",
    ): SearchValuePropBannerContext {
        return SearchValuePropBannerContext(
            retailerSessionData = retailerSessionData,
            query = query,
            requestId = "request-id",
            isMobileApp = false,
        )
    }
}
