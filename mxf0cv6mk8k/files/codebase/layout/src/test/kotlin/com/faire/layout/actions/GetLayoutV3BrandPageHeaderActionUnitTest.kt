package com.faire.layout.actions

import com.faire.brand_page.LayoutBrandPageHeaderProducerGraph
import com.faire.brand_page.LayoutBrandPageHeaderWithPromoCardsProducerGraph
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class GetLayoutV3BrandPageHeaderActionUnitTest {
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val sessionData = mockk<SessionData>()
    private val headerGraph = mockk<LayoutBrandPageHeaderProducerGraph>()
    private val headerWithPromoCardsGraph = mockk<LayoutBrandPageHeaderWithPromoCardsProducerGraph>()

    private val brandToken = Token.generate<BRAND>()
    private val preFoldHeader = BrandViewHeaderResponse(brandName = "pre-fold")
    private val foldedHeader = BrandViewHeaderResponse(brandName = "folded")

    private lateinit var action: GetLayoutV3BrandPageHeaderAction

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionData.retailerToken } returns null
        every { headerGraph.getHeader(brandToken) } returns preFoldHeader
        every { headerWithPromoCardsGraph.getHeader(brandToken) } returns foldedHeader

        action = GetLayoutV3BrandPageHeaderAction(
            settings = settings,
            sessionDataProvider = sessionDataProvider,
            layoutBrandPageHeaderProducerGraph = headerGraph,
            layoutBrandPageHeaderWithPromoCardsProducerGraph = headerWithPromoCardsGraph,
        )
    }

    @Test
    fun `a logged-out request is served by the pre-fold graph`() {
        every { sessionData.brandOrEditAsBrandToken } returns null

        assertThat(action.apiGetBrandPageHeader(brandToken)).isEqualTo(preFoldHeader)
    }

    @Test
    fun `a brand session is served by the folded graph`() {
        every { sessionData.brandOrEditAsBrandToken } returns Token.generate<BRAND>()

        assertThat(action.apiGetBrandPageHeader(brandToken)).isEqualTo(foldedHeader)
    }
}
