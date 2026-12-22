package com.faire.shop_integration.authentication.shopify

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationSigningKeys
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifySalesChannelJwtTestHelper
import com.faire.writemode.WriteMode
import io.jsonwebtoken.Jwts
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.jetty.JettyService
import misk.web.mediatype.MediaTypes
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.Date
import misk.web.Response as MiskResponse

private const val SCOPED_LINK_PATH = "/scoped-link"
private const val RELINK_PATH = "/relink-inside-scope"
private const val SECOND_TEST_SHOP_ID = "shopify-second-test-store"
private const val AUDIENCE = "shopify_sales_channel_public_key"
private const val SHOPIFY_SECRET = "shopify_sales_channel_secret_key"
private const val SESSION_ID = "impersonation-session-id"
private const val JWT_ID = "impersonation-jwt-id"

/**
 * Records which brand link a request scopes to today, on both entry paths that reach
 * `ShopifySalesChannelAppLinkScopingActionInterceptor`: the embedded app (a Shopify session token) and Support
 * (an impersonation token). Both authenticate by store or by brand, then the scope picks one of the brand's active
 * links by latest `updatedAt`. The decoy cases pin the outcome that is wrong for a brand with two links.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifySalesChannelAppLinkScopingBaselineTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
            install(WebActionModule.create<ScopedLinkAction>())
            install(WebActionModule.create<RelinkInsideScopeAction>())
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
    private lateinit var shopifySalesChannelJwtTestHelper: ShopifySalesChannelJwtTestHelper

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var signingKeys: ImpersonationSigningKeys

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    private lateinit var issuedAtTime: Date
    private lateinit var now: DateTime
    private val brandToken: Token<BRAND> = Token.generate()

    @BeforeEach
    fun setup() {
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, AUDIENCE)
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, SHOPIFY_SECRET)
        clock.setNow(DateTime(Clock.systemUTC().millis()))
        now = clock.currentDateTime()
        issuedAtTime = Date(now.millis)
        testSetupHelper.createBrand(brandToken = brandToken)
    }

    @Test
    fun `a request from a store with one linked brand link scopes to that link`() {
        val link = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID)
        decoyBrandLinkSeeder.moveToLinked(link)

        val response = get(SCOPED_LINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        assertScopedTo(response, link, "LINKED")
    }

    @Test
    fun `a request from a store scopes to a later updated decoy link on another store of the brand`() {
        decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID, now.minusHours(1))
        val decoyLink = decoyBrandLinkSeeder.seedActiveLink(brandToken, SECOND_TEST_SHOP_ID, now)

        val response = get(SCOPED_LINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        assertScopedTo(response, decoyLink, "LINKING")
    }

    @Test
    fun `a request from a store scopes to its own link when the decoy link was updated earlier`() {
        val ownLink = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID, now)
        decoyBrandLinkSeeder.seedActiveLink(brandToken, SECOND_TEST_SHOP_ID, now.minusHours(1))

        val response = get(SCOPED_LINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        assertScopedTo(response, ownLink, "LINKING")
    }

    @Test
    fun `a link that is still linking is accepted`() {
        val link = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID)

        val response = get(SCOPED_LINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        assertScopedTo(response, link, "LINKING")
    }

    @Test
    fun `an unlinked link is rejected as unauthenticated`() {
        val link = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID)
        decoyBrandLinkSeeder.moveToUnlinked(link)

        val response = get(SCOPED_LINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `the handler keeps the link it started with when the brand relinks inside the scope`() {
        val firstLink = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID)

        val response = get(RELINK_PATH, shopifySessionToken(DEFAULT_TEST_SHOP_ID))

        with(response) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo("${firstLink.id}>${firstLink.id}")
        }
    }

    @Test
    fun `a Support request pinned to a store still scopes to the later updated decoy link`() {
        val pinnedLink = decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID, now.minusHours(1))
        val decoyLink = decoyBrandLinkSeeder.seedActiveLink(brandToken, SECOND_TEST_SHOP_ID, now)

        val response = get(SCOPED_LINK_PATH, impersonationToken(posLinkId = pinnedLink.id))

        assertScopedTo(response, decoyLink, "LINKING")
    }

    @Test
    fun `a Support request with no pin is unauthenticated when the brand holds two links`() {
        decoyBrandLinkSeeder.seedActiveLink(brandToken, DEFAULT_TEST_SHOP_ID, now.minusHours(1))
        decoyBrandLinkSeeder.seedActiveLink(brandToken, SECOND_TEST_SHOP_ID, now)

        val response = get(SCOPED_LINK_PATH, impersonationToken(posLinkId = null))

        assertThat(response.code).isEqualTo(401)
    }

    private fun assertScopedTo(response: Response, posLinkToken: Token<RETAILER_POS_LINK>, linkState: String) {
        with(response) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo("${posLinkToken.id}|$linkState")
        }
    }

    private fun get(path: String, bearerToken: String): Response {
        val request = Request.Builder()
            .get()
            .url(jettyService.httpServerUrl.newBuilder().encodedPath(path).build())
            .header("Authorization", "Bearer $bearerToken")
            .build()
        return OkHttpClient().newCall(request).execute()
    }

    private fun shopifySessionToken(shopifyStoreId: String): String {
        return shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            expirationTime = Date(now.plusMinutes(1).millis),
            notBeforeTime = issuedAtTime,
            issuedAtTime = issuedAtTime,
            aud = AUDIENCE,
            merchantId = shopifyStoreId,
        )
    }

    private fun impersonationToken(posLinkId: String?): String {
        val claims = ImpersonationClaims.create(
            dest = brandToken.id,
            sub = Token.generate<USER>().id,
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
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class ScopedLinkAction @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
) : WebAction {
    @Get(SCOPED_LINK_PATH)
    @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun get(): MiskResponse<String> {
        return MiskResponse("${brandLinkScoping.posLinkToken.id}|${brandLinkScoping.linkState}", statusCode = 200)
    }
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class RelinkInsideScopeAction @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val decoyBrandLinkSeeder: DecoyBrandLinkSeeder,
) : WebAction {
    @Get(RELINK_PATH)
    @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun get(): MiskResponse<String> {
        val startedWith = brandLinkScoping.posLinkToken
        decoyBrandLinkSeeder.moveToUnlinked(startedWith)
        decoyBrandLinkSeeder.seedActiveLink(brandLinkScoping.faireBrandToken, SECOND_TEST_SHOP_ID)

        return MiskResponse("${startedWith.id}>${brandLinkScoping.posLinkToken.id}", statusCode = 200)
    }
}
