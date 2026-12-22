package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_260422
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpInfoHierarchyRedesignGateTest {
    private val retailerSessionData = mockk<RetailerSessionData>()

    private fun settingsWith(
        concludedWeb: Boolean = false,
        belowTheFold: Boolean = false,
    ): Settings = mockk {
        every { get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_260422) } returns concludedWeb
        every { get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns belowTheFold
    }

    // ----- isBelowTheFoldEnabled: the BTF relaunch experiment -----

    @Test
    fun `below the fold is on when the BTF setting is on`() {
        assertThat(isBelowTheFoldEnabled(settingsWith(belowTheFold = true), retailerSessionData)).isTrue()
    }

    @Test
    fun `below the fold is off when the BTF setting is off`() {
        assertThat(isBelowTheFoldEnabled(settingsWith(), retailerSessionData)).isFalse()
    }

    @Test
    fun `below the fold ignores the concluded web setting`() {
        assertThat(isBelowTheFoldEnabled(settingsWith(concludedWeb = true), retailerSessionData)).isFalse()
    }
}
