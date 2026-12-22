package com.faire.product.localization

import com.faire.brand.BrandDbSeeder
import com.faire.brand.shop_preferences.ShopPreferencesCRUDService
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.translateAllProducts
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.CoreWireCacheTestUtils
import com.faire.core.cache.TestCachingModule
import com.faire.core.cache.WireCacheEntityModule
import com.faire.core.env.Env
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.toKey
import com.faire.core.inject.typeLiteral
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.RealBrandPreviewLocales
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.AccountDataProviderModule
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SeededForCurrentUser
import com.faire.core.session.location.UserSessionLocationModule
import com.faire.geoip.FakeGeoIpProvider
import com.faire.geoip.GeoIpProvider
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource.USER
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.persistence.Transactor
import com.faire.preorder.PreorderableProductUtilsModule
import com.faire.prepack.BackendPrePackUtilsDataLoader
import com.faire.prepack.BatchProductCollectionLocalizedDataEventConsumer
import com.faire.prepack.ProductCollectionModule
import com.faire.product.BackendEnhancedProductFetcherDataLoader
import com.faire.product.BackendProductEventConsumer
import com.faire.product.BackendProductInformationEnhancer
import com.faire.product.BackendProductOptionEventConsumer
import com.faire.product.BackendProductTaxProfileReader
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductOption
import com.faire.product.EnhancedProductFetcher
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductTaxProfileReader
import com.faire.product.TestBackendProductDynamoLocalizationModule
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.TestBackendProductLocalizedDataEventConsumerModule
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.product.translation.BackendProductUserTranslationFetcher
import com.faire.product.translation.ProductUserTranslationFetcher
import com.faire.products.inventory.BackendInventoryRouterModule
import com.faire.products.inventory.BackendProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.BackendProductOptionAvailableInventoryFetcherDataLoader
import com.faire.products.inventory.OrderingProductInventoryCacheTtl
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.UserTranslatedString
import com.faire.session.SessionsClient
import com.faire.sessions.FakeSessionsClient
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsBinderModule
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.AudienceProfileLookupCache
import com.faire.settings.audience.NoOpAudienceProfileLookupCache
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.Optional

@TagProductArea(ProductArea.TRANSLATIONS)
@MiskTest(startService = true)
internal class RetailerFacingProductLocalizationTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductDynamoLocalizationModule,
            TestBackendProductLocalizedDataEventConsumerModule,
            SeededLocaleKeyModule,
            FakeAmazonDynamoDbModule(),
            NoopEventPublisherModule,
            UserSessionLocationModule,
            AccountDataProviderModule,
            MoneyModule,
            PreorderableProductUtilsModule,
            ProductCollectionModule,
            BackendInventoryRouterModule,
            ProductOptionInventoryEntitiesModule,
            SettingsBinderModule.buildCollections(CatalogsInventorySetting),
            object : KAbstractModule() {
                override fun configure() {
                    bind<EnhancedProductFetcher.DataLoader>().to<BackendEnhancedProductFetcherDataLoader>()
                    bind<ShopPreferencesFetcher>().to<ShopPreferencesCRUDService>()
                    install(WireCacheEntityModule.create<Product, DbBackendProduct>())
                    install(WireCacheEntityModule.create<ProductOption, DbBackendProductOption>())
                    bind<BrandPreviewLocales>().to<RealBrandPreviewLocales>()
                    bind<GeoIpProvider>().to<FakeGeoIpProvider>()
                    bind<SessionsClient>().to<FakeSessionsClient>()
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    bind<ProductInformationEnhancer>().to<BackendProductInformationEnhancer>()
                    bind<ProductTaxProfileReader>().to<BackendProductTaxProfileReader>()
                    bind<ProductUserTranslationFetcher>().to<BackendProductUserTranslationFetcher>()
                    bind<ProductOptionAvailableInventoryFetcher>().to<BackendProductOptionAvailableInventoryFetcher>()
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<AudienceProfileLookupCache>().to<NoOpAudienceProfileLookupCache>()
                    bind<ProductOptionAvailableInventoryFetcher.DataLoader>()
                        .to<BackendProductOptionAvailableInventoryFetcherDataLoader>()
                }

                @Provides
                @Singleton
                @OrderingProductInventoryCacheTtl
                fun provideOrderingProductInventoryCacheTtl(): Long = Duration.ofMinutes(10).toMillis()
            },
        )
        .withClassUnderTest(
            BackendEnhancedProductFetcherDataLoader::class,
            BackendProductUserTranslationFetcher::class,
            BackendProductOptionAvailableInventoryFetcherDataLoader::class,
            BackendPrePackUtilsDataLoader::class,
            BackendProductEventConsumer::class,
            BackendProductOptionEventConsumer::class,
            BatchProductCollectionLocalizedDataEventConsumer::class,
        )
        .addOverrideModules(TestCachingModule(useRealWireAdapter = true))
        .buildMiskTestModule(RetailerFacingProductLocalizationTest::class)

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var wireCacheTestUtils: CoreWireCacheTestUtils

    @Inject
    private lateinit var enhancedProductFetcher: EnhancedProductFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var sessionDataProvider: GlobalTestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    private val frPrefix = "fr:"

    private val locales = setOf(
        LocaleKey.ENGLISH,
        LocaleKey.FRENCH,
    )

    @BeforeEach
    fun setup() {
        for (dynamoTable in wireCacheTestUtils.getDynamoTables()) {
            dynamoDBTableFactory.recreateTable(
                dynamoTable.getEnvSpecificTableName(env),
                DynamoDBKeySchema(dynamoTable.partitionKey, dynamoTable.sortKey),
            )
        }
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
    }

    @Test
    fun `product name and description are localized`() {
        val brandToken = brandDbSeeder.seed()
        sessionDataProvider.set(FakeBrandSessionData(brandToken))

        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product Name",
            description = "Product Description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        val optionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
        ).token
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        serviceEventFixture.createProductTranslation(
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Product Name", state = TRANSLATED, source = USER),
            descriptionTranslation = Translation(text = "Product Description", state = TRANSLATED, source = USER),
        )

        serviceEventFixture.translateAllProducts(listOf(LocaleKey.FRENCH))

        with(getEnhancedProduct(productToken, LocaleKey.ENGLISH)) {
            assertThat(userTranslatedProductName).isEqualTo(
                UserTranslatedString(
                    translated = "Product Name",
                    original = null,
                    originalLocaleId = null,
                ),
            )
            assertThat(userTranslatedProductDescription).isEqualTo(
                UserTranslatedString(
                    translated = "Product Description",
                    original = null,
                    originalLocaleId = null,
                ),
            )
        }

        with(getEnhancedProduct(productToken, LocaleKey.FRENCH)) {
            assertThat(userTranslatedProductName).isEqualTo(
                UserTranslatedString(
                    translated = "${frPrefix}Product Name",
                    original = "Product Name",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(userTranslatedProductDescription).isEqualTo(
                UserTranslatedString(
                    translated = "${frPrefix}Product Description",
                    original = "Product Description",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
        }
    }

    @Test
    fun `product text is available in the original locale in product collections`() {
        val brandToken = brandDbSeeder.seed()
        sessionDataProvider.set(FakeBrandSessionData(brandToken))

        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product Name",
            description = "Product Description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        // Create prepack items for the two variations (L and XL)
        val prepackItems = listOf("L" to 1, "XL" to 2).map { (size, ordering) ->
            val option = serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = productToken,
                productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = size)),
            )
            owningBrandCache.setOwningBrandForOption(option.token, brandToken)
            ProductCollectionEvent.ItemForCatalogSync(
                token = Token.generate(),
                productOptionToken = option.token,
                productToken = productToken,
                quantity = 2,
                ordering = ordering,
            )
        }

        serviceEventFixture.createProductTranslation(
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Product Name", state = TRANSLATED, source = USER),
            descriptionTranslation = Translation(text = "Product Description", state = TRANSLATED, source = USER),
        )
        serviceEventFixture.translateAllProducts(listOf(LocaleKey.FRENCH))

        serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Pack A",
            description = null,
            bundle = ProductCollection.CollectionBundle.STORE_TYPE,
            state = ProductCollection.State.PUBLISHED,
            ordering = 1,
            hasPreorders = false,
            items = prepackItems,
            idempotenceToken = "pack-a-${Token.generate<TEST_TYPE>()}",
        )

        with(getEnhancedProduct(productToken, LocaleKey.ENGLISH).prePacks.single()) {
            assertThat(productNames[productToken.id]).isEqualTo(
                UserTranslatedString(
                    translated = "Product Name",
                    original = "Product Name",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(productDescriptions[productToken.id]).isEqualTo(
                UserTranslatedString(
                    translated = "Product Description",
                    original = "Product Description",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
        }

        with(getEnhancedProduct(productToken, LocaleKey.FRENCH).prePacks.single()) {
            assertThat(productNames[productToken.id]).isEqualTo(
                UserTranslatedString(
                    translated = "${frPrefix}Product Name",
                    original = "Product Name",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(productDescriptions[productToken.id]).isEqualTo(
                UserTranslatedString(
                    translated = "${frPrefix}Product Description",
                    original = "Product Description",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
        }
    }

    private fun getEnhancedProduct(
        productToken: Token<PRODUCT>,
        userLocaleKey: LocaleKey,
    ): EnhancedProductFetcher.EnhancedProductData {
        val seededLocaleKey = typeLiteral<Optional<LocaleKey>>().toKey(SeededForCurrentUser::class.java)
        return actionScoper.with(mapOf(seededLocaleKey to Optional.of(userLocaleKey))) {
            transactor.callReplicaReadOnly { session ->
                enhancedProductFetcher.getEnhancedProduct(
                    session = session,
                    productToken = productToken,
                    overrideLocaleKey = null,
                    includeInactivePrepacks = false,
                    mergePrepacksIntoOptions = false,
                    includeNotForIndividualSaleOptions = true,
                    includeBackordered = true,
                    includeTranslationOverrides = false,
                )
            }
        }
    }
}
