package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobOauthServiceApi
import com.faire.vendor.shipbob.oauth.ShipbobTokenRefreshResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentAuthenticationServiceTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var fulfillmentAuthenticationService: FulfillmentAuthenticationService

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var shipbobOauthServiceApi: FakeShipbobOauthServiceApi

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `getAccessToken returns a valid token when the brand is onboarded to FbF`() {
        // Given - A brand that is onboarded to Fulfilled by Faire
        val brandToken = "b_abc123".toToken<BRAND>()
        simulateBrandOnboarding(brandToken)

        // When - We request an access token for the brand
        val accessToken = fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB)

        // Then - We receive a valid access token
        assertThat(accessToken?.value).isEqualTo("valid_access_token")
    }

    @Test
    fun `getAccessToken refreshes the access token after expiry`() {
        // Given - A brand that is onboarded to Fulfilled by Faire, and the access token has expired
        val brandToken = "b_abc123".toToken<BRAND>()
        simulateBrandOnboarding(brandToken)
        clock.advance(10, TimeUnit.DAYS) // Advance time to expire the access token

        // Set the returned refresh token response from ShipBob to a known value
        shipbobOauthServiceApi.setRefreshTokenResponse(
            ShipbobTokenRefreshResponse(
                accessToken = "new_valid_access_token",
                refreshToken = "new_valid_refresh_token",
                expiresIn = 3600,
                tokenType = "bearer",
                scope = "read write",
            ),
        )

        // When - We request an access token for the brand
        val accessToken = fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB)

        // Then - We still receive a valid access token, since it has been refreshed
        assertThat(accessToken?.value).isEqualTo("new_valid_access_token")

        // Also verify that the credentials in the database have been updated
        transactor.callPrimary { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, FulfillmentVendor.SHIPBOB)!!
            assertThat(dbCredentials.accessToken!!.value).isEqualTo("new_valid_access_token")
            assertThat(dbCredentials.refreshToken!!.value).isEqualTo("new_valid_refresh_token")
        }
    }

    @Test
    fun `getAccessToken returns null if there is no access token available`() {
        // Given - A brand that is not onboarded to Fulfilled by Faire
        val brandToken = "b_abc123".toToken<BRAND>()

        // When - We request an access token for the brand
        val accessToken = fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB)

        // Then - We do not receive an access token, since there is none available
        assertThat(accessToken?.value).isNull()
    }

    @Test
    fun `getAccessToken returns null when credentials are unlinked`() {
        val brandToken = "b_abc123".toToken<BRAND>()
        simulateBrandOnboarding(brandToken)
        transactor.callPrimary { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            dbCredentials.unlink(clock.currentDateTime())
            session.update(dbCredentials)
        }

        val accessToken = fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB)

        assertThat(accessToken).isNull()
    }

    @Test
    fun `getRedirectUri returns the correct redirect URI for ShipBob`() {
        // When - We request the redirect URI for ShipBob
        val redirectUri = fulfillmentAuthenticationService.getRedirectUri(FulfillmentVendor.SHIPBOB)

        // Then - We receive the expected redirect URI with shipping.api subdomain
        assertThat(redirectUri.toString()).isEqualTo("https://shipping.api.faire.com/api/shipbob/oauth-v2-callback")
    }

    @Test
    fun `getRedirectUri returns the correct redirect URI for ShipBob when on staging2`() {
        env.of(STAGING2) {
            // When - We request the redirect URI for ShipBob
            val redirectUri = fulfillmentAuthenticationService.getRedirectUri(FulfillmentVendor.SHIPBOB)

            // Then - We receive the expected redirect URI with shipping.api subdomain
            assertThat(redirectUri.toString()).isEqualTo("https://shipping.api.staging.faire.dev/api/shipbob/oauth-v2-callback")
        }
    }

    private fun simulateBrandOnboarding(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("valid_access_token"),
                refreshToken = SecretString("valid_refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusSeconds(3600),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
        }
    }
}
