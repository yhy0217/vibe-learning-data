package com.faire.shipping.fulfillment.endpoint

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.UnlinkFulfillmentCredentialsRequest
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class UnlinkFulfillmentCredentialsAdminActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(
                Modules.override(TestShippingCrdbAppModule()).with(
                    TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
                ),
            )
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var unlinkFulfillmentCredentialsAdminAction: UnlinkFulfillmentCredentialsAdminAction

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Test
    fun `unlinkCredentials sets unlinkedAt`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()
        createCredentials(brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            unlinkFulfillmentCredentialsAdminAction.unlinkCredentials(
                UnlinkFulfillmentCredentialsRequest(brandToken = brandToken.id),
            )
        }

        assertThat(response.unlinkedAt).isEqualTo(clock.currentTimeMillis())
        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            assertThat(dbFulfillmentCredentials.unlinkedAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `unlinkCredentials is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()
        val brandToken = Token.generate<BRAND>()
        createCredentials(brandToken)

        val response = endpointInvoker.post(
            path = "/api/v3/shipping/admin/fulfillment/unlink-credentials",
            request = UnlinkFulfillmentCredentialsRequest(brandToken = brandToken.id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            assertThat(dbFulfillmentCredentials.unlinkedAt).isNull()
        }
    }

    @Test
    fun `unlinkCredentials is forbidden for admins without the required capability`() {
        val userToken = Token.generate<USER>()
        sessionDataProvider.setAdminUser(userToken)
        capabilitiesClient.setUserCapabilities(userToken, setOf(CapabilityEnum.DEFAULT_EMPLOYEE))
        val brandToken = Token.generate<BRAND>()
        createCredentials(brandToken)

        val response = endpointInvoker.post(
            path = "/api/v3/shipping/admin/fulfillment/unlink-credentials",
            request = UnlinkFulfillmentCredentialsRequest(brandToken = brandToken.id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            assertThat(dbFulfillmentCredentials.unlinkedAt).isNull()
        }
    }

    private fun createCredentials(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusHours(1),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
        }
    }
}
