package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.recommendations.recommenders.product.filter_applier.ProductFromOtherBrandFilterApplier
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
@DisableInjectorCache
internal class LayoutProductFromOtherBrandFilterApplierTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var productFromOtherBrandFilterApplierFactory: ProductFromOtherBrandFilterApplier.Factory

    @Test
    fun `drops products under the source brand and preserves input order`() {
        val user = retailerUserTesterFactory.create()
        val sourceBrand = testSetupHelper.createBrand().token
        val source = testSetupHelper.createProductForBrand(sourceBrand).token
        val sameBrand = testSetupHelper.createProductForBrand(sourceBrand).token
        val otherBrandProducts = List(3) {
            testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token).token
        }

        val result = user.inSession {
            productFromOtherBrandFilterApplierFactory.create(
                audience = Unit,
                data = ProductFromOtherBrandFilterApplier.ProductFromOtherBrandFilterApplierData(productToken = source),
            ).filter(listOf(sameBrand) + otherBrandProducts)
        }

        assertThat(result).containsExactlyElementsOf(otherBrandProducts)
    }
}
