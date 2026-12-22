package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.HomepageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ViewLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RealHomepageLayoutFetcherTest {
    private val homepageLayoutCompiler = mockk<HomepageLayoutCompiler>()
    private val marketsHomepageLayoutCompiler = mockk<MarketsHomepageLayoutCompiler>()

    private val fetcher = RealHomepageLayoutFetcher(
        homepageLayoutCompiler = homepageLayoutCompiler,
        marketsHomepageLayoutCompiler = marketsHomepageLayoutCompiler,
    )

    private val homepageViewLayout = ViewLayout()
    private val marketsViewLayout = ViewLayout()

    @BeforeEach
    fun setUp() {
        every {
            homepageLayoutCompiler.getSDUIPage(
                identifier = any(),
                request = any<HomepageLayoutRequest>(),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = any(),
                enableSyncRegenerate = any(),
            )
        } returns homepageViewLayout

        every {
            marketsHomepageLayoutCompiler.getSDUIPage(
                identifier = any(),
                request = any<HomepageLayoutRequest>(),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = any(),
                enableSyncRegenerate = any(),
            )
        } returns marketsViewLayout
    }

    @Test
    fun `getSDUIPage routes market homepage to markets homepage compiler`() {
        val result = fetcher.getSDUIPage(
            identifier = "re_test",
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
        )

        assertThat(result).isSameAs(marketsViewLayout)
    }

    @Test
    fun `getSDUIPage asks the homepage compiler for debug info when requested`() {
        val debugViewLayout = ViewLayout()
        every {
            homepageLayoutCompiler.getSDUIPage(
                identifier = "re_test",
                request = HomepageLayoutRequest(returnRetrievalAndRankingDebugInfo = true),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = any(),
                enableSyncRegenerate = any(),
            )
        } returns debugViewLayout

        val result = fetcher.getSDUIPage(identifier = "re_test", returnRetrievalAndRankingDebugInfo = true)

        assertThat(result).isSameAs(debugViewLayout)
    }

    @Test
    fun `getSDUIPage does not ask for debug info by default`() {
        val debugViewLayout = ViewLayout()
        every {
            homepageLayoutCompiler.getSDUIPage(
                identifier = "re_test",
                request = HomepageLayoutRequest(returnRetrievalAndRankingDebugInfo = true),
                secondaryIdentifier = any(),
                defaultContainerTileLimit = any(),
                enableSyncRegenerate = any(),
            )
        } returns debugViewLayout

        assertThat(fetcher.getSDUIPage(identifier = "re_test")).isSameAs(homepageViewLayout)
    }
}
