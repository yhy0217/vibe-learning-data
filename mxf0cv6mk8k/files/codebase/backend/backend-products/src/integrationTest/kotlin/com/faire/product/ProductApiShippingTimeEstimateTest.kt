package com.faire.product

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.GERMANY_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_ALASKA
import com.faire.address.AddressFixtures.USA_ADDRESS_CHICAGO
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.address.AddressFixtures.USA_ADDRESS_OAKLAND
import com.faire.address.AddressFixtures.USA_ADDRESS_UTAH
import com.faire.brand.addAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.proto.data.Address
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.addAddress
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
    ],
)
internal class ProductApiShippingTimeEstimateTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `product shipping time estimates are correct within US`() {
        val sfRetailer = buildRetailer(USA_ADDRESS)
        val slcRetailer = buildRetailer(USA_ADDRESS_UTAH)
        val chicagoRetailer = buildRetailer(USA_ADDRESS_CHICAGO)
        val canadianRetailer = buildRetailer(CANADA_ADDRESS)

        val oaklandProductToken = buildProductAndBrand(USA_ADDRESS_OAKLAND)
        val slcProductToken = buildProductAndBrand(USA_ADDRESS_UTAH)
        val newYorkProductToken = buildProductAndBrand(USA_ADDRESS_NEW_YORK)
        val chicagoProductToken = buildProductAndBrand(USA_ADDRESS_CHICAGO)
        val alaskaProductToken = buildProductAndBrand(USA_ADDRESS_ALASKA)
        val canadianProductToken = buildProductAndBrand(CANADA_ADDRESS)

        sfRetailer.checkShippingTime(oaklandProductToken, lowerBoundDays = 1, upperBoundDays = 2)
        sfRetailer.checkShippingTime(slcProductToken, lowerBoundDays = 3, upperBoundDays = 6)
        chicagoRetailer.checkShippingTime(newYorkProductToken, lowerBoundDays = 3, upperBoundDays = 6)
        slcRetailer.checkShippingTime(chicagoProductToken, lowerBoundDays = 3, upperBoundDays = 6)
        chicagoRetailer.checkShippingTime(slcProductToken, lowerBoundDays = 3, upperBoundDays = 6)
        chicagoRetailer.checkShippingTime(alaskaProductToken, lowerBoundDays = 4, upperBoundDays = 7)
        canadianRetailer.checkShippingTime(oaklandProductToken, lowerBoundDays = 0, upperBoundDays = 7)
        sfRetailer.checkShippingTime(canadianProductToken, lowerBoundDays = 0, upperBoundDays = 7)
    }

    @Test
    fun `product shipping time estimates are correct internationally`() {
        val ukRetailer = buildRetailer(UK_ADDRESS)
        val usRetailer = buildRetailer(USA_ADDRESS)
        val germanRetailer = buildRetailer(GERMANY_ADDRESS)
        val canadianRetailer = buildRetailer(CANADA_ADDRESS)

        val ukProductToken = buildProductAndBrand(UK_ADDRESS)
        val usProductToken = buildProductAndBrand(USA_ADDRESS)
        val germanProductToken = buildProductAndBrand(GERMANY_ADDRESS)
        val canadianProductToken = buildProductAndBrand(CANADA_ADDRESS)

        canadianRetailer.checkShippingTime(ukProductToken, lowerBoundDays = 0, upperBoundDays = 7)

        usRetailer.checkShippingTime(ukProductToken, lowerBoundDays = 0, upperBoundDays = 7)

        germanRetailer.checkShippingTime(ukProductToken, lowerBoundDays = 4, upperBoundDays = 8)
        germanRetailer.checkShippingTime(usProductToken, lowerBoundDays = 5, upperBoundDays = 11)
        germanRetailer.checkShippingTime(germanProductToken, lowerBoundDays = 4, upperBoundDays = 7)
        germanRetailer.checkShippingTime(canadianProductToken, lowerBoundDays = 4, upperBoundDays = 8)

        ukRetailer.checkShippingTime(ukProductToken, lowerBoundDays = 2, upperBoundDays = 4)
        ukRetailer.checkShippingTime(usProductToken, lowerBoundDays = 5, upperBoundDays = 11)
        ukRetailer.checkShippingTime(germanProductToken, lowerBoundDays = 5, upperBoundDays = 7)
        ukRetailer.checkShippingTime(canadianProductToken, lowerBoundDays = 5, upperBoundDays = 7)
    }

    private fun buildRetailer(address: Address): RetailerUserTester {
        return retailerUserTesterFactory.signUp { addAddress(address) }
    }

    private fun buildProductAndBrand(address: Address): String {
        val brand = brandBuilderProvider.get().build()
        val brandUserTester = brandUserTesterFactory.signUp(brand.token!!)
        brandUserTester.addAddress(address = address) // passing arg to ensure BrandUserTester's extension function is used
        return productBuilderProvider.get().build(brand).token!!
    }
}

private fun RetailerUserTester.checkShippingTime(productToken: String, lowerBoundDays: Int?, upperBoundDays: Int?) {
    with(getRetailerPdpResponseByToken(productToken).brand!!) {
        assertThat(shippingTimeLowerBoundDays).isEqualTo(lowerBoundDays)
        assertThat(shippingTimeUpperBoundDays).isEqualTo(upperBoundDays)
    }
}
