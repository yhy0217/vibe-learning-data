package com.faire.layout.product_page

import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.Component
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Verifies that [ProductPageMiniShopShopAllButtonProducerRecommender.finalAdjustment] delegates to the shared
 * [MiniShopMoreFromBrandGridFillResolver] to determine whether the more-from-brand grid renders above
 * this button, so [ProductPageMoreFromBrandHeaderElementProvider.buildShopAllComponent] can add its own
 * top spacing when the grid is absent (see [ProductPageMiniShopFinalAdjustmentTest], which exhaustively
 * covers the resolver's own logic).
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopShopAllButtonProducerRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val mockSettings = mockk<Settings>(relaxed = true)
    private val requestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val headerProvider = mockk<ProductPageMoreFromBrandHeaderElementProvider> {
        every { buildShopAllComponent(any(), any(), any(), any()) } returns Component()
    }

    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()

    private val recommender = ProductPageMiniShopShopAllButtonProducerRecommender(
        productPageMoreFromBrandHeaderElementProvider = headerProvider,
        actionScopedRequestInformation = requestInformation,
        settings = mockSettings,
        layoutPlanProvider = layoutPlanProvider,
    )

    @Test
    fun `treatment shop all keeps grid spacing when layout plan has a grid`() {
        val buyModeTreatment = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )
        val ownData = shopAllButtonData(buyModeTreatment)

        val result = recommender.finalAdjustment(makeContext(), ownData, listOf(ownData))

        assertThat(result.hasGrid).isTrue()
        BuyModePdpExposureAssertions.assertAssignedOnView(recommender.convert(makeContext(), result, TileBatch.EMPTY).single())
    }

    @Test
    fun `missing treatment preserves legacy Shop All without Buy Mode exposure`() {
        val context = makeContext()
        every { context.sessionData } returns FakeRetailerSessionData("r_123".toToken())
        every { mockSettings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns true

        val data = recommender.produces(context, buyModeTreatment = null) as ProductPageMiniShopShopAllButtonData

        assertThat(data.buyModeTreatment).isEqualTo(BuyModePdpTreatment.Ineligible)
        assertThat(recommender.convert(context, data, TileBatch.EMPTY).single().onView).isEmpty()
    }

    @Test
    fun `finalAdjustment sets hasGrid true when layout plan has a grid`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )
        val ownData = shopAllButtonData()

        val result = recommender.finalAdjustment(
            context = makeContext(),
            ownData = ownData,
            allRecommenderData = listOf(ownData),
        )

        assertThat(result.hasGrid).isTrue()
    }

    @Test
    fun `finalAdjustment sets hasGrid false when layout plan has no grid`() {
        every { layoutPlanProvider.get(any(), any()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = false,
            showBrandHeader = true,
        )
        val ownData = shopAllButtonData()

        val result = recommender.finalAdjustment(
            context = makeContext(),
            ownData = ownData,
            allRecommenderData = listOf(ownData),
        )

        assertThat(result.hasGrid).isFalse()
    }

    private fun makeContext(): LayoutCompilerContext = mockk {
        every { layoutCompiler } returns null
        every { brand } returns LayoutBrand(token = "b_123")
        every { identifier } returns "p_456"
        every { requestId } returns "test-request-id"
        every { sessionData } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }
        every { request } returns ProductPageLayoutRequest()
    }

    private fun shopAllButtonData(buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible): ProductPageMiniShopShopAllButtonData = ProductPageMiniShopShopAllButtonData(
        buyModeTreatment = buyModeTreatment,
        recommenderClassName = recommender.getRecommenderClassName(),
        brandToken = "b_123",
        productToken = "p_456",
        requestId = "test-request-id",
        isMobileApp = true,
    )
}
