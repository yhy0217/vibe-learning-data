package com.faire.layout.session

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.inject.seedMapEntry
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_PARIS_IP
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.sessions.LayoutBrandSessionCountryResolver
import com.faire.proto.data.Address
import com.faire.proto.data.BasicUser
import com.faire.proto.data.User
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
internal class LayoutBrandSessionCountryResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var resolver: LayoutBrandSessionCountryResolver

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `a brand session uses the ships-from country over the based-in country`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA, shipsFromCountry = Country.CAN)

        assertThat(resolveInBrandSession(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a brand session without a ships-from country uses the ships-from address country`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA, shipsFromCountry = null)
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(
                inferredShipsFromCountry = Country.GBR,
                shipsFromAddress = Address(token = Token.generate<ADDRESS>().id, country = Country.GBR.name),
            )
        }

        assertThat(resolveInBrandSession(brand.token)).isEqualTo(Country.GBR)
    }

    @Test
    fun `a brand session without a ships-from location uses the based-in country`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.FRA, shipsFromCountry = null)

        assertThat(resolveInBrandSession(brand.token)).isEqualTo(Country.FRA)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a brand session for a brand without an owner user falls back to GeoIP`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA, shipsFromCountry = Country.CAN)
        testSetupHelper.updateBrand(brand.token) { event -> event.copy(ownerUserToken = null) }

        assertThat(resolveInBrandSession(brand.token, ipAddress = TEST_PARIS_IP)).isEqualTo(Country.FRA)
    }

    @Test
    fun `a session with a retailer token is not resolved even when it has a brand token`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA, shipsFromCountry = Country.CAN)
        val sessionData = sessionDataProvider.set(
            user = BasicUser(type = User.Type.BRAND_USER, token = Token.generate<USER>().id, brandToken = brand.token.id),
            retailerToken = Token.generate(),
        )

        assertThat(resolveInSession(sessionData)).isNull()
    }

    private fun resolveInBrandSession(brandToken: Token<BRAND>, ipAddress: String? = null): Country? {
        return resolveInSession(sessionDataProvider.setBrandUser(brandToken = brandToken), ipAddress)
    }

    private fun resolveInSession(sessionData: SessionData, ipAddress: String? = null): Country? {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            ipAddress = ipAddress,
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.of(sessionData)), seedMapEntry(Optional.empty<Action>())),
        ) {
            resolver.resolveCountryForBrandSession()
        }
    }
}
