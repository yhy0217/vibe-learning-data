package com.faire.shop_integration.syncpos.shopify.oauth

import com.faire.BaseUrlSubdomain
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.UrlFactory
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.settings.ShopifyOAuthSetting
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210
import com.faire.settings.ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.REAUTHORIZATION_FINISHED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncMigrationStageQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.pos.shopify.FakeShopifySignatureValidator
import com.faire.shop_integration.pos.shopify.OAuthMetricRecorder
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify.ShopifyAccessScopes
import com.faire.shop_integration.shopify.ShopifyAccessScopes.READ_METAOBJECTS
import com.faire.shop_integration.shopify_sales_channel.oauth.GetShopifySalesChannelAppOAuthResultAction
import com.faire.shop_integration.shopify_sales_channel.oauth.GetShopifySalesChannelAppOAuthUrlAction
import com.faire.shop_integration.shopify_sales_channel.oauth.ShopifyIosInstallCookie
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.webhook.CreateShopifyWebhookJob
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_FAKE_ACCESS_TOKEN
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_CODE
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_HOST
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_URL
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TIMESTAMP
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifySalesChannelAppOAuthActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var shopifySalesChannelAppOAuthUrlAction: GetShopifySalesChannelAppOAuthUrlAction

    @Inject
    private lateinit var shopifySalesChannelAppOAuthResultAction: GetShopifySalesChannelAppOAuthResultAction

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var shopifySignatureValidator: FakeShopifySignatureValidator

    @Inject
    private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var salesChannelAppApiKeys: ShopifyApiKeyProvider.ApiKeys

    @BeforeEach
    fun setup() {
        salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, "shpss_fakesrectkey")
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, "fakepublickey")

        toggleProductAutoSyncForNewIntegrations(enabled = false)
    }

    @Test
    fun `get oauth url`() {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = DEFAULT_TEST_SHOP_URL)
        val url = response.headers["Location"]!!.toHttpUrl()
        val permissions = settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS) +
            ShopifyAccessScopes.READ_ALL_ORDERS
        val subdomain = BaseUrlSubdomain.SHOP_INTEGRATION.value

        assertThat(response.statusCode).isEqualTo(303)
        with(url) {
            assertThat(host).isEqualTo(DEFAULT_TEST_SHOP_URL)
            assertThat(queryParameter("client_id")).isEqualTo(configVars.getString(salesChannelAppApiKeys.publicKey))
            assertThat(queryParameter("scope")).isEqualTo(permissions.joinToString(","))
            assertThat(queryParameter("redirect_uri")).isEqualTo("https://$subdomain.faire.com/retailers-pos-api/shopify/oauth-result")
        }
    }

    @Test
    fun `throw if query param shop missing when getting oauth url`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(null)
        }.isBadRequestContaining("Shop parameter is required")
    }

    // Valid shop parameter test cases
    @Test
    fun `accepts valid shop parameter with standard format`() {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "myshop.myshopify.com")
        assertThat(response.statusCode).isEqualTo(303)
        assertThat(response.headers["Location"]).contains("myshop.myshopify.com")
    }

    @Test
    fun `accepts shop parameter with hyphens`() {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "my-shop-name.myshopify.com")
        assertThat(response.statusCode).isEqualTo(303)
        assertThat(response.headers["Location"]).contains("my-shop-name.myshopify.com")
    }

    @Test
    fun `accepts shop parameter with numbers`() {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "shop123.myshopify.com")
        assertThat(response.statusCode).isEqualTo(303)
        assertThat(response.headers["Location"]).contains("shop123.myshopify.com")
    }

    @Test
    fun `accepts shop parameter with mixed alphanumeric and hyphens`() {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "shop-123-test.myshopify.com")
        assertThat(response.statusCode).isEqualTo(303)
        assertThat(response.headers["Location"]).contains("shop-123-test.myshopify.com")
    }

    @Test
    fun `accepts shop parameter with subdomain exactly 63 characters long`() {
        // DNS label maximum length is 63 characters
        val subdomain = "a".repeat(63)
        val shopUrl = "$subdomain.myshopify.com"
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = shopUrl)
        assertThat(response.statusCode).isEqualTo(303)
        assertThat(response.headers["Location"]).contains(shopUrl)
    }

    // Invalid shop parameter test cases - Security attacks
    @Test
    fun `rejects shop parameter with special characters`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "shop.myshopify.com.!\$()^={}|~`;:,",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects malicious SSRF attempt with oastify domain`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "1uw30ppug27n9gjufnj04iwphgn7bxzm.oastify.com.myshopify.com",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects exact malicious input from ticket FD-287116`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "1uw30ppug27n9gjufnj04iwphgn7bxzm.oastify.com.!\$()^={}|~`;:,.myshopify.com",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects invalid domain not ending with myshopify com`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "notmyshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects empty shop parameter`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "")
        }.isBadRequestContaining("Shop parameter is required")
    }

    @Test
    fun `rejects shop parameter with SQL injection pattern`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "shop'; DROP TABLE--.myshopify.com",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with path traversal pattern`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "../../../etc/passwd.myshopify.com",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with double dots`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "shop..name.myshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter starting with hyphen`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "-shop.myshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with spaces`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "my shop.myshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with URL encoding attempts`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = "shop%20test.myshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with only domain suffix`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = ".myshopify.com")
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with subdomain attack`() {
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(
                shopUrl = "evil.com.shop.myshopify.com",
            )
        }.isBadRequestContaining("Invalid shop parameter format")
    }

    @Test
    fun `rejects shop parameter with subdomain exceeding 63 characters`() {
        // DNS label maximum length is 63 characters, so 64 should fail
        val subdomain = "a".repeat(64)
        val shopUrl = "$subdomain.myshopify.com"
        assertThatThrownBy {
            shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = shopUrl)
        }.isBadRequestContaining("Shop name must be at most 63 characters")
    }

    @Test
    fun `throw if param missing when getting oauth result`() {
        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
                shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                    accessCode = null,
                    hmac = "hmac",
                    host = DEFAULT_TEST_HOST,
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    state = "state",
                    timestamp = DEFAULT_TIMESTAMP,
                )
            }
        }.isBadRequestContaining("No code")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_ACCESS_CODE)

        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
                shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                    accessCode = "code",
                    hmac = null,
                    host = DEFAULT_TEST_HOST,
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    state = "state",
                    timestamp = DEFAULT_TIMESTAMP,
                )
            }
        }.isBadRequestContaining("No hmac")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_HMAC)

        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
                shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                    accessCode = "code",
                    hmac = "hmac",
                    host = DEFAULT_TEST_HOST,
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    state = null,
                    timestamp = DEFAULT_TIMESTAMP,
                )
            }
        }.isBadRequestContaining("No state")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_STATE)
    }

    @Test
    fun `throw if hmac key validation fails when getting oauth result`() {
        shopifySignatureValidator.failSignatureValidation = true

        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(
                rawQueryString = ShopifyAppTestDefaults.defaultQueryParams(),
                enterActionScope = true,
            ) {
                shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                    accessCode = "code",
                    hmac = "hmac",
                    host = DEFAULT_TEST_HOST,
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    state = "state",
                    timestamp = DEFAULT_TIMESTAMP,
                )
            }
        }.isBadRequestContaining("Failed to validate hmac")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.INVALID_HMAC)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `redirect to Brand Portal recovery URL when CSRF validation fails when getting oauth result`() {
        TestWarningAppender.reset()
        shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = DEFAULT_TEST_SHOP_URL)
        val expectedRecoveryUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandPortalShopifyIntegrations()
            .toString()
        val oauthResultResponse = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
        ) {
            shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                accessCode = DEFAULT_TEST_CODE,
                hmac = "hmac",
                host = DEFAULT_TEST_HOST,
                shopUrl = DEFAULT_TEST_SHOP_URL,
                state = "fake_state",
                timestamp = DEFAULT_TIMESTAMP,
            )
        }
        assertOAuthResultResponseRedirect(oauthResultResponse, url = expectedRecoveryUrl)
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.EXPIRED_CSRF_TOKEN)
        val warningMessage = TestWarningAppender.takeLastMessageContaining(
            "Shopify sales channel OAuth CSRF validation failed",
        )
        assertThat(warningMessage).contains("[shopUrl=$DEFAULT_TEST_SHOP_URL]", "[state=fake_state]")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `get Oauth result`() {
        TestInfoAppender.reset()
        val merchantId = "faire"
        val shopUrl = "$merchantId.myshopify.com"

        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = shopUrl)
        val state = response.headers["Location"]!!.toHttpUrl().queryParameter("state")!!

        val oauthResultResponse = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
        ) {
            shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                accessCode = DEFAULT_TEST_CODE,
                hmac = "hmac",
                host = DEFAULT_TEST_HOST,
                shopUrl = shopUrl,
                state = state,
                timestamp = DEFAULT_TIMESTAMP,
            )
        }

        assertOAuthResultResponseRedirect(oauthResultResponse, url = getShopifySalesChannelAppUrl(merchantId))
        assertThat(jobPublisher.publishedJobsCount<CreateShopifyWebhookJob>()).isEqualTo(1)

        val consumedEntry = TestInfoAppender.takeLastEntryContaining {
            it.message == "Shopify CSRF token consumed"
        }
        assertThat(consumedEntry).isNotNull()
        assertThat(consumedEntry!!.metadata["shopUrl"]).isEqualTo(shopUrl)
        assertThat(consumedEntry.metadata["csrfToken"]).isEqualTo(state)
        assertThat(consumedEntry.metadata["brandToken"]).isNull()
    }

    @Test
    fun `store expiring access token and refresh token when expiring tokens are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, true)

        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        val now = clock.currentInstant()
        val expectedAccessToken = "$DEFAULT_TEST_SHOP_ID$DEFAULT_TEST_CODE"
        assertThat(findSalesChannelPosLinkCredentials()).containsExactly(
            PosLinkCredentials(
                accessToken = expectedAccessToken,
                accessTokenExpiresAt = now.plus(FakeShopifyClient.EXPIRING_ACCESS_TOKEN_LIFETIME),
                refreshToken = "${FakeShopifyClient.REFRESH_TOKEN_PREFIX}$expectedAccessToken",
                refreshTokenExpiresAt = now.plus(FakeShopifyClient.EXPIRING_REFRESH_TOKEN_LIFETIME),
            ),
        )
    }

    @Test
    fun `store non-expiring access token without refresh token when expiring tokens are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, false)

        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        assertThat(findSalesChannelPosLinkCredentials()).containsExactly(
            PosLinkCredentials(
                accessToken = "$DEFAULT_TEST_SHOP_ID$DEFAULT_TEST_CODE",
                accessTokenExpiresAt = null,
                refreshToken = null,
                refreshTokenExpiresAt = null,
            ),
        )
    }

    @Test
    fun `update existing pos link with expiring credentials on reinstall when expiring tokens are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, false)
        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, true)
        getOAuthResult(startOAuth(source = null), accessCode = "new-code")

        val now = clock.currentInstant()
        val expectedAccessToken = "${DEFAULT_TEST_SHOP_ID}new-code"
        assertThat(findSalesChannelPosLinkCredentials()).containsExactly(
            PosLinkCredentials(
                accessToken = expectedAccessToken,
                accessTokenExpiresAt = now.plus(FakeShopifyClient.EXPIRING_ACCESS_TOKEN_LIFETIME),
                refreshToken = "${FakeShopifyClient.REFRESH_TOKEN_PREFIX}$expectedAccessToken",
                refreshTokenExpiresAt = now.plus(FakeShopifyClient.EXPIRING_REFRESH_TOKEN_LIFETIME),
            ),
        )
    }

    @Test
    fun `request read_all_orders and grant the all orders access capability when the read all orders toggle is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, true)

        val oAuthUrl = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = DEFAULT_TEST_SHOP_URL)
            .headers["Location"]!!.toHttpUrl()
        getOAuthResult(oAuthUrl.queryParameter("state")!!, accessCode = DEFAULT_TEST_CODE)

        assertThat(oAuthUrl.queryParameter("scope")!!.split(",")).contains(ShopifyAccessScopes.READ_ALL_ORDERS)
        assertThat(findSalesChannelPosLinkHasAllOrdersAccess()).containsExactly(true)
    }

    @Test
    fun `store the capabilities of the scopes Shopify granted when granted scope capabilities are enabled`() {
        shopifyClient.setAccessScopes(listOf(ShopifyAccessScopes.READ_PRODUCTS, ShopifyAccessScopes.READ_ALL_ORDERS))

        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        assertThat(findSalesChannelPosLinkCapabilities())
            .containsExactly(setOf(LinkCapability.PRODUCT_PULL, LinkCapability.ALL_ORDERS_ACCESS))
    }

    @Test
    fun `do not request read_all_orders or grant the all orders access capability when the read all orders toggle is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, false)

        val oAuthUrl = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = DEFAULT_TEST_SHOP_URL)
            .headers["Location"]!!.toHttpUrl()
        getOAuthResult(oAuthUrl.queryParameter("state")!!, accessCode = DEFAULT_TEST_CODE)

        assertThat(oAuthUrl.queryParameter("scope")!!.split(",")).doesNotContain(ShopifyAccessScopes.READ_ALL_ORDERS)
        assertThat(findSalesChannelPosLinkHasAllOrdersAccess()).containsExactly(false)
    }

    @Test
    fun `grant the all orders access capability on the existing pos link when a shop reinstalls after the toggle is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, false)
        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, true)
        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        assertThat(findSalesChannelPosLinkHasAllOrdersAccess()).containsExactly(true)
    }

    @Test
    fun `reset relink state on same-token reinstall when expiring tokens are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, true)
        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findPosLinks(
                session = session,
                merchantId = DEFAULT_TEST_SHOP_ID,
                posType = RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            ).single().token
        }
        markRelinkRequired(posLinkToken)

        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        assertThat(findRelinkState(posLinkToken)).isEqualTo(resetRelinkState())
    }

    @Test
    fun `reset relink state on same-token reauthorize when expiring tokens are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, true)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val posLinkToken = brandsPosTester.posLinkToken!!
        markRelinkRequired(posLinkToken)

        reauthorizePosLink(
            merchantId = brandsPosTester.posMerchantId,
            accessCode = DEFAULT_FAKE_ACCESS_TOKEN,
        )

        assertThat(findRelinkState(posLinkToken)).isEqualTo(resetRelinkState())
    }

    @Test
    fun `keep relink state on same-token reinstall when expiring tokens are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, false)
        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findPosLinks(
                session = session,
                merchantId = DEFAULT_TEST_SHOP_ID,
                posType = RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            ).single().token
        }
        markRelinkRequired(posLinkToken)
        val relinkStateBeforeReinstall = findRelinkState(posLinkToken)

        getOAuthResult(startOAuth(source = null), accessCode = DEFAULT_TEST_CODE)

        assertThat(findRelinkState(posLinkToken)).isEqualTo(relinkStateBeforeReinstall)
        assertThat(relinkStateBeforeReinstall.relinkRequired).isTrue()
    }

    @Test
    fun `keep relink state on same-token reauthorize when expiring tokens are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, false)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val posLinkToken = brandsPosTester.posLinkToken!!
        reauthorizePosLink(merchantId = brandsPosTester.posMerchantId, accessCode = DEFAULT_FAKE_ACCESS_TOKEN)
        markRelinkRequired(posLinkToken)
        val relinkStateBeforeReauthorize = findRelinkState(posLinkToken)

        reauthorizePosLink(
            merchantId = brandsPosTester.posMerchantId,
            accessCode = DEFAULT_FAKE_ACCESS_TOKEN,
        )

        assertThat(findRelinkState(posLinkToken)).isEqualTo(relinkStateBeforeReauthorize)
        assertThat(relinkStateBeforeReauthorize.relinkRequired).isTrue()
    }

    @Test
    fun `iOS oauth result installs the app and redirects to the brand portal with the store id`() {
        val oauthResultResponse = getOAuthResultForIos(accessCode = DEFAULT_TEST_CODE)

        assertIosReturnRedirect(oauthResultResponse, queryParam = "shopifyStoreId", value = DEFAULT_TEST_SHOP_ID)
        assertThat(oauthResultResponse.headers["Set-Cookie"]).isNull()
        assertThat(isDefaultShopAppInstalled()).isTrue()
        metricsClient.assertIosOAuthMetric("shopify.oauth.total")
        metricsClient.assertIosOAuthMetric("shopify.oauth.success")
    }

    @Test
    fun `iOS oauth result redirects to the brand portal recovery URL when the access code exchange fails`() {
        shopifyClient.failExchangeAccessCode = true

        val oauthResultResponse = getOAuthResultForIos(accessCode = DEFAULT_TEST_CODE)

        val expectedRecoveryUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandPortalShopifyIntegrations()
        assertOAuthResultResponseRedirect(oauthResultResponse, url = expectedRecoveryUrl.toString())
        assertThat(isDefaultShopAppInstalled()).isFalse()
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.ACCESS_TOKEN_EXCHANGE_FAILED, source = "ios")
    }

    @Test
    fun `oauth result for an unknown source redirects to the sales channel app like the default flow`() {
        val oauthResultResponse = getOAuthResultForSource(source = "android", accessCode = DEFAULT_TEST_CODE)

        assertOAuthResultResponseRedirect(oauthResultResponse, url = getShopifySalesChannelAppUrl(DEFAULT_TEST_SHOP_ID))
    }

    @Test
    fun `iOS oauth result without a code redirects to the brand portal with access_denied`() {
        val oauthResultResponse = getOAuthResultForIos(accessCode = null)

        assertIosReturnRedirect(oauthResultResponse, queryParam = "error", value = "access_denied")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.CONSENT_DECLINED, source = "ios")
    }

    @Test
    fun `unsigned iOS oauth result without a code is rejected and keeps the state`() {
        val state = startOAuth(source = "ios")
        shopifySignatureValidator.failSignatureValidation = true

        assertThatThrownBy { getOAuthResult(state, accessCode = null) }.isBadRequestContaining("No code")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_ACCESS_CODE, source = "ios")

        shopifySignatureValidator.failSignatureValidation = false
        val oauthResultResponse = getOAuthResult(state, accessCode = DEFAULT_TEST_CODE)
        assertIosReturnRedirect(oauthResultResponse, queryParam = "shopifyStoreId", value = DEFAULT_TEST_SHOP_ID)
    }

    @Test
    fun `oauth result with a malformed shop and no code is rejected as missing the code`() {
        assertThatThrownBy {
            getOAuthResult(state = "state", accessCode = null, shopUrl = "a.myshopify.com.myshopify.com")
        }.isBadRequestContaining("No code")
    }

    @Test
    fun `default oauth result without a code is rejected and keeps the state`() {
        val state = startOAuth(source = null)

        assertThatThrownBy { getOAuthResult(state, accessCode = null) }.isBadRequestContaining("No code")

        val oauthResultResponse = getOAuthResult(state, accessCode = DEFAULT_TEST_CODE)
        assertOAuthResultResponseRedirect(oauthResultResponse, url = getShopifySalesChannelAppUrl(DEFAULT_TEST_SHOP_ID))
    }

    @Test
    fun `when a new-integration pos link is reauthorized, it responds with a redirect to the sales channel home`() {
        toggleProductAutoSyncForNewIntegrations(enabled = true)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        val merchantId = brandsPosTester.posMerchantId
        val oauthResultResponse = reauthorizePosLink(merchantId)
        assertOAuthResultResponseRedirect(
            oauthResultResponse,
            url = getShopifySalesChannelAppUrl(merchantId),
        )
    }

    @Test
    fun `when a new-integration pos link is reauthorized, no migration stage is completed`() {
        toggleProductAutoSyncForNewIntegrations(enabled = true)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        reauthorizePosLink(merchantId = brandsPosTester.posMerchantId)
        transactor.callReplicaReadOnly { session ->
            val dbMigrationStage = ProductAutoCreationAndStatusSyncMigrationStageQueries.findByBrandLinkToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
            )
            assertThat(dbMigrationStage).isNull()
        }
    }

    @Test
    fun `when an existing pos link is reauthorized, it responds with a redirect to the migration-review-publishing URL`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )

        val merchantId = brandsPosTester.posMerchantId
        val oauthResultResponse = reauthorizePosLink(merchantId)
        assertOAuthResultResponseRedirect(
            oauthResultResponse,
            url = "${getShopifySalesChannelAppUrl(merchantId)}/migration-review-publishing",
        )
    }

    @Test
    fun `iOS reauthorization returns to the brand portal without completing the migration stage`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )

        val merchantId = brandsPosTester.posMerchantId
        val oauthResultResponse = reauthorizePosLink(merchantId, source = "ios")

        assertIosReturnRedirect(oauthResultResponse, queryParam = "shopifyStoreId", value = merchantId)
        assertThat(brandsPosTester.getProductAutoCreationAndStatusSyncMigrationStage().lastCompletedStage)
            .isEqualTo(ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED)
    }

    @Test
    fun `when an existing pos link is reauthorized, the reauthorization migration stage is completed`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )

        reauthorizePosLink(merchantId = brandsPosTester.posMerchantId)
        assertThat(brandsPosTester.getProductAutoCreationAndStatusSyncMigrationStage().lastCompletedStage)
            .isEqualTo(REAUTHORIZATION_FINISHED)
    }

    @Test
    fun `brand reauthorizing with the same access token loses the capabilities of scopes it no longer grants`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, false)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )
        shopifyClient.setAccessScopes(listOf(ShopifyAccessScopes.READ_PRODUCTS))

        reauthorizePosLink(merchantId = brandsPosTester.posMerchantId, accessCode = DEFAULT_FAKE_ACCESS_TOKEN)

        assertPosLinkCapabilities(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedCapabilities = setOf(LinkCapability.PRODUCT_PULL),
        )
    }

    @Test
    fun `brand reauthorizing with new capabilities and same access token will have updated capabilities`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216, false)
        val initialAbilities = listOf(
            ShopifyAccessScopes.WRITE_PRODUCTS,
            ShopifyAccessScopes.READ_PRODUCTS,
            ShopifyAccessScopes.READ_ORDERS,
            ShopifyAccessScopes.WRITE_ORDERS,
        )
        settingsMutator.writeSingleValue(
            setting = SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS,
            value = initialAbilities,
        )

        // Fetch capabilities through service since it adds additional capabilities from const
        // SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES
        val expectedInitialCapabilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities()

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )

        assertPosLinkCapabilities(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedCapabilities = expectedInitialCapabilities,
        )

        settingsMutator.writeSingleValue(
            setting = SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS,
            value = initialAbilities + READ_METAOBJECTS,
        )
        val expectedUpdatedCapabilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities()

        reauthorizePosLink(
            merchantId = brandsPosTester.posMerchantId,
            accessCode = DEFAULT_FAKE_ACCESS_TOKEN, // Use same access code as what was provided initially
        )

        // Assert that brand has read_metaobject access
        assertPosLinkCapabilities(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedCapabilities = expectedUpdatedCapabilities,
        )
    }

    @RunJobs
    @Test
    fun `when an existing auto-sync eligible pos link is unlinked and the brand re-installs the app, they are redirected to the sales channel url`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        // Manually marking the pos link as unlinked while the brand link is still linked to confirm that both
        // the pos link and brand link need to be linked for the reauth redirect to go to the migration page.
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            dbPosLink.unlink(now = clock.currentInstant(), reason = UnlinkReason.UNLINKED_BY_USER, invalidateCredentials = false)
            session.update(dbPosLink)

            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }

        jobPublisher.clearJobs<CreateShopifyWebhookJob>()

        val merchantId = brandsPosTester.posMerchantId
        val oauthResultResponse = reauthorizePosLink(merchantId = brandsPosTester.posMerchantId)

        // Confirm that the brand is redirected to the sales channel app url instead of the migration page
        assertOAuthResultResponseRedirect(oauthResultResponse, url = getShopifySalesChannelAppUrl(merchantId))
        assertThat(jobPublisher.publishedJobsCount<CreateShopifyWebhookJob>()).isEqualTo(1)
    }

    @Test
    fun `oauth result with ios install cookie and non-ios oauth state redirects to brand portal, clears cookie, and records ios metrics`() {
        val state = startListingFirstOAuth()

        val oauthResultResponse = getOAuthResult(
            state = state,
            accessCode = DEFAULT_TEST_CODE,
            cookies = iosInstallCookies(),
        )

        assertIosReturnRedirect(oauthResultResponse, queryParam = "shopifyStoreId", value = DEFAULT_TEST_SHOP_ID)
        assertClearsIosInstallCookie(oauthResultResponse)
        assertThat(isDefaultShopAppInstalled()).isTrue()
        metricsClient.assertIosOAuthMetric("shopify.oauth.total")
        metricsClient.assertIosOAuthMetric("shopify.oauth.success")
    }

    @Test
    fun `oauth result with ios install cookie skips existing brand migration review redirect`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED,
            ),
        )
        val merchantId = brandsPosTester.posMerchantId
        val shopUrl = "$merchantId.myshopify.com"
        val state = startListingFirstOAuth(shopUrl = shopUrl)

        val oauthResultResponse = getOAuthResult(
            state = state,
            accessCode = DEFAULT_TEST_CODE,
            shopUrl = shopUrl,
            cookies = iosInstallCookies(),
        )

        assertIosReturnRedirect(oauthResultResponse, queryParam = "shopifyStoreId", value = merchantId)
        assertClearsIosInstallCookie(oauthResultResponse)
        assertThat(brandsPosTester.getProductAutoCreationAndStatusSyncMigrationStage().lastCompletedStage)
            .isEqualTo(ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED)
    }

    @Test
    fun `oauth result with ios install cookie clears cookie on consent decline`() {
        val validState = startListingFirstOAuth()

        val declineResponse = getOAuthResult(state = validState, accessCode = null, cookies = iosInstallCookies())
        assertIosReturnRedirect(declineResponse, queryParam = "error", value = "access_denied")
        assertClearsIosInstallCookie(declineResponse)
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.CONSENT_DECLINED, source = "ios")

        val invalidStateDeclineResponse = getOAuthResult(
            state = "invalid-state",
            accessCode = null,
            cookies = iosInstallCookies(),
        )
        assertOAuthResultResponseRedirect(invalidStateDeclineResponse, url = expectedRecoveryUrl())
        assertClearsIosInstallCookie(invalidStateDeclineResponse)
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.EXPIRED_CSRF_TOKEN, source = "ios")
    }

    @Test
    fun `oauth result with ios install cookie and malformed shop url fails with bad request when code is missing`() {
        assertThatThrownBy {
            getOAuthResult(
                state = "state",
                accessCode = null,
                shopUrl = "a.myshopify.com.myshopify.com",
                cookies = iosInstallCookies(),
            )
        }.isBadRequestContaining("No code")
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_ACCESS_CODE, source = "ios")
    }

    @Test
    fun `oauth result with ios install cookie clears cookie on csrf failure`() {
        startListingFirstOAuth()

        val oauthResultResponse = getOAuthResult(
            state = "invalid-csrf-state",
            accessCode = DEFAULT_TEST_CODE,
            cookies = iosInstallCookies(),
        )

        assertOAuthResultResponseRedirect(oauthResultResponse, url = expectedRecoveryUrl())
        assertClearsIosInstallCookie(oauthResultResponse)
        metricsClient.assertOAuthFailureMetric(OAuthMetricRecorder.FailureReason.EXPIRED_CSRF_TOKEN, source = "ios")
    }

    @Test
    fun `oauth result with ios install cookie clears cookie on token exchange failure`() {
        val state = startListingFirstOAuth()
        shopifyClient.failExchangeAccessCode = true

        val oauthResultResponse = getOAuthResult(
            state = state,
            accessCode = DEFAULT_TEST_CODE,
            cookies = iosInstallCookies(),
        )

        assertOAuthResultResponseRedirect(oauthResultResponse, url = expectedRecoveryUrl())
        assertClearsIosInstallCookie(oauthResultResponse)
        assertThat(isDefaultShopAppInstalled()).isFalse()
        metricsClient.assertOAuthFailureMetric(
            OAuthMetricRecorder.FailureReason.ACCESS_TOKEN_EXCHANGE_FAILED,
            source = "ios",
        )
    }

    @Test
    fun `oauth result without ios install cookie and without ios state still redirects to shopify admin with no set-cookie header`() {
        val state = startListingFirstOAuth()

        val oauthResultResponse = getOAuthResult(state = state, accessCode = DEFAULT_TEST_CODE)

        assertOAuthResultResponseRedirect(oauthResultResponse, url = getShopifySalesChannelAppUrl(DEFAULT_TEST_SHOP_ID))
        assertThat(oauthResultResponse.headers["Set-Cookie"]).isNull()
    }

    private fun expectedRecoveryUrl(): String {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).brandPortalShopifyIntegrations().toString()
    }

    private fun reauthorizePosLink(
        merchantId: String,
        accessCode: String = "new-access-token",
        source: String? = null,
    ): Response<String> {
        val shopUrl = "$merchantId.myshopify.com"
        return getOAuthResult(startOAuth(source, shopUrl), accessCode, shopUrl)
    }

    private fun getOAuthResultForIos(accessCode: String?): Response<String> {
        return getOAuthResultForSource(source = "ios", accessCode = accessCode)
    }

    private fun getOAuthResultForSource(source: String, accessCode: String?): Response<String> {
        return getOAuthResult(startOAuth(source), accessCode)
    }

    private fun startOAuth(source: String?, shopUrl: String = DEFAULT_TEST_SHOP_URL): String {
        val response = shopifySalesChannelAppOAuthUrlAction.getOAuthUrl(shopUrl = shopUrl, source = source)
        return response.headers["Location"]!!.toHttpUrl().queryParameter("state")!!
    }

    private fun startListingFirstOAuth(shopUrl: String = DEFAULT_TEST_SHOP_URL): String {
        val oAuthUrl = shopifyBrandOAuthService.getShopifySalesChannelOAuthUrl(
            shopifyStoreId = ShopifyStoreId.fromShopUrl(shopUrl),
            source = null,
        )
        return oAuthUrl.queryParameter("state")!!
    }

    private fun iosInstallCookies(): List<RequestCookie> {
        return listOf(RequestCookie(name = ShopifyIosInstallCookie.COOKIE_NAME, value = "1"))
    }

    private fun getOAuthResult(
        state: String,
        accessCode: String?,
        shopUrl: String = DEFAULT_TEST_SHOP_URL,
        cookies: List<RequestCookie>? = null,
    ): Response<String> {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            cookies = cookies,
            enterActionScope = true,
        ) {
            shopifySalesChannelAppOAuthResultAction.getOAuthResult(
                accessCode = accessCode,
                hmac = "hmac",
                host = DEFAULT_TEST_HOST,
                shopUrl = shopUrl,
                state = state,
                timestamp = DEFAULT_TIMESTAMP,
            )
        }
    }

    private fun assertClearsIosInstallCookie(response: Response<String>) {
        assertThat(response.headers["Set-Cookie"]).isEqualTo(ShopifyIosInstallCookie.createClearCookieHeader(env))
    }

    private fun isDefaultShopAppInstalled(): Boolean {
        return shopifyBrandOAuthService.isShopifySalesChannelAppInstalled(ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID))
    }

    private fun assertIosReturnRedirect(oauthResultResponse: Response<String>, queryParam: String, value: String) {
        val expectedUrl = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).baseUrl().newBuilder()
            .encodedPath("/brand-portal/integrations/shopify")
            .addQueryParameter(queryParam, value)
            .build()
        assertOAuthResultResponseRedirect(oauthResultResponse, url = expectedUrl.toString())
    }

    private fun toggleProductAutoSyncForNewIntegrations(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }

    private fun getShopifySalesChannelAppUrl(merchantId: String): String {
        val salesChannelPublicKey = configVars.getString(salesChannelAppApiKeys.publicKey)
        return "https://$merchantId.myshopify.com/admin/apps/$salesChannelPublicKey"
    }

    private fun assertOAuthResultResponseRedirect(oauthResultResponse: Response<String>, url: String) {
        assertThat(oauthResultResponse.statusCode).isEqualTo(303)
        assertThat(oauthResultResponse.headers["Location"]).isEqualTo(url)
    }

    private fun assertPosLinkCapabilities(posLinkToken: Token<RETAILER_POS_LINK>, expectedCapabilities: Set<LinkCapability>) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            assertThat(dbPosLink.getAbilities()).containsExactlyInAnyOrderElementsOf(
                expectedCapabilities,
            )
        }
    }

    private fun findSalesChannelPosLinkCredentials(): List<PosLinkCredentials> {
        return transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findPosLinks(
                session = session,
                merchantId = DEFAULT_TEST_SHOP_ID,
                posType = RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            ).map { dbPosLink ->
                PosLinkCredentials(
                    accessToken = dbPosLink.accessTokenOrNull(),
                    accessTokenExpiresAt = dbPosLink.posAccessTokenExpiresAt,
                    refreshToken = dbPosLink.accessRefreshTokenOrNull(),
                    refreshTokenExpiresAt = dbPosLink.posAccessRefreshTokenExpiresAt,
                )
            }
        }
    }

    private fun findSalesChannelPosLinkCapabilities(): List<Set<LinkCapability>> {
        return transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findPosLinks(
                session = session,
                merchantId = DEFAULT_TEST_SHOP_ID,
                posType = RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            ).map { it.getAbilities() }
        }
    }

    private fun findSalesChannelPosLinkHasAllOrdersAccess(): List<Boolean> {
        return transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findPosLinks(
                session = session,
                merchantId = DEFAULT_TEST_SHOP_ID,
                posType = RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            ).map { it.hasAbility(LinkCapability.ALL_ORDERS_ACCESS) }
        }
    }

    private data class PosLinkCredentials(
        val accessToken: String?,
        val accessTokenExpiresAt: Instant?,
        val refreshToken: String?,
        val refreshTokenExpiresAt: Instant?,
    )

    private fun resetRelinkState(): RelinkState = RelinkState(
        relinkRequired = false,
        posAuthFailures = 0,
        posAuthLastFailureAt = null,
        posOauthTokenRenewalAttempts = 0,
    )

    private fun markRelinkRequired(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            dbPosLink.relinkRequired = true
            dbPosLink.posAuthFailures = 2
            dbPosLink.posAuthLastFailureAt = clock.currentInstant()
            dbPosLink.posOauthTokenRenewalAttempts = 3
            session.update(dbPosLink)
        }
    }

    private fun findRelinkState(posLinkToken: Token<RETAILER_POS_LINK>): RelinkState {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            RelinkState(
                relinkRequired = dbPosLink.relinkRequired,
                posAuthFailures = dbPosLink.posAuthFailures,
                posAuthLastFailureAt = dbPosLink.posAuthLastFailureAt,
                posOauthTokenRenewalAttempts = dbPosLink.posOauthTokenRenewalAttempts,
            )
        }
    }

    private data class RelinkState(
        val relinkRequired: Boolean,
        val posAuthFailures: Long,
        val posAuthLastFailureAt: Instant?,
        val posOauthTokenRenewalAttempts: Int,
    )
}

private fun FakeMetricsClient.assertOAuthFailureMetric(
    reason: OAuthMetricRecorder.FailureReason,
    source: String? = null,
) {
    with(getMetricsByTypeAndIdentifier(TypedMetric.MetricType.COUNTER, name = "shopify.oauth.failure")!!.metric) {
        assertThat(value).isEqualTo(1.0)
        assertThat(dimensions).isEqualTo(
            mapOf("reason" to reason.name.lowercase(), "app" to "shopify_sales_channel_app") +
                listOfNotNull(source?.let { "source" to it }),
        )
    }
    resetMetrics()
}

private fun FakeMetricsClient.assertIosOAuthMetric(name: String) {
    with(getMetricsByTypeAndIdentifier(TypedMetric.MetricType.COUNTER, name = name)!!.metric) {
        assertThat(value).isEqualTo(1.0)
        assertThat(dimensions).isEqualTo(mapOf("app" to "shopify_sales_channel_app", "source" to "ios"))
    }
}
