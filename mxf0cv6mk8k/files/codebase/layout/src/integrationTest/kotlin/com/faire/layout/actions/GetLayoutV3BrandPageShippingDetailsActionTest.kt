package com.faire.layout.actions

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.api.isUnauthorized
import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.misk.authentication.UserSessionAuthorizationInterceptorTestModule
import com.faire.proto.data.Address
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_MINIMUM_CENTS = 100_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class GetLayoutV3BrandPageShippingDetailsActionTest {
    @MiskTestModule
    val module = TestModule()

    class TestModule : ReusableTestModule() {
        override fun configure() {
            install(TestLayoutAppModule())
            install(UserSessionAuthorizationInterceptorTestModule())
        }
    }

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var addressToken: Token<ADDRESS>

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brandToken = testSetupHelper.createBrand(
            name = "Camel Crazy",
            basedInCountry = Country.USA,
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 5L,
            firstOrderMinimumAmountCents = BRAND_MINIMUM_CENTS,
            reorderMinimumAmountCents = BRAND_MINIMUM_CENTS,
        ).token
        setShipsFromAddress(brandToken, AddressFixtures.USA_ADDRESS_SAN_FRANCISCO)
        addressToken = seedAddress(AddressFixtures.USA_ADDRESS, retailerUser.token)
    }

    @Test
    fun `returns shipping details without a delivery estimate for a retailer's address`() {
        val shippingDetails = retailerUser.getBrandPageShippingDetails(brandToken, addressToken).shippingDetails!!

        assertThat(shippingDetails.text).isNull()
        assertThat(shippingDetails.ctaText).isEqualTo("Shipping details")
        val modal = shippingDetails.modal!!
        assertThat(modal.title).isEqualTo("Shipping Details")
        assertThat(modal.sections.first().title!!.text).startsWith("Ships from ")
    }

    @Test
    fun `returns no shipping details when the brand does not exist`() {
        val response = retailerUser.getBrandPageShippingDetails(Token.generate(), addressToken)

        assertThat(response.shippingDetails).isNull()
    }

    @Test
    fun `returns no shipping details when the brand is inactive`() {
        val inactiveBrandToken = testSetupHelper.createBrand(active = false).token

        val response = retailerUser.getBrandPageShippingDetails(inactiveBrandToken, addressToken)

        assertThat(response).isEqualTo(GetShippingDetailsForAddressResponse())
    }

    @Test
    fun `rejects an employee session without the retailer role`() {
        val employee = retailerUserTesterFactory.create(isEmployee = true)

        assertThatThrownBy { employee.getBrandPageShippingDetails(brandToken, addressToken) }.isUnauthorized()
    }

    @Test
    fun `rejects a logged-out session`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy { anonymousUser.getBrandPageShippingDetails(brandToken, addressToken) }.isUnauthorized()
    }

    @Test
    fun `rejects a brand session`() {
        val brandUser = brandUserTesterFactory.create(brandToken)

        assertThatThrownBy { brandUser.getBrandPageShippingDetails(brandToken, addressToken) }.isUnauthorized()
    }

    @Test
    fun `another retailer's address token gets the same response as an unknown token`() {
        val brandToken = seedCanadianBrand()
        val otherRetailer = retailerUserTesterFactory.create()
        val otherRetailerAddressToken = seedAddress(AddressFixtures.UK_ADDRESS, otherRetailer.token)

        val foreignTokenResponse = retailerUser.getBrandPageShippingDetails(brandToken, otherRetailerAddressToken)
        val unknownTokenResponse = retailerUser.getBrandPageShippingDetails(brandToken, Token.generate())

        assertThat(unknownTokenResponse.shippingDetails).isNotNull()
        assertThat(foreignTokenResponse).isEqualTo(unknownTokenResponse)
    }

    private fun seedCanadianBrand(): Token<BRAND> {
        val brandToken = testSetupHelper.createBrand(
            name = "Candle City",
            basedInState = null,
            basedInCountry = Country.CAN,
            shipsFromState = null,
            shipsFromCountry = Country.CAN,
        ).token
        setShipsFromAddress(brandToken, AddressFixtures.CANADA_ADDRESS_ONTARIO)
        return brandToken
    }

    private fun setShipsFromAddress(brandToken: Token<BRAND>, address: Address) {
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(shipsFromAddress = address.copy(token = Token.generate<ADDRESS>().id))
        }
    }

    private fun seedAddress(address: Address, retailerToken: Token<RETAILER>): Token<ADDRESS> {
        return testSetupHelper.createAddress(
            country = Country.from(address.country)!!,
            postalCode = address.postalCode!!,
            city = address.city,
            stateOrProvince = address.stateOrProvince,
            latitude = address.latitude,
            longitude = address.longitude,
            retailerToken = retailerToken,
        ).token
    }
}
