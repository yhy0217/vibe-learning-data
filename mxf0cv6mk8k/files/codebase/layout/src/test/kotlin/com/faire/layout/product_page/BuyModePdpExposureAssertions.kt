package com.faire.layout.product_page

import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.proto.data.Component
import org.assertj.core.api.Assertions.assertThat

internal object BuyModePdpExposureAssertions {
    fun assertAssignedOnView(component: Component) {
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
    }

    fun assertLegacyAssignedOnView(component: Component) {
        assertThat(component.layoutElement!!.layoutElementDataAssignSettingsOnClientView)
            .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
    }
}
