package com.faire.brand.restricted_brands

import com.faire.address.Country
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.ranking.InefficientGmvBrandKeyedBrandExclusionProviderV2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class InefficientGmvProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var inefficientGmvBrandKeyedBrandExclusionProvider: InefficientGmvBrandKeyedBrandExclusionProviderV2

    @Test
    fun `data provider aggregates lines by brand`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()

        dataProviderTester.loadFromFileLines<InefficientGmvBrandKeyedBrandExclusionProviderV2>(
            "${brand1.token},CAN",
            "${brand1.token},USA",
            "${brand2.token},CAN",
            "${brand2.token},FRA",
            "${brand3.token},USA",
        )

        val brandKeyedResults = inefficientGmvBrandKeyedBrandExclusionProvider.get(
            listOf(brand1.token, brand2.token, brand3.token),
        )
        assertThat(brandKeyedResults.getValue(brand1.token)).containsExactlyInAnyOrder(Country.CAN, Country.USA)
        assertThat(brandKeyedResults.getValue(brand2.token)).containsExactlyInAnyOrder(Country.CAN, Country.FRA)
        assertThat(brandKeyedResults.getValue(brand3.token)).containsExactly(Country.USA)
        assertThat(brandKeyedResults["b_abc".toToken()]).isNull()
    }
}
