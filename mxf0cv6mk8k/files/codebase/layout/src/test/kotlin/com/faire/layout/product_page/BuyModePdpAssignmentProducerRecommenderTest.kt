package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BuyModePdpAssignmentProducerRecommenderTest {
    private val recommender = BuyModePdpAssignmentProducerRecommender()
    private val context = UnimplementedLayoutCompilerContext().setRequest(ProductPageLayoutRequest(isSDUI = true))

    @ParameterizedTest
    @EnumSource(value = MiniShopExposureCase::class, names = ["INELIGIBLE", "UNKNOWN"])
    fun `ineligible retailers and unknown journeys produce no assignment`(case: MiniShopExposureCase) {
        assertThat(recommender.produces(context, case.treatment)).isNull()
    }

    @ParameterizedTest
    @EnumSource(value = MiniShopExposureCase::class, names = ["CONTROL", "KNOWN"])
    fun `eligible known journeys assign without depending on the header`(case: MiniShopExposureCase) {
        val data = recommender.produces(context, case.treatment) as BuyModePdpAssignmentData
        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        with(component) {
            assertThat(onView).containsExactly(
                Action(assignSetting = AssignSettingAction(settingName = PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)),
            )
            assertThat(spacerComponent!!.verticalSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(viewports).isEmpty()
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent).isNull()
        }
        BuyModePdpExposureAssertions.assertAssignedOnView(component)
    }

    @Test
    fun `missing treatment produces no assignment`() {
        assertThat(recommender.produces(context, buyModeTreatment = null)).isNull()
    }

    @Test
    fun `unknown control journey produces no assignment`() {
        val treatment = BuyModePdpTreatment.Control(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED))

        assertThat(recommender.produces(context, treatment)).isNull()
    }

    @Test
    fun `non SDUI request produces no assignment`() {
        context.setRequest(ProductPageLayoutRequest(isSDUI = false))

        assertThat(recommender.produces(context, BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand))).isNull()
    }
}
