package com.faire.layout.product_page

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val GRID_SIZE_OVERRIDE = 7

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class MiniShopGridTargetTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>(relaxed = true)
    private val gridTarget = MiniShopGridTarget(settings = settings)

    @Test
    fun `defaults to the standard grid size`() {
        stubRedesign(enabled = false)

        assertThat(gridTarget.size(makeContext())).isEqualTo(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
    }

    @Test
    fun `uses the redesign grid size on web when the PDP redesign is on`() {
        stubRedesign(enabled = true)

        assertThat(gridTarget.size(makeContext())).isEqualTo(PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS)
    }

    @Test
    fun `keeps the standard grid size on the apps when the PDP redesign is on`() {
        stubRedesign(enabled = true)

        assertThat(gridTarget.size(makeContext(isIosApp = true))).isEqualTo(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        assertThat(gridTarget.size(makeContext(isAndroidApp = true)))
            .isEqualTo(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
    }

    @Test
    fun `keeps the standard grid size logged out`() {
        stubRedesign(enabled = true)

        assertThat(gridTarget.size(makeContext(hasRetailerSession = false)))
            .isEqualTo(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
    }

    @Test
    fun `the request's maxResultsForGrid overrides the default`() {
        stubRedesign(enabled = true)

        assertThat(gridTarget.size(makeContext(maxResultsForGrid = GRID_SIZE_OVERRIDE))).isEqualTo(GRID_SIZE_OVERRIDE)
    }

    private fun stubRedesign(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns enabled
    }

    private fun makeContext(
        maxResultsForGrid: Int? = null,
        isIosApp: Boolean = false,
        isAndroidApp: Boolean = false,
        hasRetailerSession: Boolean = true,
    ): LayoutCompilerContext = mockk {
        every { request } returns ProductPageLayoutRequest(maxResultsForGrid = maxResultsForGrid)
        every { requestInformation.isIosApp } returns isIosApp
        every { requestInformation.isAndroidApp } returns isAndroidApp
        every { sessionData } returns mockk(relaxed = true) {
            every { retailerToken } returns if (hasRetailerSession) "r_123".toToken() else null
        }
    }
}
