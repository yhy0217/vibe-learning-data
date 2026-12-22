package com.faire.brand_page

import com.faire.brand.seams.BrandPageHeaderSettingsFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageHeaderSettingsFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageHeaderSettingsFetcher

    @Inject
    private lateinit var seam: BrandPageHeaderSettingsFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `the Layout injector binds the seam to the Layout implementation`() {
        assertThat(seam).isInstanceOf(LayoutBrandPageHeaderSettingsFetcher::class.java)
    }

    @Test
    fun `returns no header settings until brand_view_headers is replicated`() {
        val brand = testSetupHelper.createBrand()

        assertThat(fetcher.findEnabledHeaderSettings(brand.token)).isNull()
    }
}
