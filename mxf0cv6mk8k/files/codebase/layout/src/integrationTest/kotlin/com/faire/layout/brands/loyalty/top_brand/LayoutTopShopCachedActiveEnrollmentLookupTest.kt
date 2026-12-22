package com.faire.layout.brands.loyalty.top_brand

import com.faire.common.mapToSet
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
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutTopShopCachedActiveEnrollmentLookupTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var topShopActiveEnrollmentLookup: LayoutTopShopCachedActiveEnrollmentLookup

    @Test
    fun `TopShopCachedActiveEnrollmentLookup is cached and invalidated correctly`() {
        val brands = (0 until 3).map {
            testSetupHelper.createBrand(isCurrentlyTopShop = true)
        }

        val topShopBrands = topShopActiveEnrollmentLookup.filterCurrentEnrolledInProgram(brands.mapToSet { it.token })
        assertThat(topShopBrands).containsExactlyInAnyOrderElementsOf(brands.mapToSet { it.token })

        testSetupHelper.updateBrand(brands[0].token) {
            it.copy(isCurrentlyTopShop = false)
        }

        val updatedShopBrands = topShopActiveEnrollmentLookup.filterCurrentEnrolledInProgram(brands.mapToSet { it.token })
        assertThat(updatedShopBrands).containsExactlyInAnyOrderElementsOf(brands.drop(1).mapToSet { it.token })
    }
}
