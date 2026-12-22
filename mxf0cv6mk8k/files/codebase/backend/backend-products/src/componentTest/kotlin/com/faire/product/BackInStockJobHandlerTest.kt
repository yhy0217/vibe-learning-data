package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.images.DbImage
import com.faire.images.ImageDbSeeder
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerStore
import com.faire.retailers.notifications.FakeRetailerUserNotificationManager
import com.faire.retailers.notifications.FakeRetailerUserNotificationManagerModule
import com.faire.retailers.notifications.RetailerUserNotificationSetting.ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105
import com.faire.retailers.notifications.data.BackInStockPushPersistedNotificationData
import com.faire.settings.SettingsMutator
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.ownerToken
import com.faire.users.retailerToken
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeFakeModule
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val CRDB_PRODUCT_NAME = "CRDB product name"
private const val DYNAMO_PRODUCT_NAME = "Dynamo product name"
private const val PARENT_PRODUCT_IMAGE_URL = "https://example.com/parent-product.jpg"
private const val RESTOCKED_OPTION_IMAGE_URL = "https://example.com/restocked-option.jpg"
private const val SIBLING_OPTION_IMAGE_URL = "https://example.com/sibling-option.jpg"

// Shared across methods to match the cached injector's bound instance; per-instance mocks go stale.
private val backInStockBrazeEventSender = mockk<BackInStockBrazeEventSender>(relaxed = true)

@TagProductArea(ProductArea.INVENTORY)
internal class BackInStockJobHandlerTest {

    private val hubNotificationToken = Token.generate<RETAILER_USER_NOTIFICATION>()

    private var sentEventParameters: BackInStockBrazeEventParameters? = null
    private var sentSubUserToken: Token<USER>? = null

    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbAccountUser::class,
            DbBackendProductOption::class,
            DbBrand::class,
            DbImage::class,
            DbRetailer::class,
            DbRetailerStore::class,
            DbUser::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            BrazeFakeModule,
            FakeRetailerUserNotificationManagerModule,
            TestBackendProductDynamoLocalizationModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<EnsureProductReplicationFromCatalogsService>().toInstance(mockk(relaxed = true))
                    bind<BackInStockBrazeEventSender>().toInstance(backInStockBrazeEventSender)
                    MapBinder.newMapBinder(
                        binder(),
                        object : TypeLiteral<Class<out BrazeEventParameters>>() {},
                        object : TypeLiteral<BrazeEventName>() {},
                    )
                }
            },
        )
        .withClassUnderTest(BackInStockJobHandler::class)
        .build()

    @Inject
    private lateinit var backInStockJobHandler: BackInStockJobHandler

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var imageDbSeeder: ImageDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var backInStockEventSubscriptionDbSeeder: BackInStockEventSubscriptionDbSeeder

    @Inject
    private lateinit var retailerUserNotificationManager: FakeRetailerUserNotificationManager

    @Inject
    private lateinit var dynamoTranslationSeeder: ProductDynamoTranslationSeeder

    @Inject
    private lateinit var gson: Gson

    @Before
    fun setUp() {
        retailerUserNotificationManager.notificationTokenToReturn = hubNotificationToken
        every {
            backInStockBrazeEventSender.compileAndSendForRetailer(
                retailerToken = any(),
                eventParameters = any(),
                subUserToken = any(),
                overrideRecipientUserToken = any(),
            )
        } answers {
            sentEventParameters = secondArg()
            sentSubUserToken = thirdArg()
        }
    }

    @Test
    fun `creates a persisted hub notification and forwards its token to the braze event sender for a user-level subscription in the treatment arm`() {
        val retailer = retailerDbSeeder.seed()
        val retailerToken = retailer.retailerToken()
        val ownerToken = retailer.ownerToken()
        val productToken = serviceEventFixture.createForSaleProduct(brandDbSeeder.seed())
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)
        backInStockEventSubscriptionDbSeeder.seed(productToken.id, recipientIdentifier = ownerToken.id)

        backInStockJobHandler.handle(BackInStockJob(productToken = productToken))

        assertThat(sentSubUserToken).isEqualTo(ownerToken)
        assertThat(sentEventParameters).isEqualTo(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = null,
                retailerToken = retailerToken,
                notificationToken = hubNotificationToken,
            ),
        )
        assertThat(retailerUserNotificationManager.lastCreatedSerializedData).isNotNull()
    }

    @Test
    fun `does not create a hub notification for the control arm of the rich hub persistence experiment`() {
        val retailer = retailerDbSeeder.seed()
        val retailerToken = retailer.retailerToken()
        val ownerToken = retailer.ownerToken()
        val productToken = serviceEventFixture.createForSaleProduct(brandDbSeeder.seed())
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, false)
        backInStockEventSubscriptionDbSeeder.seed(productToken.id, recipientIdentifier = ownerToken.id)

        backInStockJobHandler.handle(BackInStockJob(productToken = productToken))

        assertThat(sentSubUserToken).isEqualTo(ownerToken)
        assertThat(sentEventParameters).isEqualTo(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = null,
                retailerToken = retailerToken,
                notificationToken = null,
            ),
        )
        assertThat(retailerUserNotificationManager.lastCreatedSerializedData).isNull()
    }

    @Test
    fun `does not create a hub notification for a retailer-level subscription`() {
        val retailer = retailerDbSeeder.seed()
        val retailerToken = retailer.retailerToken()
        val productToken = serviceEventFixture.createForSaleProduct(brandDbSeeder.seed())
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)
        backInStockEventSubscriptionDbSeeder.seed(productToken.id, recipientIdentifier = retailerToken.id)

        backInStockJobHandler.handle(BackInStockJob(productToken = productToken))

        assertThat(sentSubUserToken).isNull()
        assertThat(sentEventParameters).isEqualTo(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = null,
                retailerToken = retailerToken,
                notificationToken = null,
            ),
        )
    }

    @Test
    fun `persisted hub notification uses the dynamo product name`() {
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(productToken, DYNAMO_PRODUCT_NAME)

        handleForUserLevelSubscription(productToken)

        assertThat(persistedProductName()).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `persisted hub notification reuses the dynamo product name across subscribers sharing a locale`() {
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(productToken, DYNAMO_PRODUCT_NAME)
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)
        seedUserLevelSubscription(productToken)
        seedUserLevelSubscription(productToken)

        backInStockJobHandler.handle(BackInStockJob(productToken = productToken))

        assertThat(persistedProductName()).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `persisted hub notification falls back to the crdb product name when dynamo has no translation`() {
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)

        handleForUserLevelSubscription(productToken)

        assertThat(persistedProductName()).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `persisted hub notification falls back to the crdb product name when dynamo returns empty text`() {
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(productToken, translatedName = "")

        handleForUserLevelSubscription(productToken)

        assertThat(persistedProductName()).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `persisted hub notification uses the crdb product name when the dynamo gate is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(productToken, DYNAMO_PRODUCT_NAME)

        handleForUserLevelSubscription(productToken)

        assertThat(persistedProductName()).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `persisted hub notification expires seven days after the restock`() {
        val productToken = seedForSaleProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)

        handleForUserLevelSubscription(productToken)

        assertThat(persistedData().presetExpiresAt).isEqualTo(clock.currentDateTime().plusDays(7))
    }

    @Test
    fun `persisted hub notification uses the image of the restocked option`() {
        val (productToken, optionToken) = seedProductWithOption(
            productImageUrl = PARENT_PRODUCT_IMAGE_URL,
            optionImageUrl = RESTOCKED_OPTION_IMAGE_URL,
        )

        handleForUserLevelSubscription(productToken, optionToken)

        assertThat(persistedData().productImageUrl).isEqualTo(RESTOCKED_OPTION_IMAGE_URL)
    }

    @Test
    fun `persisted hub notification falls back to the parent product image when the restocked option has none`() {
        val (productToken, optionToken) = seedProductWithOption(
            productImageUrl = PARENT_PRODUCT_IMAGE_URL,
            optionImageUrl = null,
        )

        handleForUserLevelSubscription(productToken, optionToken)

        assertThat(persistedData().productImageUrl).isEqualTo(PARENT_PRODUCT_IMAGE_URL)
    }

    @Test
    fun `persisted hub notification has no image when neither the restocked option nor the product has one`() {
        val (productToken, optionToken) = seedProductWithOption(productImageUrl = null, optionImageUrl = null)

        handleForUserLevelSubscription(productToken, optionToken)

        assertThat(persistedData().productImageUrl).isNull()
    }

    @Test
    fun `persisted hub notification uses the product image for a product-level restock`() {
        val (productToken, _) = seedProductWithOption(
            productImageUrl = PARENT_PRODUCT_IMAGE_URL,
            optionImageUrl = RESTOCKED_OPTION_IMAGE_URL,
        )

        handleForUserLevelSubscription(productToken)

        assertThat(persistedData().productImageUrl).isEqualTo(PARENT_PRODUCT_IMAGE_URL)
    }

    @Test
    fun `persisted hub notification does not use a sibling option's image for an option-level restock`() {
        val brandToken = brandDbSeeder.seed()
        val product = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
            images = listOf(),
        )
        val restockedOption = serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
            images = listOf(),
        )
        serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
            images = listOf(imageDbSeeder.seedImage(Image(url = SIBLING_OPTION_IMAGE_URL))),
        )

        handleForUserLevelSubscription(product.token, restockedOption.token)

        assertThat(persistedData().productImageUrl).isNull()
    }

    private fun seedProductWithOption(
        productImageUrl: String?,
        optionImageUrl: String?,
    ): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        val brandToken = brandDbSeeder.seed()
        val product = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
            images = listOfNotNull(productImageUrl?.let { imageDbSeeder.seedImage(Image(url = it)) }),
        )
        val option = serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
            images = listOfNotNull(optionImageUrl?.let { imageDbSeeder.seedImage(Image(url = it)) }),
        )
        return product.token to option.token
    }

    private fun seedForSaleProduct(brandToken: Token<BRAND>, name: String): Token<PRODUCT> =
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = name,
            lifecycleState = PUBLISHED,
            saleState = FOR_SALE,
        ).token

    private fun handleForUserLevelSubscription(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
    ) {
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)
        seedUserLevelSubscription(productToken, productOptionToken)

        backInStockJobHandler.handle(BackInStockJob(productToken = productToken, productOptionToken = productOptionToken))
    }

    private fun seedUserLevelSubscription(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
    ) {
        val ownerToken = retailerDbSeeder.seed().ownerToken()
        backInStockEventSubscriptionDbSeeder.seed(
            eventIdentifier = (productOptionToken?.id ?: productToken.id),
            recipientIdentifier = ownerToken.id,
        )
    }

    private fun persistedData(): BackInStockPushPersistedNotificationData {
        val serializedData = retailerUserNotificationManager.lastCreatedSerializedData!!
        return gson.fromJson(serializedData, BackInStockPushPersistedNotificationData::class.java)
    }

    private fun persistedProductName(): String? = persistedData().productName
}
