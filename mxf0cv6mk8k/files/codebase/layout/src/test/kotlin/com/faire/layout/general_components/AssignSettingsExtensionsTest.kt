package com.faire.layout.general_components

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class AssignSettingsExtensionsTest {
    @Test
    fun `SettingToAssignOnView collection builds assignSetting actions with viewports`() {
        val actions = listOf(
            SettingToAssignOnView(
                settingName = "SETTING_A",
                viewports = listOf(WebClientSize.XLARGE_DESKTOP),
            ),
            SettingToAssignOnView(settingName = "SETTING_B"),
        ).toAssignSettingActions()

        assertThat(actions.map { it.assignSetting }).containsExactly(
            AssignSettingAction(
                settingName = "SETTING_A",
                viewports = listOf(WebClientSize.XLARGE_DESKTOP),
            ),
            AssignSettingAction(settingName = "SETTING_B"),
        )
    }
}
