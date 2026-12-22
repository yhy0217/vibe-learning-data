package com.faire.catalogs.false_oos.settings

import com.faire.catalogs.settings.FalseOosNudgeSetting.FALSE_OOS_NUDGE_XP_260325
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.SettingIdentifierType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosNudgeSettingTest {
    @Test
    fun `FALSE_OOS_NUDGE_XP_260325 default is false`() {
        assertThat(FALSE_OOS_NUDGE_XP_260325.metadata.defaultValue).isFalse()
    }

    @Test
    fun `FALSE_OOS_NUDGE_XP_260325 default test value is true`() {
        assertThat(FALSE_OOS_NUDGE_XP_260325.metadata.defaultTestValue).isTrue()
    }

    @Test
    fun `FALSE_OOS_NUDGE_XP_260325 uses BrandToken identifier`() {
        assertThat(FALSE_OOS_NUDGE_XP_260325.metadata.identifierType).isEqualTo(SettingIdentifierType.BrandToken)
    }
}
