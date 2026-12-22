package com.faire.brand_page

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UK_DATE_RANGE = "Jan 10-15"
private const val CANADA_DATE_RANGE = "Jan 5-15"

/**
 * Ship-to resolution on the header path. A UK address and a Canadian address give different delivery windows for a
 * Canadian brand ("Jan 10-15" against "Jan 5-15", the same windows the backend factory test asserts, and no
 * ship-to at all also gives "Jan 5-15"), so every case below picks the UK address as the one that must not be
 * resolved by mistake, or as the one that must be. A logged-in user resolves their own active address and nothing else;
 * a logged-out session resolves the retailer chain, as in the backend's `BrandViewShippingDetailsFactory`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutBrandPageShippingDetailsShipToTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var shell: LayoutBrandPageShippingDetailsFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private class TestRetailer(val user: RetailerUserTester) {
        val token: Token<RETAILER> = user.token
        val proto = Retailer(token = token.id, country = Country.CAN.iso3166alpha3.name)
    }

    @Test
    fun `a logged-in user resolves their own active address and nothing else`() {
        val retailer = retailer(userAddress = AddressFixtures.UK_ADDRESS, storeDefault = AddressFixtures.CANADA_ADDRESS_QUEBEC)

        assertThat(buildHeader(retailer).text).isEqualTo(getItBy(UK_DATE_RANGE))
    }

    @Test
    fun `a logged-in user without an address gets no ship-to rather than the retailer default`() {
        val retailer = retailer(userAddress = null, storeDefault = AddressFixtures.UK_ADDRESS)

        assertThat(buildHeader(retailer).text).isEqualTo(getItBy(CANADA_DATE_RANGE))
    }

    @Test
    fun `a logged-out session uses the retailer default`() {
        val retailer = retailer(userAddress = AddressFixtures.CANADA_ADDRESS_QUEBEC, storeDefault = AddressFixtures.UK_ADDRESS)

        assertThat(buildHeader(retailer, loggedOut = true).text).isEqualTo(getItBy(UK_DATE_RANGE))
    }

    @Test
    fun `the retailer chain ends at the owner's default shipping address`() {
        val retailer = retailer(userAddress = AddressFixtures.UK_ADDRESS, storeDefault = null)

        assertThat(buildHeader(retailer, loggedOut = true).text).isEqualTo(getItBy(UK_DATE_RANGE))
    }

    @Test
    fun `a retailer with a token but no resolvable address gets no ship-to rather than its best location`() {
        val retailer = retailer(userAddress = null, storeDefault = null)

        val shippingDetails = buildHeader(
            retailer,
            loggedOut = true,
            retailerProto = retailer.proto.copy(address = AddressFixtures.UK_ADDRESS),
        )

        assertThat(shippingDetails.text).isEqualTo(getItBy(CANADA_DATE_RANGE))
    }

    @Test
    fun `a retailer without a token still gets shipping details`() {
        val tokenlessRetailer = Retailer(country = "CAN", address = AddressFixtures.UK_ADDRESS)

        val shippingDetails = inRetailerSession { shell.build(brand(), tokenlessRetailer, mapOf(), null, false) }

        assertThat(shippingDetails).isNotNull()
    }

    @Test
    fun `a brand viewing its own shop has no ship-to`() {
        val shippingDetails = inRetailerSession { shell.build(brand(), null, mapOf(), null, false) }

        assertThat(shippingDetails!!.text).isEqualTo(getItBy(CANADA_DATE_RANGE))
    }

    @Test
    fun `an inactive user address still resolves as in the backend`() {
        val retailer = retailer(
            userAddress = AddressFixtures.UK_ADDRESS,
            storeDefault = null,
            userAddressActive = false,
        )

        assertThat(buildHeader(retailer).text).isEqualTo(getItBy(UK_DATE_RANGE))
    }

    @Test
    fun `converts a resolved replica address exactly as fromAddress does`() {
        val addressEvent = testSetupHelper.createAddress(
            country = Country.USA,
            postalCode = "94103",
            city = "San Francisco",
            stateOrProvince = StateOrProvince.USA_CA,
            latitude = 37.77,
            longitude = -122.41,
            uspsType = Address.UspsType.COMMERCIAL,
        )

        val converted = transactor.callReplicaReadOnly { session ->
            AddressQueries.findByTokenOrNull(session, addressEvent.token)!!.toShippingCostAddressData()
        }

        assertThat(converted).isEqualTo(
            ShippingCostAddressData(
                token = addressEvent.token,
                country = Country.USA,
                state = StateOrProvince.USA_CA,
                city = "San Francisco",
                postalCode = "94103",
                latLong = LatLong(37.77, -122.41),
                uspsType = Address.UspsType.COMMERCIAL,
            ),
        )
    }

    @Test
    fun `buildForAddress has no delivery estimate`() {
        val retailer = retailer(userAddress = AddressFixtures.UK_ADDRESS, storeDefault = AddressFixtures.UK_ADDRESS)

        val shippingDetails = retailer.user.inSession {
            shell.buildForAddress(
                brand = brand(),
                retailer = retailer.proto,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
            )
        }

        assertThat(shippingDetails!!.text).isNull()
    }

    private fun getItBy(dateRange: String): String {
        return "Get it by $dateRange"
    }

    private fun brand(): Brand {
        val brandEvent = testSetupHelper.createBrand(
            name = "Candle City",
            basedInState = null,
            basedInCountry = Country.CAN,
            shipsFromState = null,
            shipsFromCountry = Country.CAN,
            initialProductCount = 0,
        )
        return Brand(
            token = brandEvent.token.id,
            name = "Candle City",
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 5L,
            shipsFromAddress = AddressFixtures.CANADA_ADDRESS_ONTARIO,
            shipsFromCountry = Country.CAN.name,
            shipsFrom = Country.CAN.name,
            basedIn = Country.CAN.name,
        )
    }

    private fun createAddress(fixture: Address, active: Boolean = true): Token<ADDRESS> {
        return testSetupHelper.createAddress(
            country = Country.from(fixture.country)!!,
            postalCode = fixture.postalCode!!,
            city = fixture.city,
            stateOrProvince = fixture.stateOrProvince,
            latitude = fixture.latitude,
            longitude = fixture.longitude,
            active = active,
        ).token
    }

    private fun retailer(
        userAddress: Address?,
        storeDefault: Address?,
        userAddressActive: Boolean = true,
    ): TestRetailer {
        val user = retailerUserTesterFactory.create(country = Country.CAN, state = null)
        user.localeKey = LocaleKey.ENGLISH
        testSetupHelper.createUser(
            retailerToken = user.token,
            userToken = user.userToken,
            defaultShippingAddressToken = userAddress?.let { createAddress(it, userAddressActive) },
        )
        if (storeDefault != null) {
            val store = testSetupHelper.createRetailerStore(retailerToken = user.token, default = true)
            testSetupHelper.createRetailerStoreDefaults(
                retailerStoreToken = store.token,
                defaultShippingAddress = Address(token = createAddress(storeDefault).id, country = storeDefault.country),
            )
        }
        return TestRetailer(user)
    }

    private fun <T> inRetailerSession(block: () -> T): T {
        val user = retailerUserTesterFactory.create(country = Country.CAN, state = null)
        user.localeKey = LocaleKey.ENGLISH
        return user.inSession(block = block)
    }

    private fun buildHeader(
        retailer: TestRetailer,
        loggedOut: Boolean = false,
        retailerProto: Retailer = retailer.proto,
    ): ShippingDetails {
        val build = {
            shell.build(
                brand = brand(),
                retailer = retailerProto,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = false,
            )
        }
        val anonymousUser = anonymousUserTesterFactory.create()
        anonymousUser.localeKey = LocaleKey.ENGLISH
        val shippingDetails = if (loggedOut) {
            anonymousUser.inSession(build)
        } else {
            retailer.user.inSession(block = build)
        }
        return shippingDetails!!
    }
}
