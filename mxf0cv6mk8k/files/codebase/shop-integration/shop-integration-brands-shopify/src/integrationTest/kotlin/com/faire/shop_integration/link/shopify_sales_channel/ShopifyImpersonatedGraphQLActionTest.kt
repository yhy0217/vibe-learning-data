package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationSigningKeys
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelGraphQLAction
import com.faire.shop_integration.syncpos.shopify.client.MockShopifyGraphQLApi
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifySalesChannelJwtTestHelper
import com.faire.writemode.WriteMode
import io.jsonwebtoken.Jwts
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebActionModule
import misk.web.jetty.JettyService
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.Date
import javax.crypto.spec.SecretKeySpec

private val GRAPHQL_PATH = "$SHOPIFY_SALES_CHANNEL_PATH/graphql"
private const val AUDIENCE = "shopify_sales_channel_public_key"
private const val SHOPIFY_SECRET = "shopify_sales_channel_secret_key"
private const val SESSION_ID = "impersonation-session-id"
private const val JWT_ID = "impersonation-jwt-id"
private const val DECOY_TEST_SHOP_ID = "shopify-decoy-test-store"
private const val JSON_CONTENT_TYPE = "application/json"
private const val QUERY_REQUEST = """{"query":"{ shop { id name } }"}"""
private const val GRAPHQL_RESPONSE = """{"data":{"shop":{"id":"gid://shopify/Shop/1","name":"Test Shop"}}}"""

/**
 * Cases that only a real request through the server can establish. Which tokens verify belongs to
 * `ShopifyImpersonationTokenVerifierTest`, which destinations are impersonable to
 * `ShopifyImpersonationStoreIdResolverTest`, how those compose into a caller to
 * `ShopifyImpersonatedCallerResolverTest`, and how the action picks a branch to
 * `ShopifyImpersonatedGraphQLBranchTest`. None of those can show that the composition survives misk.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonatedGraphQLActionTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
            install(WebActionModule.create<ShopifySalesChannelGraphQLAction>())
        }
    }

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifySalesChannelJwtTestHelper: ShopifySalesChannelJwtTestHelper

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var signingKeys: ImpersonationSigningKeys

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var mockShopifyGraphQLApi: MockShopifyGraphQLApi

    private lateinit var issuedAtTime: Date
    private lateinit var brandToken: Token<BRAND>
    private lateinit var actorToken: Token<USER>

    @BeforeEach
    fun setup() {
        brandToken = Token.generate()
        actorToken = Token.generate()
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, AUDIENCE)
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, SHOPIFY_SECRET)
        clock.setNow(DateTime(Clock.systemUTC().millis()))
        issuedAtTime = Date(clock.currentTimeMillis())
    }

    /**
     * The route is `@Unauthenticated`, so misk still runs the caller authenticators over it. This is the only place
     * that shows `@NonMutatingForShopifyImpersonation` actually exempts the route from the merged write gate:
     * without it the gate reads this `@Post` as a mutation and 403s every read-only impersonated query.
     */
    @Test
    fun `an impersonation token proxies the query for the store its link names`() {
        val accessToken = linkBrandToShopify()
        mockQuery(accessToken, DEFAULT_TEST_SHOP_ID)

        val response = postGraphQL(QUERY_REQUEST, impersonationToken())

        with(response) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).contains("Test Shop")
        }
    }

    /**
     * The signing key, never a claim, decides which branch a request takes, so a genuine sales channel session must
     * still take the Shopify branch. Only a real verify against the configured key establishes that.
     */
    @Test
    fun `a Shopify sales channel session token still proxies the query`() {
        val accessToken = linkBrandToShopify()
        mockQuery(accessToken, DEFAULT_TEST_SHOP_ID)

        val response = postGraphQL(QUERY_REQUEST, shopifySessionToken())

        with(response) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).contains("Test Shop")
        }
    }

    @Test
    fun `a pinned impersonation token proxies the query for the pinned store while another store holds a newer link`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        val accessToken = shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val pinnedPosLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_TEST_SHOP_ID,
        )
        decoyBrandLinkSeeder.seedActiveLink(
            brandToken = brandToken,
            shopifyStoreId = DECOY_TEST_SHOP_ID,
            updatedAt = clock.currentDateTime().plusHours(1),
        )
        mockQuery(accessToken, DEFAULT_TEST_SHOP_ID)

        val response = postGraphQL(QUERY_REQUEST, impersonationToken(posLinkId = pinnedPosLinkToken.id))

        with(response) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).contains("Test Shop")
        }
    }

    private fun mockQuery(accessToken: String, shopifyStoreId: String) {
        mockShopifyGraphQLApi.mockGraphQL(
            contentType = JSON_CONTENT_TYPE,
            accessToken = accessToken,
            shopName = shopifyStoreId,
            request = QUERY_REQUEST,
            response = GRAPHQL_RESPONSE,
        )
    }

    private fun postGraphQL(request: String, jwtToken: String): Response {
        val httpRequest = Request.Builder()
            .post(request.toRequestBody(MediaTypes.TEXT_PLAIN_UTF8.toMediaType()))
            .url(jettyService.httpServerUrl.newBuilder().encodedPath(GRAPHQL_PATH).build())
            .header("Authorization", "Bearer $jwtToken")
            .build()
        return OkHttpClient().newCall(httpRequest).execute()
    }

    private fun impersonationToken(posLinkId: String? = null): String {
        val claims = ImpersonationClaims.create(
            dest = brandToken.id,
            sub = actorToken.id,
            aud = AUDIENCE,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = issuedAtTime,
            writeMode = WriteMode.WRITE_MODE_RO,
            posLinkId = posLinkId,
        )
        return Jwts.builder()
            .claims()
            .add(claims.toPayload())
            .and()
            .signWith(signingKeys.current, signingKeys.algorithm)
            .compact()
    }

    private fun shopifySessionToken(): String {
        return shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            secretKeySpec = shopifySigningKey(),
            expirationTime = Date(clock.currentDateTime().plusSeconds(60).millis),
            notBeforeTime = issuedAtTime,
            issuedAtTime = issuedAtTime,
            aud = AUDIENCE,
            merchantId = DEFAULT_TEST_SHOP_ID,
        )
    }

    private fun shopifySigningKey(): SecretKeySpec {
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        val secret = secretConfigVars.getSecretOrThrow(salesChannelAppApiKeys.privateKey).unsafelyDecode()
        return SecretKeySpec(secret.toByteArray(), ShopifyAppTestDefaults.HS256)
    }

    private fun linkBrandToShopify(): String {
        testSetupHelper.createBrand(brandToken = brandToken)
        val accessToken = shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandToken = brandToken, shopifyStoreId = DEFAULT_TEST_SHOP_ID)
        return accessToken
    }
}
