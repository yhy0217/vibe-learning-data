package com.faire.shop_integration.home_resource

import com.faire.BaseUrlSubdomain
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.LocaleKey
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.settings.Settings
import com.faire.settings.SettingsMementoFactory
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopifyOAuthSetting
import com.faire.settings.ShopifySalesChannelSetting
import com.faire.settings.TestSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.shop_integration.home_resource.IntegrationFrontendReleaseEventConsumer.Companion.SHOPIFY_SALES_CHANNEL_APP_NAME
import com.faire.shop_integration.pos.shopify.FakeShopifySignatureValidator
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.shopify.ShopifyAccessScopes
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_LOCALE
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_URL
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TIMESTAMP
import com.faire.test.shop_integration.home_resource.FrontendReleaseTestHelper
import com.faire.test.shop_integration.isBadRequestContaining
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import misk.asAction
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.DispatchMechanism
import misk.web.Response
import misk.web.interceptors.ResponseBodyMarshallerFactory
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifySalesChannelAppHomeResourceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule(
        extraSettings = setOf(TestSettings),
    )

    @Inject
    private lateinit var shopifySalesChannelAppHomeResourceAction: ShopifySalesChannelAppHomeResourceAction

    @Inject
    private lateinit var responseBodyMarshallerFactory: ResponseBodyMarshallerFactory

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var frontendReleaseTestHelper: FrontendReleaseTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingsMementoFactory: SettingsMementoFactory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var shopifySignatureValidator: FakeShopifySignatureValidator

    private lateinit var salesChannelAppApiKeys: ShopifyApiKeyProvider.ApiKeys

    @BeforeEach
    fun setup() {
        salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        secretConfigVars.overrideSecret(salesChannelAppApiKeys.privateKey, "shpss_fakesrectkey")
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, "fakepublickey")
        configVars.overrideConfigValue(BackendConfigKey.AMAZON_CDN_URL, "https://faire.com/cdn-url/")
        frontendReleaseTestHelper.publishDefaultFrontendReleaseVersion(SHOPIFY_SALES_CHANNEL_APP_NAME)
    }

    @Test
    fun `get homepage`() {
        shopifyAppLinker.installSalesChannelApp("faire")
        val html = generateHtmlFromHomeTemplate()
        assertThat(html).contains("https://faire.com/cdn-url/", "test_jsVersion", "test", "fakepublickey")
        metricsClient.assertNoOAuthStartMetric()
    }

    @Test
    fun `redirect to OAuth if the App is not installed`() {
        val storeUrl = "faire.myshopify.com"
        val subdomain = BaseUrlSubdomain.SHOP_INTEGRATION.value

        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            shopifySalesChannelAppHomeResourceAction.handle(
                hmac = "hmac",
                shopUrl = storeUrl,
                timestamp = DEFAULT_TIMESTAMP,
                locale = DEFAULT_LOCALE,
            )
        }
        val permissions = settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS) +
            ShopifyAccessScopes.READ_ALL_ORDERS

        assertThat(response.statusCode).isEqualTo(303)
        with(response.headers["Location"]!!.toHttpUrl()) {
            assertThat(host).isEqualTo(storeUrl)
            assertThat(queryParameter("client_id")).isEqualTo(configVars.getString(salesChannelAppApiKeys.publicKey))
            assertThat(queryParameter("scope")).isEqualTo(permissions.joinToString(","))
            assertThat(queryParameter("redirect_uri")).isEqualTo("https://$subdomain.faire.com/retailers-pos-api/shopify/oauth-result")
        }

        metricsClient.assertOAuthStartMetric()
    }

    @Test
    fun `redirect the top frame to OAuth if the App is not installed and Shopify opened it embedded`() {
        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            queryParams = mapOf("embedded" to "1"),
        ) {
            shopifySalesChannelAppHomeResourceAction.handle(
                hmac = "hmac",
                shopUrl = "faire.myshopify.com",
                timestamp = DEFAULT_TIMESTAMP,
                locale = DEFAULT_LOCALE,
            )
        }

        assertThat(response.statusCode).isEqualTo(200)
        assertThat(response.headers["Location"]).isNull()
        assertThat(response.headers["Content-Security-Policy"])
            .isEqualTo("frame-ancestors https://faire.myshopify.com https://admin.shopify.com;")
        assertThat(responseBodyAsString(response)).contains(
            """<meta name="shopify-api-key" content="fakepublickey" />""",
            """data-url="https://faire.myshopify.com/admin/oauth/authorize?""",
            """window.open(document.getElementById("top-level-redirect").dataset.url, "_top");""",
        )
        metricsClient.assertOAuthStartMetric()
    }

    @Test
    fun `throw if param missing or key validation fails`() {
        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(
                enterActionScope = true,
            ) {
                shopifySalesChannelAppHomeResourceAction.handle(
                    hmac = null,
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    timestamp = DEFAULT_TIMESTAMP,
                    locale = DEFAULT_LOCALE,
                )
            }
        }.isBadRequestContaining("No hmac")

        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(
                enterActionScope = true,
            ) {
                shopifySalesChannelAppHomeResourceAction.handle(
                    hmac = "hmac",
                    shopUrl = null,
                    timestamp = DEFAULT_TIMESTAMP,
                    locale = DEFAULT_LOCALE,
                )
            }
        }.isBadRequestContaining("No Shop")

        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(
                enterActionScope = true,
            ) {
                shopifySalesChannelAppHomeResourceAction.handle(
                    hmac = "hmac",
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    timestamp = null,
                    locale = DEFAULT_LOCALE,
                )
            }
        }.isBadRequestContaining("No timestamp")

        shopifySignatureValidator.failSignatureValidation = true
        assertThatThrownBy {
            actionScopedRequestInformationProvider.withRequestInformationOverride(
                rawQueryString = ShopifyAppTestDefaults.defaultQueryParams(),
                enterActionScope = true,
            ) {
                shopifySalesChannelAppHomeResourceAction.handle(
                    hmac = "fake_hmac",
                    shopUrl = DEFAULT_TEST_SHOP_URL,
                    timestamp = DEFAULT_TIMESTAMP,
                    locale = DEFAULT_LOCALE,
                )
            }
        }.isBadRequestContaining("Failed to validate hmac")

        metricsClient.assertNoOAuthStartMetric()
    }

    @Test
    fun `shopify sales channel settings are serialized to html`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        var html = generateHtmlFromHomeTemplate()
        assertThat(html).contains("settingsValues")
        assertThat(html).contains("\"ENABLE_SHOPIFY_SALES_CHANNEL_DRAFT_ORDERS_UI_TEST\":false")

        settingsMutator.writeSingleValue(TestSettings.ENABLE_SHOPIFY_SALES_CHANNEL_DRAFT_ORDERS_UI_TEST, true)

        html = generateHtmlFromHomeTemplate()
        assertThat(html).contains("\"ENABLE_SHOPIFY_SALES_CHANNEL_DRAFT_ORDERS_UI_TEST\":true")
    }

    @Test
    fun `signup prefill kill switch is serialized to html for unlinked store`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        settingsMutator.writeSingleValue(ShopifySalesChannelSetting.ENABLE_SHOPIFY_SIGNUP_PREFILL_261201, false)
        val disabledHtml = generateHtmlFromHomeTemplate()
        assertThat(disabledHtml).contains(
            "var appInstallationStatus = \"SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND\"",
            "\"ENABLE_SHOPIFY_SIGNUP_PREFILL_261201\":false",
        )

        settingsMutator.writeSingleValue(ShopifySalesChannelSetting.ENABLE_SHOPIFY_SIGNUP_PREFILL_261201, true)
        val enabledHtml = generateHtmlFromHomeTemplate()
        assertThat(enabledHtml).contains("\"ENABLE_SHOPIFY_SIGNUP_PREFILL_261201\":true")
    }

    @Test
    fun `settings memento is serialized to html`() {
        shopifyAppLinker.installSalesChannelApp("faire")
        val currentMemento = settingsMementoFactory.getCurrentForClient().jwt!!

        val html = generateHtmlFromHomeTemplate()
        assertThat(html).contains("var settingsMemento = \"$currentMemento\"")
    }

    @Test
    fun `shopify locale is serialized to html`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        assertThat(generateHtmlFromHomeTemplate())
            .contains("var localeKey = {\"country\":\"USA\",\"language\":\"ENG\"}")

        assertThat(generateHtmlFromHomeTemplate(locale = "fr-CA"))
            .contains("var localeKey = {\"country\":\"CAN\",\"language\":\"FRA\"}")

        // Don't throw if Shopify doesn't give us a locale — fallback to English instead
        assertThat(generateHtmlFromHomeTemplate(locale = null))
            .contains("var localeKey = {\"language\":\"ENG\"}")

        // Don't throw if Shopify gives a locale we don't support — fallback to English instead
        val unsupportedLocale = "vi-VN"
        assertThat(LocaleKey.parseOrNull(unsupportedLocale)).isNull()
        assertThat(generateHtmlFromHomeTemplate(locale = unsupportedLocale))
            .contains("var localeKey = {\"language\":\"ENG\"}")
    }

    @Test
    fun `datadog initialized in html`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        val html = generateHtmlFromHomeTemplate()

        assertThat(html).contains(
            "DD_RUM.init(",
            "sessionSampleRate: 100,",
            "sessionReplaySampleRate: 20,",
            "trackUserInteractions: true,",
            "allowedTracingUrls: [\n" +
                "                      /https:\\/\\/(?:.+\\.)?faire(?:integrations)(?:-stage)?\\.(?:com|team)/,\n" +
                "                    ]",
            "useCrossSiteSessionCookie: true",
            "DD_RUM.startSessionReplayRecording();",
        )
    }

    @Test
    fun `shopify sales channel app summary are serialized to html`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        val html = generateHtmlFromHomeTemplate()

        assertThat(html).contains("var shopifyStoreId = \"faire\"")
        assertThat(html).contains("var appInstallationStatus = \"SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND\"")
    }

    @Test
    fun `LCP hack is added to html`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        val html = generateHtmlFromHomeTemplate()

        assertThat(html).contains(
            "width=\"99999\"",
            "height=\"99999\"",
            "style=\"",
            "pointer-events: none;",
            "position: absolute;",
            "top: 0;",
            "left: 0;",
            "width: 99vw;",
            "height: 99vh;",
            "max-width: 99vw;",
            "max-height: 99vh;",
        )
    }

    @Test
    fun `vendor bundle url is added to html if present`() {
        shopifyAppLinker.installSalesChannelApp("faire")

        assertThat(generateHtmlFromHomeTemplate()).contains(
            "<script type=\"text/javascript\" src=\"test_vendorBundleUrl\" crossorigin=\"anonymous\"></script>",
        )

        val defaultEvent = frontendReleaseTestHelper.getDefaultFrontendReleaseEvent(SHOPIFY_SALES_CHANNEL_APP_NAME)
        val eventWithoutVendorBundleUrl = defaultEvent.copy(sha = defaultEvent.sha + "_new", assetManifest = mapOf())
        eventBus.simulatePublish(eventWithoutVendorBundleUrl)

        assertThat(generateHtmlFromHomeTemplate()).doesNotContain(
            "<script type=\"text/javascript\" src=\"test_vendorBundleUrl\" crossorigin=\"anonymous\"></script>",
        )
    }

    @Test
    fun `can successfully marshall an empty response`() {
        assertThatNoException().isThrownBy {
            assertThat(generateHtmlFromHomeTemplate()).isEmpty()
        }
    }

    private fun generateHtmlFromHomeTemplate(locale: String? = DEFAULT_LOCALE): String {
        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            shopifySalesChannelAppHomeResourceAction.handle(
                hmac = "hmac",
                shopUrl = "faire.myshopify.com",
                timestamp = DEFAULT_TIMESTAMP,
                locale = locale,
            )
        }

        return responseBodyAsString(response)
    }

    private fun responseBodyAsString(response: Response<Any>): String {
        val action = ShopifySalesChannelAppHomeResourceAction::handle.asAction(DispatchMechanism.GET)
        val marshaller = responseBodyMarshallerFactory.create(action)

        val buffer = Buffer()
        marshaller.responseBody(response.body).writeTo(buffer)
        return buffer.readUtf8()
    }

    @TestSetting
    object TestSettings : ObjectSettingsCollectionDefinition(ProductArea.SETTINGS) {
        val ENABLE_SHOPIFY_SALES_CHANNEL_DRAFT_ORDERS_UI_TEST: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
            identifierType = SettingIdentifierType.BrandToken,
            docs = "A flag to enable the UI for syncing orders as draft orders for the Shopify Sales Channel App",
            defaultValue = false,
            defaultTestValue = false,
            exposeToPages = exposeToPages(
                SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC,
                SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB,
                SettingsFrameworkMetadata.SerializeToClient.SHOPIFY_SALES_CHANNEL,
            ),
            notifyAfter = "2023-01-15",
        )
    }
}

private fun FakeMetricsClient.assertOAuthStartMetric() {
    with(getMetricsByTypeAndIdentifier(TypedMetric.MetricType.COUNTER, name = "shopify.oauth.start")!!.metric) {
        assertThat(value).isEqualTo(1.0)
        assertThat(dimensions).isEqualTo(mapOf("app" to "shopify_sales_channel_app"))
    }
}

private fun FakeMetricsClient.assertNoOAuthStartMetric() {
    assertThat(getMetricsByTypeAndIdentifier(TypedMetric.MetricType.COUNTER, name = "shopify.oauth.start")).isNull()
}
