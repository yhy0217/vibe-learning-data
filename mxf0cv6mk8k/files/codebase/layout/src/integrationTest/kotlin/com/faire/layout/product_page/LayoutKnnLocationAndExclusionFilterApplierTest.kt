package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.filter_applier.BrandIncrementalityExclusionFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerLocationProductFilterApplier
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Drives the two persistence-backed KNN pipeline filter appliers directly over real layout
 * persistence so a dropped product is unambiguously attributable to the applier under test.
 */
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
@DisableInjectorCache
internal class LayoutKnnLocationAndExclusionFilterApplierTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var retailerLocationProductFilterApplierFactory: RetailerLocationProductFilterApplier.Factory
    @Inject
    private lateinit var brandIncrementalityExclusionFilterApplierFactory: BrandIncrementalityExclusionFilterApplier.Factory

    @Test
    fun `retailer-location filter narrows to the retailer's country when it has enough products`() {
        val usProducts = List(3) { productInCountry(Country.USA) }
        val frProducts = List(2) { productInCountry(Country.FRA) }
        val usUser = retailerUserTesterFactory.create(country = Country.USA)
        val usRetailer = RecommenderRetailer.fromLayoutRetailer(usUser.getRetailer())

        val result = usUser.inSession {
            retailerLocationProductFilterApplierFactory.create(
                audience = usRetailer,
                data = RetailerLocationProductFilterApplier.RetailerLocationProductFilterApplierData(minProducts = 2),
            ).filter(usProducts + frProducts)
        }

        assertThat(result).containsExactlyInAnyOrderElementsOf(usProducts)
    }

    @Test
    fun `retailer-location filter keeps all products when the retailer country tier is short`() {
        val usProducts = List(3) { productInCountry(Country.USA) }
        val frProducts = List(2) { productInCountry(Country.FRA) }
        val frUser = retailerUserTesterFactory.create(country = Country.FRA, state = null)
        val frRetailer = RecommenderRetailer.fromLayoutRetailer(frUser.getRetailer())

        val result = frUser.inSession {
            retailerLocationProductFilterApplierFactory.create(
                audience = frRetailer,
                data = RetailerLocationProductFilterApplier.RetailerLocationProductFilterApplierData(minProducts = 10),
            ).filter(usProducts + frProducts)
        }

        assertThat(result).containsExactlyInAnyOrderElementsOf(usProducts + frProducts)
    }

    @Test
    fun `brand-incrementality filter passes everything through unchanged when the requestId is blank`() {
        val user = retailerUserTesterFactory.create()
        val retailer = RecommenderRetailer.fromLayoutRetailer(user.getRetailer())
        val products = List(3) { productForNewBrand() }

        val result = user.inSession {
            brandIncrementalityExclusionFilterApplierFactory.create(
                audience = retailer,
                data = BrandIncrementalityExclusionFilterApplier.BrandIncrementalityExclusionFilterApplierData(
                    requestId = "",
                    maxNumSimilarProducts = products.size,
                ),
            ).filter(products)
        }

        assertThat(result).containsExactlyElementsOf(products)
    }

    @Test
    fun `brand-incrementality filter keeps products when no brands are excluded`() {
        val user = retailerUserTesterFactory.create()
        val retailer = RecommenderRetailer.fromLayoutRetailer(user.getRetailer())
        val products = List(3) { productForNewBrand() }

        val result = user.inSession {
            brandIncrementalityExclusionFilterApplierFactory.create(
                audience = retailer,
                data = BrandIncrementalityExclusionFilterApplier.BrandIncrementalityExclusionFilterApplierData(
                    requestId = "test-request",
                    maxNumSimilarProducts = products.size,
                ),
            ).filter(products)
        }

        assertThat(result).containsExactlyInAnyOrderElementsOf(products)
    }

    private fun productForNewBrand(): Token<PRODUCT> =
        testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token).token

    private fun productInCountry(country: Country): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand(
            basedInState = null,
            basedInCountry = country,
            shipsFromCountry = country,
        ).token
        return testSetupHelper.createProductForBrand(brand).token
    }
}
