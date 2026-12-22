package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobCSRFTokenStore
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentGetShipbobOauthUrlRequest
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobOauthServiceApi
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobWebhookTopic
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebActionModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobOnboardingActionTest {
    @MiskTestModule
    private val module = TestShipbobOnboardingModule()

    @Inject
    private lateinit var shipbobOnboardingAction: ShipbobOnboardingAction

    @Inject
    private lateinit var shipbobOauthServiceApi: FakeShipbobOauthServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shipbobCSRFTokenStore: ShipbobCSRFTokenStore

    private val brandToken = Token.generate<BRAND>()

    @AfterEach
    fun tearDown() {
        sessionDataProvider.remove()
    }

    @Test
    fun `getOAuthUrl returns a correctly formatted URL for brand onboarding`() {
        createBrand()
        sessionDataProvider.set(BasicUser(), brandToken = brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.getOAuthUrl(FulfillmentGetShipbobOauthUrlRequest())
        }

        assertThat(response.oauthUrl).contains("shipbob.com/connect/authorize")
        val oauthUrl = response.oauthUrl!!.toHttpUrl()
        val queryParameters = oauthUrl.queryParameterNames.associateWith { oauthUrl.queryParameterValues(it).single() }
        assertThat(queryParameters["client_id"]).isNotNull()
        assertThat(queryParameters["redirect_uri"]).isNotBlank()
        assertThat(queryParameters["scope"]).isNotBlank()
        assertThat(queryParameters["state"]).isNotBlank()
        assertThat(queryParameters["nonce"]).isNotBlank()
        assertThat(queryParameters["response_mode"]).isEqualTo("form_post")
    }

    @Test
    fun `getOauthUrlAdmin returns a correctly formatted URL for onboarding to admins`() {
        createBrand()
        sessionDataProvider.set(BasicUser(isEmployee = true))

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.getOAuthUrlAdmin(brandToken = brandToken)
        }

        assertThat(response.oauthUrl).contains("shipbob.com/connect/authorize")
        val oauthUrl = response.oauthUrl!!.toHttpUrl()
        val queryParameters = oauthUrl.queryParameterNames.associateWith { oauthUrl.queryParameterValues(it).single() }
        assertThat(queryParameters["client_id"]).isNotNull()
        assertThat(queryParameters["redirect_uri"]).isNotBlank()
        assertThat(queryParameters["scope"]).isNotBlank()
        assertThat(queryParameters["state"]).isNotBlank()
        assertThat(queryParameters["nonce"]).isNotBlank()
        assertThat(queryParameters["response_mode"]).isEqualTo("form_post")
    }

    @Test
    fun `oauthCallback successfully handles callback for brand user`() {
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            assertThat(sessionDataProvider.get()).isNull() // Ensure session is cleared to simulate real callback, which has no session

            shipbobOnboardingAction.oauthCallback(
                buildTestRequestBody(
                    sessionState = state,
                    nonce = nonce.toString(),
                ),
            )
        }

        assertThat(response.headers["Location"]).isEqualTo("https://www.faire.com/")
        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials).isNotNull()
            assertThat(dbFulfillmentCredentials!!.brandToken).isEqualTo(brandToken)
            with(dbFulfillmentCredentials) {
                assertThat(token).isNotNull()
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(accessToken).isNotNull()
                assertThat(refreshToken).isNotNull()

                val now = clock.currentDateTime()
                assertThat(accessTokenExpiresAt).isGreaterThan(now)
                assertThat(refreshTokenExpiresAt).isGreaterThan(now)
                assertThat(vendorChannelId).isEqualTo("12345")
            }
        }

        with(shipbobOauthServiceApi.lastExchangeCodeRequest!!) {
            assertThat(redirectUri).isEqualTo("https://shipping.api.faire.com/api/shipbob/oauth-v2-callback")
            assertThat(clientId).isNotNull()
            assertThat(clientSecret).isNotNull()
            assertThat(code).isNotNull()
            assertThat(grantType).isEqualTo("authorization_code")
        }

        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        assertThat(settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)

        val settingsMap = settings.associate { it.configType to it.enabled }
        assertThat(settingsMap[FulfillmentConfigType.PRODUCT_SYNC]).isTrue()
        assertThat(settingsMap[FulfillmentConfigType.INVENTORY_SYNC]).isFalse()
        assertThat(settingsMap[FulfillmentConfigType.ORDER_SYNC]).isFalse()
        assertThat(settingsMap[FulfillmentConfigType.SHIPMENT_TRACKING_SYNC]).isFalse()

        val webhooksResponse = shipbobServiceApi.getWebhooks(
            authorization = "Bearer test-access-token",
            recordsPerPage = null,
            cursor = null,
        ).execute().body()!!
        assertThat(webhooksResponse.items).hasSize(1)
        assertThat(webhooksResponse.items.first().topics).contains(ShipbobWebhookTopic.ORDER_SHIPPED)
    }

    @Test
    fun `the post endpoint can ingest a form-urlencoded body`() {
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()
        val encodedState = URLEncoder.encode(state, "UTF-8")
        val encodedNonce = URLEncoder.encode(createIdTokenJwt(nonce.toString()), "UTF-8")

        actionScopedRequestInformationProvider.enteringActionScope {
            endpointInvoker.invoke(
                path = "/api/shipbob/oauth-v2-callback",
                method = "POST",
                requestBody = "code=test_code&scope=test_scope&id_token=test_id_to%26ken&session_state=$encodedState&id_token=$encodedNonce"
                    .toRequestBody(contentType = "application/x-www-form-urlencoded".toMediaType()),
                headers = httpHeadersOf("Content-Type" to "application/x-www-form-urlencoded"),
            )
        }
    }

    @Test
    fun `oauthCallback stores correct channel ID when brand has multiple Faire channels`() {
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 100, name = "Faire", applicationName = "Trackstar", scopes = null),
        )
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 200, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.oauthCallback(
                buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
            )
        }

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials!!.vendorChannelId).isEqualTo("200")
        }
    }

    @Test
    fun `oauthCallback fails when no Faire channel exists`() {
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        assertThatThrownBy {
            actionScopedRequestInformationProvider.enteringActionScope {
                shipbobOnboardingAction.oauthCallback(
                    buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
                )
            }
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("No channel named 'Faire' found")

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials).isNull()
        }
    }

    @Test
    fun `getOAuthUrl throws forbidden when brand is inactive`() {
        createBrand(active = false)
        sessionDataProvider.set(BasicUser(), brandToken = brandToken)

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipbobOnboardingAction.getOAuthUrl(FulfillmentGetShipbobOauthUrlRequest())
            }.isForbidden("Brand is not active")
        }
    }

    @Test
    fun `oauthCallback throws forbidden when brand is inactive`() {
        createBrand(active = false)
        assertOauthCallbackForbidden("Brand is not active")
    }

    @Test
    fun `admin can onboard an inactive brand`() {
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        createBrand(active = false)
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val response = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.getOAuthUrlAdmin(brandToken = brandToken)
        }
        sessionDataProvider.remove()
        val oauthUrl = response.oauthUrl!!.toHttpUrl()

        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.oauthCallback(
                buildTestRequestBody(
                    sessionState = oauthUrl.queryParameter("state")!!,
                    nonce = oauthUrl.queryParameter("nonce")!!,
                ),
            )
        }

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials!!.vendorChannelId).isEqualTo("12345")
        }
    }

    @Test
    fun `admin getOAuthUrl rejects a brand token with a trailing space`() {
        createBrand(active = false)
        sessionDataProvider.set(BasicUser(isEmployee = true))

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipbobOnboardingAction.getOAuthUrlAdmin(brandToken = "${brandToken.id} ".toToken<BRAND>())
            }.isBadRequest()
        }
        assertThat(TestErrorAppender.takeEntries().map { it.message })
            .isNotEmpty()
            .allSatisfy { message -> assertThat(message).startsWith("Invalid token ${brandToken.id} ") }
    }

    @Test
    fun `admin getOAuthUrl rejects a brand that does not exist`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipbobOnboardingAction.getOAuthUrlAdmin(brandToken = brandToken)
            }.isBadRequest()
        }
    }

    @Test
    fun `oauthCallback rejects a ShipBob channel already linked to another brand`() {
        val otherBrandToken = Token.generate<BRAND>()
        seedCredentials(brandToken = otherBrandToken, vendorChannelId = "12345")
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        assertThatThrownBy {
            actionScopedRequestInformationProvider.enteringActionScope {
                shipbobOnboardingAction.oauthCallback(
                    buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
                )
            }
        }.isConflict("This ShipBob account is already connected to another Faire brand")

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials).isNull()
        }
    }

    @Test
    fun `oauthCallback allows a brand to reconnect the ShipBob channel it already owns`() {
        seedCredentials(brandToken = brandToken, vendorChannelId = "12345")
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.oauthCallback(
                buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
            )
        }

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials!!.vendorChannelId).isEqualTo("12345")
        }
    }

    @Test
    fun `oauthCallback lets a brand reconnect its channel even when another brand is also linked to it`() {
        seedCredentials(brandToken = brandToken, vendorChannelId = "12345")
        seedCredentials(brandToken = Token.generate<BRAND>(), vendorChannelId = "12345")
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 12345, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val (state, nonce) = completeFirstHalfOfOauthFlow()

        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.oauthCallback(
                buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
            )
        }

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials!!.vendorChannelId).isEqualTo("12345")
        }
    }

    @Test
    fun `configureWebhooks successfully configures webhooks for brand with valid access token`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))

        // Create fulfillment credentials (simulating OAuth completion)
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("test-access-token"),
                refreshToken = SecretString("test-refresh-token"),
                accessTokenExpiresAt = clock.currentDateTime().plusHours(1),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
        }

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.configureWebhooks(brandToken = brandToken)
        }

        assertThat(response).isNotNull()

        val webhooksResponse = shipbobServiceApi.getWebhooks(
            authorization = "Bearer test-access-token",
            recordsPerPage = null,
            cursor = null,
        ).execute().body()!!
        assertThat(webhooksResponse.items).hasSize(1)
        assertThat(webhooksResponse.items.first().topics).contains(ShipbobWebhookTopic.ORDER_SHIPPED)
    }

    @Test
    fun `configureWebhooks throws forbidden when brand has no access token`() {
        // Admin session but no credentials for brand
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipbobOnboardingAction.configureWebhooks(brandToken = brandToken)
            }.isForbidden()
        }
    }

    @Test
    fun `configureWebhooks is idempotent - can be called multiple times`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("test-access-token"),
                refreshToken = SecretString("test-refresh-token"),
                accessTokenExpiresAt = clock.currentDateTime().plusHours(1),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
        }

        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.configureWebhooks(brandToken = brandToken)
        }
        actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.configureWebhooks(brandToken = brandToken)
        }

        val webhooksResponse = shipbobServiceApi.getWebhooks(
            authorization = "Bearer test-access-token",
            recordsPerPage = null,
            cursor = null,
        ).execute().body()!!
        assertThat(webhooksResponse.items).hasSize(1)
    }

    private fun completeFirstHalfOfOauthFlow(): Pair<String, UUID> {
        createBrand()
        sessionDataProvider.set(BasicUser(), brandToken = brandToken)
        val response = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobOnboardingAction.getOAuthUrl(FulfillmentGetShipbobOauthUrlRequest())
        }
        sessionDataProvider.remove()

        // Extract the `nonce` and `state` parameters from the URL, so the test can use them
        val oauthUrl = response.oauthUrl!!.toHttpUrl()
        val state = oauthUrl.queryParameter("state")!!
        val nonce = UUID.fromString(oauthUrl.queryParameter("nonce")!!)

        return state to nonce
    }

    private fun seedCredentials(brandToken: Token<BRAND>, vendorChannelId: String) {
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("existing-access-token"),
                refreshToken = SecretString("existing-refresh-token"),
                accessTokenExpiresAt = clock.currentDateTime().plusHours(1),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
                vendorChannelId = vendorChannelId,
            )
        }
    }

    private fun createBrand(
        active: Boolean = true,
    ) {
        shippingBrandSeeder.create(
            token = brandToken,
            active = active,
        )
    }

    private fun assertOauthCallbackForbidden(message: String) {
        val nonce = UUID.randomUUID()
        val state = shipbobCSRFTokenStore.generateCSRFTokenAndStoreData(
            identifier = nonce,
            additionalData = ShipbobOnboardingAction.ShipbobOauthState(
                brandToken = brandToken,
                redirectUrl = "https://www.faire.com/",
            ),
        )

        assertThatThrownBy {
            actionScopedRequestInformationProvider.enteringActionScope {
                shipbobOnboardingAction.oauthCallback(
                    buildTestRequestBody(sessionState = state, nonce = nonce.toString()),
                )
            }
        }.isForbidden(message)

        transactor.callPrimary { session ->
            val dbFulfillmentCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(dbFulfillmentCredentials).isNull()
        }
    }

    private fun buildTestRequestBody(
        sessionState: String,
        nonce: String,
        code: String = "test_code",
        scope: String = "test_scope",
    ): String {
        return "code=${URLEncoder.encode(code, "UTF-8")}" +
            "&scope=${URLEncoder.encode(scope, "UTF-8")}" +
            "&state=${URLEncoder.encode(sessionState, "UTF-8")}" +
            "&id_token=${URLEncoder.encode(createIdTokenJwt(nonce), "UTF-8")}"
    }

    private fun createIdTokenJwt(nonce: String): String {
        val claimsSet = JWTClaimsSet.Builder()
            .claim("nonce", nonce)
            .build()

        val header = JWSHeader.Builder(JWSAlgorithm.HS256).build()
        val signedJWT = SignedJWT(header, claimsSet)

        val secret = "test-secret-at-least-256-bits-long!!shipbob-would-own-this"
        signedJWT.sign(MACSigner(secret))

        return signedJWT.serialize()
    }
}

private class TestShipbobOnboardingModule : ReusableTestModule() {
    override fun configure() {
        install(TestShippingCrdbAppModule())
        install(WebActionModule.create<ShipbobOnboardingAction>())
    }
}
