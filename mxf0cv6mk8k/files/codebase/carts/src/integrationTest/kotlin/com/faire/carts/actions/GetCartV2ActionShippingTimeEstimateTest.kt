package com.faire.carts.actions

import com.faire.address.AddressFixtures
import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.ITALY_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_ALASKA
import com.faire.address.AddressFixtures.USA_ADDRESS_CHICAGO
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.address.AddressFixtures.USA_ADDRESS_UTAH
import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Address
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENHANCED_SHIPPING_ESTIMATE_UX_260505
import com.faire.shipments.client.FakeShipToAddressClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetCartV2ActionShippingTimeEstimateTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shipToAddressClient: FakeShipToAddressClient

    @Test
    fun `cart brand shipping time estimates are correct`() {
        val sfRetailer = buildRetailer(USA_ADDRESS)
        val slcRetailer = buildRetailer(USA_ADDRESS_UTAH)
        val chicagoRetailer = buildRetailer(USA_ADDRESS_CHICAGO)
        val canadianRetailer = buildRetailer(CANADA_ADDRESS)

        val oaklandProduct = buildProductAndBrand(AddressFixtures.USA_ADDRESS_OAKLAND)
        val slcProduct = buildProductAndBrand(USA_ADDRESS_UTAH)
        val newYorkProduct = buildProductAndBrand(USA_ADDRESS_NEW_YORK)
        val chicagoProduct = buildProductAndBrand(USA_ADDRESS_CHICAGO)
        val alaskaProduct = buildProductAndBrand(USA_ADDRESS_ALASKA)
        val canadianProduct = buildProductAndBrand(CANADA_ADDRESS)

        checkShippingTime(sfRetailer, oaklandProduct, lowerBoundDays = 1, upperBoundDays = 2)
        checkShippingTime(sfRetailer, slcProduct, lowerBoundDays = 3, upperBoundDays = 6)
        checkShippingTime(chicagoRetailer, newYorkProduct, lowerBoundDays = 3, upperBoundDays = 6)
        checkShippingTime(slcRetailer, chicagoProduct, lowerBoundDays = 3, upperBoundDays = 6)
        checkShippingTime(chicagoRetailer, slcProduct, lowerBoundDays = 3, upperBoundDays = 6)
        checkShippingTime(chicagoRetailer, alaskaProduct, lowerBoundDays = 4, upperBoundDays = 7)
        checkShippingTime(canadianRetailer, oaklandProduct, lowerBoundDays = 0, upperBoundDays = 7)
        checkShippingTime(sfRetailer, canadianProduct, lowerBoundDays = 0, upperBoundDays = 7)
    }

    @Test
    fun `cart brand international shipping time estimates are correct`() {
        val euRetailer = buildRetailer(FRANCE_ADDRESS)
        val usRetailer = buildRetailer(USA_ADDRESS_NEW_YORK)
        val gbrRetailer = buildRetailer(UK_ADDRESS)
        val canadianRetailer = buildRetailer(CANADA_ADDRESS)

        val euProduct = buildProductAndBrand(ITALY_ADDRESS)
        val usProduct = buildProductAndBrand(USA_ADDRESS_NEW_YORK)
        val canProduct = buildProductAndBrand(CANADA_ADDRESS)

        checkShippingTime(euRetailer, euProduct, lowerBoundDays = 4, upperBoundDays = 7)
        checkShippingTime(gbrRetailer, usProduct, lowerBoundDays = 5, upperBoundDays = 11)
        checkShippingTime(euRetailer, usProduct, lowerBoundDays = 5, upperBoundDays = 11)
        checkShippingTime(usRetailer, euProduct, lowerBoundDays = 0, upperBoundDays = 7)
        checkShippingTime(gbrRetailer, canProduct, lowerBoundDays = 5, upperBoundDays = 7)
        checkShippingTime(euRetailer, canProduct, lowerBoundDays = 4, upperBoundDays = 8)
        checkShippingTime(canadianRetailer, canProduct, lowerBoundDays = 0, upperBoundDays = 7)
    }

    @Test
    fun `collaborator shipping time estimate uses collaborator active address`() {
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, true)
        val owner = buildRetailer(CANADA_ADDRESS)
        val collaborator = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
        )
        shipToAddressClient.setActiveAddress(collaborator.userToken, USA_ADDRESS)
        val product = buildProductAndBrand(AddressFixtures.USA_ADDRESS_OAKLAND)
        owner.addToCart(product.first, product.second)

        with(collaborator.getCart().brandCarts.single { it.brandToken == product.first.brandToken.id }) {
            assertThat(shippingTimeLowerBoundDays).isEqualTo(1)
            assertThat(shippingTimeUpperBoundDays).isEqualTo(2)
        }
    }

    private fun buildRetailer(address: Address): RetailerUserTester {
        val retailerUser = retailerUserTesterFactory.create(
            country = Country.from(address.country)!!,
            // Pass shippingAddress so RetailerUserTester seeds FakeShipToAddressClient with this
            // address. RetailerShipToAddressProducer reads ship-to addresses from the client, so
            // without seeding the fake the producer would return USA_ADDRESS regardless of the
            // address under test.
            shippingAddress = address,
        )
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(bestLocation = address.copy(token = Token.generate<ADDRESS>().id))
        }
        return retailerUser
    }

    private fun buildProductAndBrand(address: Address): Pair<ProductEvent, ProductOptionEvent> {
        val brand = testSetupHelper.createBrand(
            shipsFromAddress = address.copy(token = Token.generate<ADDRESS>().id),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )
        return product to productOption
    }

    private fun checkShippingTime(
        retailerUser: RetailerUserTester,
        productAndOption: Pair<ProductEvent, ProductOptionEvent>,
        lowerBoundDays: Long?,
        upperBoundDays: Long?,
    ) {
        retailerUser.addToCart(productAndOption.first, productAndOption.second)
        with(retailerUser.getCart().brandCarts.single { it.brandToken == productAndOption.first.brandToken.id }) {
            assertThat(shippingTimeLowerBoundDays).isEqualTo(lowerBoundDays)
            assertThat(shippingTimeUpperBoundDays).isEqualTo(upperBoundDays)
        }
    }
}
