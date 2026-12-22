package com.faire.shipping.fulfillment.service.shipbob

import com.faire.BaseUrlProvider
import com.faire.BaseUrlSubdomain
import com.faire.api.isForbidden
import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.SecretString
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobCreateWebhookRequest
import com.faire.vendor.shipbob.models.ShipbobWebhookSubscription
import com.faire.vendor.shipbob.models.ShipbobWebhookTopic
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobWebhookSubscriptionServiceTest {
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val baseUrlProvider = mockk<BaseUrlProvider>()
    private val secretConfigVars = mockk<SecretConfigVars>()
    private val env = mockk<Env>()
    private lateinit var service: ShipbobWebhookSubscriptionService

    private val testBrandToken = Token.generate<BRAND>()
    private val testWebhookUrl = "https://shipping.api.staging.faire.dev/api/shipbob/webhook"
    private val testParentWebhookUrl = "https://shipping.api.staging.faire.dev/api/shipbob/parent/webhook"
    private val testWebhookSecret = "test-webhook-secret"

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(any(), FulfillmentVendor.SHIPBOB) } returns
            SecretString("test-access-token")
        every { baseUrlProvider.getSubdomain(BaseUrlSubdomain.SHIPPING) } returns
            "https://shipping.api.staging.faire.dev".toHttpUrl()
        every { secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET) } returns
            RedactedString(testWebhookSecret)

        // Mock all env properties for isValidFaireDomain
        every { env.isProduction } returns false
        every { env.isStaging2Only } returns true
        every { env.isPrerelease } returns false
        every { env.isTest } returns false
        every { env.isSandbox } returns false

        service = ShipbobWebhookSubscriptionService(
            shipbobServiceApi = shipbobServiceApi,
            fulfillmentAuthenticationService = fulfillmentAuthenticationService,
            baseUrlProvider = baseUrlProvider,
            secretConfigVars = secretConfigVars,
            env = env,
        )
    }

    @Test
    fun `configures webhooks successfully with existing webhooks`() {
        // Given - 2 non-Faire webhooks and 1 Faire webhook
        createWebhook("https://old-webhook-1.com", listOf(ShipbobWebhookTopic.ORDER_SHIPPED))
        createWebhook("https://old-webhook-2.com", listOf(ShipbobWebhookTopic.ORDER_SHIPPED))
        createWebhook(testWebhookUrl, listOf(ShipbobWebhookTopic.ORDER_SHIPMENT_DELIVERED))

        // When - Configuring webhooks for the brand
        service.configureWebhooksForBrand(testBrandToken)

        // Then - Non-Faire webhooks are preserved, old Faire webhook deleted, new Faire webhook created
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(3) // 2 non-Faire + 1 new Faire webhook

        // Verify non-Faire webhooks are preserved
        val nonFaireWebhooks = allWebhooks.filter { it.url.startsWith("https://old-webhook") }
        assertThat(nonFaireWebhooks).hasSize(2)

        // Verify new Faire webhook is created with correct configuration
        val faireWebhooks = allWebhooks.filter { it.url == testWebhookUrl }
        assertThat(faireWebhooks).hasSize(1)
        val newWebhook = faireWebhooks.first()
        assertThat(newWebhook.url).isEqualTo(testWebhookUrl)
        assertThat(newWebhook.topics).containsExactly(
            ShipbobWebhookTopic.ORDER_SHIPPED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_DELIVERED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_EXCEPTION,
            ShipbobWebhookTopic.ORDER_SHIPMENT_ON_HOLD,
            ShipbobWebhookTopic.ORDER_SHIPMENT_CANCELLED,
        )
        assertThat(newWebhook.secret).isEqualTo(testWebhookSecret)
        assertThat(newWebhook.description).isEqualTo("Faire fulfillment webhook")
        assertThat(newWebhook.enabled).isTrue()
    }

    @Test
    fun `configures webhooks successfully with no existing webhooks`() {
        // Given - No existing webhooks
        assertThat(getAllWebhooks()).isEmpty()

        // When - Configuring webhooks for the brand
        service.configureWebhooksForBrand(testBrandToken)

        // Then - A new webhook is created
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(1)
        val newWebhook = allWebhooks.first()
        assertThat(newWebhook.url).isEqualTo(testWebhookUrl)
        assertThat(newWebhook.topics).containsExactly(
            ShipbobWebhookTopic.ORDER_SHIPPED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_DELIVERED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_EXCEPTION,
            ShipbobWebhookTopic.ORDER_SHIPMENT_ON_HOLD,
            ShipbobWebhookTopic.ORDER_SHIPMENT_CANCELLED,
        )
    }

    @Test
    fun `handles pagination when fetching many webhooks`() {
        // Given - 70 non-Faire webhooks and 5 Faire webhooks (more than one page)
        repeat(70) { index ->
            createWebhook(
                "https://old-webhook-$index.com",
                listOf(ShipbobWebhookTopic.ORDER_SHIPPED),
            )
        }
        repeat(5) {
            createWebhook(
                testWebhookUrl,
                listOf(ShipbobWebhookTopic.ORDER_SHIPPED),
            )
        }

        // When - Configuring webhooks for the brand
        service.configureWebhooksForBrand(testBrandToken)

        // Then - Non-Faire webhooks are preserved, all old Faire webhooks deleted, new Faire webhook created
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(71) // 70 non-Faire + 1 new Faire webhook

        // Verify non-Faire webhooks are preserved
        val nonFaireWebhooks = allWebhooks.filter { it.url.startsWith("https://old-webhook") }
        assertThat(nonFaireWebhooks).hasSize(70)

        // Verify only one Faire webhook remains (the new one)
        val faireWebhooks = allWebhooks.filter { it.url == testWebhookUrl }
        assertThat(faireWebhooks).hasSize(1)
        assertThat(faireWebhooks.first().description).isEqualTo("Faire fulfillment webhook")
    }

    @Test
    fun `throws exception when no access token available`() {
        // Given - No access token for the brand
        every { fulfillmentAuthenticationService.getAccessToken(testBrandToken, FulfillmentVendor.SHIPBOB) } returns null

        // When / Then - Throws ForbiddenException
        assertThatThrownBy {
            service.configureWebhooksForBrand(testBrandToken)
        }.isForbidden()
    }

    @Test
    fun `uses oauth access token when provided without reading credentials from DB`() {
        val oauthToken = "oauth-fresh-token"
        every { fulfillmentAuthenticationService.getAccessToken(any(), FulfillmentVendor.SHIPBOB) } returns null

        service.configureWebhooksForBrand(
            brandToken = testBrandToken,
            oauthAccessToken = SecretString(oauthToken),
        )

        verify(exactly = 0) { fulfillmentAuthenticationService.getAccessToken(any(), any()) }
        val allWebhooks = shipbobServiceApi.getWebhooks(
            authorization = "Bearer $oauthToken",
            recordsPerPage = null,
            cursor = null,
        ).execute().body()!!.items
        assertThat(allWebhooks).hasSize(1)
    }

    @Test
    fun `constructs correct webhook URL for different environments`() {
        // Given - Production environment
        every { baseUrlProvider.getSubdomain(BaseUrlSubdomain.SHIPPING) } returns
            "https://shipping.api.faire.com".toHttpUrl()

        // When - Configuring webhooks
        service.configureWebhooksForBrand(testBrandToken)

        // Then - Webhook URL is for production
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(1)
        assertThat(allWebhooks.first().url).isEqualTo("https://shipping.api.faire.com/api/shipbob/webhook")
    }

    @Test
    fun `uses correct secret from config`() {
        // Given - A custom secret value
        val customSecret = "custom-webhook-secret-value"
        every { secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET) } returns
            RedactedString(customSecret)

        // When - Configuring webhooks
        service.configureWebhooksForBrand(testBrandToken)

        // Then - The webhook is created with the custom secret
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(1)
        assertThat(allWebhooks.first().secret).isEqualTo(customSecret)
    }

    @Test
    fun `is idempotent when called multiple times`() {
        // Given - Initial webhook configuration
        service.configureWebhooksForBrand(testBrandToken)
        val firstWebhook = getAllWebhooks().first()

        // When - Configuring webhooks again for the same brand
        service.configureWebhooksForBrand(testBrandToken)

        // Then - Only one webhook exists (the old one was deleted and a new one created)
        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks).hasSize(1)

        // And - The webhook ID is different (it's a new webhook)
        assertThat(allWebhooks.first().id).isNotEqualTo(firstWebhook.id)

        // But - Configuration is the same
        assertThat(allWebhooks.first().url).isEqualTo(testWebhookUrl)
        assertThat(allWebhooks.first().topics).containsExactly(
            ShipbobWebhookTopic.ORDER_SHIPPED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_DELIVERED,
            ShipbobWebhookTopic.ORDER_SHIPMENT_EXCEPTION,
            ShipbobWebhookTopic.ORDER_SHIPMENT_ON_HOLD,
            ShipbobWebhookTopic.ORDER_SHIPMENT_CANCELLED,
        )
    }

    @Test
    fun `brand reconfigure does not delete parent webhook subscriptions`() {
        createWebhook(testParentWebhookUrl, listOf(ShipbobWebhookTopic.ORDER_SHIPPED))
        createWebhook(testWebhookUrl, listOf(ShipbobWebhookTopic.ORDER_SHIPPED))

        service.configureWebhooksForBrand(testBrandToken)

        val allWebhooks = getAllWebhooks()
        assertThat(allWebhooks.map { it.url }).contains(testParentWebhookUrl)
        assertThat(allWebhooks.filter { it.url == testWebhookUrl }).hasSize(1)
    }

    @Test
    fun `parent URL is not a Faire brand webhook`() {
        createWebhook(testParentWebhookUrl, listOf(ShipbobWebhookTopic.ORDER_SHIPPED))
        val parentWebhook = getAllWebhooks().single { it.url == testParentWebhookUrl }

        assertThat(service.isFaireBrandWebhook(parentWebhook)).isFalse()
    }

    @Test
    fun `brand URL is a Faire brand webhook`() {
        createWebhook(testWebhookUrl, listOf(ShipbobWebhookTopic.ORDER_SHIPPED))
        val brandWebhook = getAllWebhooks().single { it.url == testWebhookUrl }

        assertThat(service.isFaireBrandWebhook(brandWebhook)).isTrue()
    }

    // Helper methods to interact with FakeShipbobServiceApi
    private fun createWebhook(url: String, topics: List<ShipbobWebhookTopic>) {
        shipbobServiceApi.createWebhook(
            authorization = "Bearer test-access-token",
            request = ShipbobCreateWebhookRequest(
                url = url,
                topics = topics,
            ),
        ).execute()
    }

    private fun getAllWebhooks(): List<ShipbobWebhookSubscription> {
        return shipbobServiceApi.getWebhooks(
            authorization = "Bearer test-access-token",
            recordsPerPage = null,
            cursor = null,
        ).execute().body()!!.items
    }
}
