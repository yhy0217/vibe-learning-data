package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.authentication.FaireAuthModule
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.AdminListShopifyImpersonateStoresResponse
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import okhttp3.Request
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The store picker the impersonation console reads before a session is started, which has no coverage anywhere else:
 * the stores come from real brand links in MySQL. The capability gate it shares with the rest of the feature is covered
 * by `ShopifyImpersonationAccessCheckerTest`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminListShopifyImpersonateStoresActionTest {
    @MiskTestModule
    val module: Module = Modules.override(
        object : KAbstractModule() {
            override fun configure() {
                install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
                install(BrandsShopifyAuthenticationModule())
                install(FaireAuthModule())
            }
        },
    ).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
            }
        },
    )

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var brandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var adminSession: SessionData

    @BeforeEach
    fun setup() {
        brandsPosTester = brandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        adminSession = sessionDataProvider.setAdminUser()
        capabilitiesClient.setUserCapabilities(
            userToken = adminSession.userToken!!,
            newCapabilities = setOf(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY),
        )
    }

    @Test
    fun `lists the brand's linked Shopify store with the pos link a token can be pinned to`() {
        val request = Request.Builder()
            .get()
            .url(
                jettyService.httpServerUrl.newBuilder()
                    .encodedPath("$BRAND_ADMIN_URL_ROOT/${brandToken.id}/shopify-impersonate-stores")
                    .build(),
            )
            .build()

        val response = OkHttpClient().newCall(request).execute()

        assertThat(response.code).isEqualTo(200)
        val body = response.body.string()
        with(gson.fromJson(body, AdminListShopifyImpersonateStoresResponse::class.java).stores.single()) {
            assertThat(storeUrl).isEqualTo(ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID).shopUrl)
            assertThat(posLinkId).isEqualTo(brandsPosTester.posLinkToken!!.id)
            assertThat(state).isEqualTo(PosLinkState.LINKED)
        }
    }
}
