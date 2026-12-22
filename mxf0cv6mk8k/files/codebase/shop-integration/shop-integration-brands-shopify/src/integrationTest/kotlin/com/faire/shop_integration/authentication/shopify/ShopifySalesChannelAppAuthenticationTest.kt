package com.faire.shop_integration.authentication.shopify

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIfNotNull
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifySalesChannelJwtTestHelper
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
import okhttp3.HttpUrl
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifySalesChannelAppAuthenticationTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
            install(WebActionModule.create<BrandAccessAction>())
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
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var issuedAtTime: Date
    private lateinit var notBeforeTime: Date
    private lateinit var expirationTime: Date
    private val brandToken: Token<BRAND> = Token.generate()

    @BeforeEach
    fun setup() {
        val salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(
            salesChannelAppApiKeys.publicKey,
            "shopify_sales_channel_public_key",
        )
        secretConfigVars.overrideSecret(
            salesChannelAppApiKeys.privateKey,
            "shopify_sales_channel_secret_key",
        )
        val now = DateTime(Clock.systemUTC().millis())
        clock.setNow(now)
        issuedAtTime = Date(clock.currentTimeMillis())
        notBeforeTime = Date(clock.currentTimeMillis())
        expirationTime = Date(clock.currentDateTime().plusMinutes(1).millis)
    }

    @Test
    fun `actions annotated with @ShopifySalesChannelAppScoping have brand link scoping`() {
        installAppAndLinkBrandToTestStore()
        val jwt = shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            expirationTime = expirationTime,
            notBeforeTime = notBeforeTime,
            issuedAtTime = issuedAtTime,
        )
        val response = get(
            path = "/brand-access",
            jwtToken = jwt,
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo(brandToken.id)
    }

    @Test
    fun `unauthorized if JWT token is missing`() {
        installAppAndLinkBrandToTestStore()
        val response = get(
            path = "/brand-access",
            jwtToken = null,
        )
        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `unauthorized if JWT token is invalid`() {
        installAppAndLinkBrandToTestStore()
        val response = get(
            path = "/brand-access",
            jwtToken = "invalid_jwt_token",
        )
        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `unauthorized if the app is not installed`() {
        val jwt = shopifySalesChannelJwtTestHelper.salesChannelJwtGenerator(
            iss = "https://fake.myshopify.com/admin",
            dest = "https://fake.myshopify.com",
            expirationTime = expirationTime,
            notBeforeTime = notBeforeTime,
            issuedAtTime = issuedAtTime,
        )
        val response = get(
            path = "/brand-access",
            jwtToken = jwt,
        )
        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `unauthorized if brand is not linked`() {
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val jwt = shopifySalesChannelJwtTestHelper.salesChannelJwtGeneratorForMerchant(
            expirationTime = expirationTime,
            notBeforeTime = notBeforeTime,
            issuedAtTime = issuedAtTime,
        )
        val response = get(
            path = "/brand-access",
            jwtToken = jwt,
        )
        assertThat(response.code).isEqualTo(401)
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class BrandAccessAction @Inject internal constructor(
        private val brandLinkScoping: BrandLinkScoping,
    ) : WebAction {
        @Get("/brand-access")
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        @ShopifySalesChannelAppScoping
        fun get(): MiskResponse<String> {
            val brandToken = brandLinkScoping.faireBrandToken

            return MiskResponse(brandToken.id, statusCode = 200)
        }
    }

    private fun get(
        path: String,
        jwtToken: String? = null,
    ): Response {
        val httpClient = OkHttpClient()
        val request = Request.Builder()
            .get()
            .url(serverUrlBuilder().encodedPath(path).build())
            .applyIfNotNull(jwtToken) {
                @Suppress("UseAddCredentialForOkHttpClient")
                addHeader("Authorization", "Bearer $jwtToken")
            }
            .build()
        return httpClient.newCall(request).execute()
    }

    private fun serverUrlBuilder(): HttpUrl.Builder {
        return jettyService.httpServerUrl.newBuilder()
    }

    private fun installAppAndLinkBrandToTestStore() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_TEST_SHOP_ID,
        )
    }
}
