package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.brand.crm.CoreCrmSetting
import com.faire.common.fromJson
import com.faire.common.toExtendedIso8601
import com.faire.core.email.EmailAddress
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email_relayer.CreationEventType
import com.faire.email_relayer.FakeEmailRelayerAliasService
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.GetShopifyShopResponse
import com.faire.proto.shopify.ShopifyShop
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.syncpos.shopify.ShopifyShopIdQueries
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.common.hash.Hashing
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import software.amazon.awssdk.services.sqs.model.Message
import java.util.concurrent.TimeUnit

private const val SALES_CHANNEL_APP_ID = 1
private const val CUSTOMER_EMAIL = "test@faire.com"
private const val SQS_QUEUE_URL = "queue-url"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class ShopifyRelayEmailEventPusherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var emailRelayerAliasService: FakeEmailRelayerAliasService

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var faireOrder: InternalBrandOrder
    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.HOURS)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                customer = InternalBrandOrder.Customer(email = CUSTOMER_EMAIL),
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        shopifyClient = shopifyClientFactory.create(brandsPosTester.posLinkToken!!)
        emailRelayerAliasService.reset()
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, false)

        configVars.overrideConfigValue(BackendConfigKey.SHOPIFY_EVENTSINK_SQS_QUEUE_URL, SQS_QUEUE_URL)
        configVars.overrideConfigValue(
            configKey = BackendConfigKey.SHOPIFY_SALES_CHANNEL_APP_ID,
            configValue = SALES_CHANNEL_APP_ID.toString(),
        )
    }

    @Test
    fun `event pushing fails if unable to find Shopify shop ID`() {
        transactor.callPrimary { session ->
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandsPosTester.posLinkId!!)!!
            session.delete(dbShopifyShopId)
        }
        shopifyClient.getShopResponseOverride = GetShopifyShopResponse(ShopifyShop())

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(inMemoryJobs.pendingMessagesForQueue(SQS_QUEUE_URL)).isEmpty()
        assertThat(TestErrorAppender.removeLastMessageContaining("No shop ID found for")).isNotNull()
    }

    @Test
    fun `save fetched Shopify shop ID if unable to find shop ID in database`() {
        transactor.callPrimary { session ->
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandsPosTester.posLinkId!!)!!
            session.delete(dbShopifyShopId)
        }

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandsPosTester.posLinkId!!)).isNotNull()
        }
    }

    @Test
    fun `messages are pushed to queue with correct body and metadata`() {
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val timedMessage = inMemoryJobs.pendingMessagesForQueue(SQS_QUEUE_URL).single()
        assertThat(timedMessage.runAt).isEqualTo(clock.currentInstant()) // No publishing delay
        assertMessage(timedMessage.message)
    }

    @Test
    fun `messages are pushed to the queue url defined in a config var`() {
        val newQueueUrl = "new-$SQS_QUEUE_URL"
        configVars.overrideConfigValue(BackendConfigKey.SHOPIFY_EVENTSINK_SQS_QUEUE_URL, newQueueUrl)

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        assertThat(inMemoryJobs.pendingMessagesForQueue(SQS_QUEUE_URL)).isEmpty()
        assertThat(inMemoryJobs.pendingMessagesForQueue(newQueueUrl)).isNotEmpty()
    }

    @Test
    fun `message body API client id field comes from config var`() {
        val newAppId = SALES_CHANNEL_APP_ID + 1
        configVars.overrideConfigValue(BackendConfigKey.SHOPIFY_SALES_CHANNEL_APP_ID, newAppId.toString())

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertMessage(
            inMemoryJobs.pendingMessagesForQueue(SQS_QUEUE_URL).single().message,
            expectedAppId = newAppId,
        )
    }

    @Test
    fun `normalization and hashing matches Shopify`() {
        fun assertNormalizationAndHashing(
            vararg originalEmailAddressStrings: String,
            expectedNormalizedEmailAddress: String,
            expectedHash: String,
        ) {
            for (originalEmailAddressString in originalEmailAddressStrings) {
                val originalEmailAddress = EmailAddress(originalEmailAddressString)
                val normalizedEmail = ShopifyRelayEmailEventPusher.normalizeEmailAddressForShopify(originalEmailAddress)
                val hashedEmail = ShopifyRelayEmailEventPusher.hashEmailAddress(normalizedEmail)

                assertThat(normalizedEmail).isEqualTo(expectedNormalizedEmailAddress)
                assertThat(hashedEmail).isEqualTo(expectedHash)
            }
        }

        assertNormalizationAndHashing(
            "test@shopify.com",
            " tEsT@shopify.com ",
            "Test@Shopify.COM",
            expectedNormalizedEmailAddress = "test@shopify.com",
            expectedHash = "22eaaf85d405c1c2c46da8283f25b5ffd88b6c3bec5806d1011369b130826649",
        )

        assertNormalizationAndHashing(
            "john.doe@gmail.com",
            "  John.Doe@Gmail.com   ",
            "jo.hn.do.e@gmail.com",
            "john.doe+friend@gmail.com",
            "johndoe+friend@gmail.com",
            "johndoe+friend+other@gmail.com",
            expectedNormalizedEmailAddress = "johndoe@gmail.com",
            expectedHash = "06a240d11cc201676da976f7b49341181fd180da37cbe40a77432c0a366c80c3",
        )

        assertNormalizationAndHashing(
            "john.doe@shopify.com",
            expectedNormalizedEmailAddress = "john.doe@shopify.com",
            expectedHash = "6b0dc82fc109ae7be84bf5c5cc1ad3d8e8ebce628bd05710f18e18e709f0e95d",
        )

        assertNormalizationAndHashing(
            "johndoe+friend@shopify.com",
            expectedNormalizedEmailAddress = "johndoe+friend@shopify.com",
            expectedHash = "45e66c509fe299ac91b2a903baedd85706267a2ac5c8f64f532862f26ac607cd",
        )
    }

    private fun assertMessage(
        message: Message,
        expectedAppId: Int = configVars.getInt(BackendConfigKey.SHOPIFY_SALES_CHANNEL_APP_ID),
    ) {
        val messageBody = gson.fromJson<Map<String, String>>(message.body())
        val relayEmail = emailRelayerAliasService.createOrGetRelayEmailAliasAddress(
            EmailAddress(CUSTOMER_EMAIL),
            contextIdentifier = brandsPosTester.posMerchantId,
            creationEventType = CreationEventType.BRAND_ORDER_CREATION,
        )
        assertThat(messageBody).containsAllEntriesOf(
            mapOf(
                "event_type" to "identity_collected",
                "event_time" to clock.currentDateTime().toExtendedIso8601(),
                "email" to relayEmail.emailAddress,
                "email_sha256" to Hashing.sha256().hashString(CUSTOMER_EMAIL, Charsets.UTF_8).toString(),
            ),
        )
        val shopifyShopId = transactor.callPrimaryReadOnly { session ->
            ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandsPosTester.posLinkId!!)!!.shopifyId
        }
        val messageAttributes = message.messageAttributes().mapValues { (_, value) -> value.stringValue() }
        assertThat(messageAttributes).containsAllEntriesOf(
            mapOf(
                "version" to "unstable",
                "api_client_id" to expectedAppId.toString(),
                "shop_id" to shopifyShopId.toString(),
            ),
        )
    }
}
