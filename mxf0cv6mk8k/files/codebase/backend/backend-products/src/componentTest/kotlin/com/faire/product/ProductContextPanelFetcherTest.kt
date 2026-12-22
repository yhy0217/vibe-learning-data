package com.faire.product

import com.faire.BaseUrlProvider
import com.faire.DefaultBaseUrlProvider
import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.catalog.FakeBrandCatalogCurrencyProvider
import com.faire.brand.shop_preferences.ShopPreferencesCRUDService
import com.faire.brand.shop_preferences.ShopPreferencesDbSeeder
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.catalogs.products.inventory.resetFaireLocationOnHandInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.products.translateAllProducts
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.cache.CoreWireCacheTestUtils
import com.faire.core.cache.TestCachingModule
import com.faire.core.cache.WireCacheEntityModule
import com.faire.core.context_panel.SingleProductSection
import com.faire.core.env.Env
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.MergedResourceBundleCacheResetter
import com.faire.core.localization.RealBrandPreviewLocales
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.AccountDataProviderModule
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.location.UserSessionLocationModule
import com.faire.core.session.seedMap
import com.faire.geoip.FakeGeoIpProvider
import com.faire.geoip.GeoIpProvider
import com.faire.localization.DoubleFormatter
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.MoneyFormatter
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource.USER
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.preorder.PreorderableProductUtilsModule
import com.faire.prepack.BackendPrePackUtilsDataLoader
import com.faire.prepack.BatchProductCollectionLocalizedDataEventConsumer
import com.faire.prepack.ProductCollectionModule
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.product.translation.BackendProductUserTranslationFetcher
import com.faire.product.translation.ProductUserTranslationFetcher
import com.faire.products.inventory.BackendInventoryRouterModule
import com.faire.products.inventory.BackendProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.BackendProductOptionAvailableInventoryFetcherDataLoader
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OrderingProductInventoryCacheTtl
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.CollectionBundle.STORE_TYPE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.Retailer
import com.faire.session.SessionsClient
import com.faire.sessions.FakeSessionsClient
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsBinderModule
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.AudienceProfileLookupCache
import com.faire.settings.audience.NoOpAudienceProfileLookupCache
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.RetailerSeed
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val PRODUCT_NAME = "Kale Soup"
private const val PRODUCT_DESCRIPTION =
    "Experience the joy of nourishing your body with our ready-to-eat vegan Kale Soup"
private const val DRAFT_PRODUCT_NAME = "Draft Product"

@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
internal class ProductContextPanelFetcherTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductDynamoLocalizationModule,
            TestBackendProductLocalizedDataEventConsumerModule,
            SeededLocaleKeyModule,
            TestActionScopedCurrencyLocaleKeyModule(),
            FakeAmazonDynamoDbModule(),
            NoopEventPublisherModule,
            UserSessionLocationModule,
            AccountDataProviderModule,
            PreorderableProductUtilsModule,
            ProductCollectionModule,
            BackendInventoryRouterModule,
            ProductOptionInventoryEntitiesModule,
            ProductOwnershipCheckerModule,
            BackendProductOwnershipCheckerDataLoaderModule,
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
                    bind<ProductsCache>().to<DelegateCacheProductsCache>()
                    bind<DelegateCacheProductsCache.DelegateCacheLoader>().to<FakeDelegateCacheLoader>()
                    bind<ProductInformationEnhancer>().to<BackendProductInformationEnhancer>()
                    bind<ProductTaxProfileReader>().to<BackendProductTaxProfileReader>()
                    bind<ProductUserTranslationFetcher>().to<BackendProductUserTranslationFetcher>()
                    bind<ProductOptionAvailableInventoryFetcher>().to<BackendProductOptionAvailableInventoryFetcher>()
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<AudienceProfileLookupCache>().to<NoOpAudienceProfileLookupCache>()
                    bind<ProductOptionAvailableInventoryFetcher.DataLoader>()
                        .to<BackendProductOptionAvailableInventoryFetcherDataLoader>()
                    bind<MoneyChanger>().to<FakeMoneyChanger>()
                    bind<BrandCatalogCurrencyProvider>().to<FakeBrandCatalogCurrencyProvider>()
                    bind<EnhancedProductFetcher>().asEagerSingleton()
                    bind<MeasurementFormatter>().asEagerSingleton()
                    bind<MoneyFormatter>().asEagerSingleton()
                    bind<DoubleFormatter>().asEagerSingleton()
                    bind<ProductOptionPriceProvider>().asEagerSingleton()
                    bind<GeoSpecificPriceRetriever>().asEagerSingleton()
                    bind<GeoSpecificPricing>().asEagerSingleton()
                    bind<BrandPreviewInformationProvider>().asEagerSingleton()
                    bind<DefaultBaseUrlProvider>().asEagerSingleton()
                    bind<BaseUrlProvider>().asEagerSingleton()
                    bind<UrlFactory.Builder.Provider>().asEagerSingleton()
                    bind<MergedResourceBundleCacheResetter>().asEagerSingleton()
                }

                @Provides
                @Singleton
                @OrderingProductInventoryCacheTtl
                fun provideOrderingProductInventoryCacheTtl(): Long = Duration.ofMinutes(10).toMillis()
            },
        )
        .withClassUnderTest(
            ProductContextPanelFetcher::class,
            SingleProductContextPanelAssembler::class,
            BackendEnhancedProductFetcherDataLoader::class,
            BackendProductUserTranslationFetcher::class,
            BackendProductOptionAvailableInventoryFetcherDataLoader::class,
            BackendPrePackUtilsDataLoader::class,
            BackendProductEventConsumer::class,
            BackendProductOptionEventConsumer::class,
            BatchProductCollectionLocalizedDataEventConsumer::class,
        )
        .addOverrideModules(TestCachingModule(useRealWireAdapter = true), StringTranslatorModule)
        .build()

    @Inject
    private lateinit var fetcher: ProductContextPanelFetcher

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var shopPreferencesDbSeeder: ShopPreferencesDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var sessionDataProvider: GlobalTestSessionDataProvider

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var wireCacheTestUtils: CoreWireCacheTestUtils

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var usaRetailer: Retailer
    private lateinit var frenchRetailer: Retailer

    @Before
    fun setUp() {
        for (dynamoTable in wireCacheTestUtils.getDynamoTables()) {
            dynamoDBTableFactory.recreateTable(
                dynamoTable.getEnvSpecificTableName(env),
                DynamoDBKeySchema(dynamoTable.partitionKey, dynamoTable.sortKey),
            )
        }
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, FRENCH),
        )
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, FRENCH),
        )
        brandToken = brandDbSeeder.seed()
        shopPreferencesDbSeeder.seed(brandToken)
        usaRetailer = retailerDbSeeder.seed()
        frenchRetailer = retailerDbSeeder.seed(RetailerSeed(country = Country.FRA, localeKey = FRENCH))
    }

    @Test
    fun `returns basic product fields and brand product page url for brand session`() {
        val productToken = publishedProduct()
        useBrandSession()
        with(contextPanel(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(title).isEqualTo(PRODUCT_NAME)
            assertThat(description).isEqualTo(PRODUCT_DESCRIPTION)
            assertThat(inventoryStatusText).isNull()
            assertThat(productPageUrl).contains("/brand-portal/my-shop/products/$productToken")
        }
    }

    @Test
    fun `returns retailer product page url for retailer session`() {
        val productToken = publishedProduct()
        useRetailerSession()
        assertThat(contextPanel(productToken).productPageUrl).contains("/product/$productToken")
    }

    @Test
    fun `returns localized name and description for french retailer`() {
        val productToken = publishedProduct()
        serviceEventFixture.createProductTranslation(
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = PRODUCT_NAME, state = TRANSLATED, source = USER),
            descriptionTranslation = Translation(text = PRODUCT_DESCRIPTION, state = TRANSLATED, source = USER),
        )
        serviceEventFixture.translateAllProducts(listOf(FRENCH))

        useFrenchRetailerSession()
        with(contextPanel(productToken, FRENCH)) {
            assertThat(title).isEqualTo("fr:$PRODUCT_NAME")
            assertThat(description).isEqualTo("fr:$PRODUCT_DESCRIPTION")
        }
    }

    @Test
    fun `displays price for french retailer using retailer country`() {
        val productToken = publishedProduct(
            prices = listOf(buildUsaPrice(10_00L, 20_00L), buildEuropePrice(12_00L, 22_00L)),
        )
        useFrenchRetailerSession()
        with(contextPanel(productToken)) {
            assertThat(retailPrice).isEqualTo("MSRP €22.00")
            assertThat(wholesalePrice).isEqualTo("€12.00")
        }
    }

    @Test
    fun `displays inventory text only for product without options when inventory is tracked`() {
        val productWithoutOptionsToken = publishedProduct()
        val optionWithoutOptions = serviceEventFixture.getProductOptionsByProduct(productWithoutOptionsToken).single()
        val sizedProduct = sizedProduct()
        val sizedOptions = serviceEventFixture.getProductOptionsByProduct(sizedProduct.productToken)

        useBrandSession()
        assertThat(contextPanel(productWithoutOptionsToken).inventoryStatusText).isNull()
        assertThat(contextPanel(sizedProduct.productToken).inventoryStatusText).isNull()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productWithoutOptionsToken,
            productOptionToken = optionWithoutOptions.token,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = sizedProduct.productToken,
            productOptionToken = sizedOptions[0].token,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = sizedProduct.productToken,
            productOptionToken = sizedOptions[1].token,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )

        assertThat(contextPanel(productWithoutOptionsToken).inventoryStatusText).isEqualTo("10 available")
        assertThat(contextPanel(sizedProduct.productToken).inventoryStatusText).isNull()
    }

    @Test
    fun `displays inventory text summing brand and faire location stock`() {
        val productToken = publishedProduct()
        val optionToken = serviceEventFixture.getProductOptionsByProduct(productToken).single().token
        serviceEventFixture.createFaireInventoryLocation(brandToken)
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )
        serviceEventFixture.resetFaireLocationOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            onHandQuantity = InventoryQuantity.Quantity(50L),
        )

        useRetailerSession()
        assertThat(contextPanel(productToken).inventoryStatusText).isEqualTo("60 available")
        useBrandSession()
        assertThat(contextPanel(productToken).inventoryStatusText).isEqualTo("60 available")
    }

    @Test
    fun `displays prepacks as subsections for prepack product`() {
        val sizedProduct = sizedProduct(sizes = listOf("S", "M", "L"))
        addPrepack(sizedProduct, 1, 2, 1)
        useBrandSession()
        assertThat(contextPanel(sizedProduct.productToken).subsections).containsExactly(
            SingleProductSection.Subsection("Prepacks", "1-2-1; S-L"),
            SingleProductSection.Subsection("Size", "S, M, L"),
        )

        addPrepack(sizedProduct, 2, 2, 2)
        assertThat(contextPanel(sizedProduct.productToken).subsections).containsExactly(
            SingleProductSection.Subsection("Prepacks", "1-2-1; S-L, 2-2-2; S-L"),
            SingleProductSection.Subsection("Size", "S, M, L"),
        )
    }

    @Test
    fun `throws not found when retailer fetches draft product`() {
        val productToken = publishedProduct()
        serviceEventFixture.updateProduct(productToken) { it.copy(lifecycleState = Product.LifecycleState.DRAFT) }
        useRetailerSession()
        assertThatThrownBy { contextPanel(productToken) }.isNotFound()
    }

    @Test
    fun `throws not found when retailer fetches unpublished product`() {
        val productToken = publishedProduct()
        serviceEventFixture.updateProduct(productToken) { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) }
        useRetailerSession()
        assertThatThrownBy { contextPanel(productToken) }.isNotFound()
    }

    @Test
    fun `throws not found when retailer fetches soft deleted product`() {
        val productToken = publishedProduct()
        serviceEventFixture.deleteProduct(brandToken = brandToken, productToken = productToken)
        useRetailerSession()
        assertThatThrownBy { contextPanel(productToken) }.isNotFound()
    }

    @Test
    fun `returns draft product for owning brand`() {
        val productToken = publishedProduct(name = DRAFT_PRODUCT_NAME)
        serviceEventFixture.updateProduct(productToken) { it.copy(lifecycleState = Product.LifecycleState.DRAFT) }
        useBrandSession()
        with(contextPanel(productToken)) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(title).isEqualTo(DRAFT_PRODUCT_NAME)
        }
    }

    @Test
    fun `retailer sees only published options on published product with mixed lifecycle options`() {
        val sizedProduct = sizedProduct()
        serviceEventFixture.updateProductOption(sizedProduct.optionTokens[1]) { ev ->
            ev.copy(lifecycleState = Product.LifecycleState.DRAFT)
        }
        useBrandSession()
        assertThat(contextPanel(sizedProduct.productToken).subsections)
            .containsExactly(SingleProductSection.Subsection("Size", "S, M"))
        useRetailerSession()
        assertThat(contextPanel(sizedProduct.productToken).subsections)
            .containsExactly(SingleProductSection.Subsection("Size", "S"))
    }

    @Test
    fun `retailer does not see not for sale options on published product`() {
        val sizedProduct = sizedProduct()
        serviceEventFixture.updateProductOption(sizedProduct.optionTokens[1]) { ev ->
            ev.copy(state = Product.State.NOT_FOR_SALE)
        }
        useRetailerSession()
        assertThat(contextPanel(sizedProduct.productToken).subsections)
            .containsExactly(SingleProductSection.Subsection("Size", "S"))
    }

    private fun publishedProduct(
        name: String = PRODUCT_NAME,
        prices: List<ProductOption.Price> = listOf(),
    ): Token<PRODUCT> {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = name,
            description = PRODUCT_DESCRIPTION,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        val option = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            prices = prices.ifEmpty {
                listOf(buildUsaPrice(10_00L, 20_00L))
            },
        )
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrandForOption(option.token, brandToken)
        return productToken
    }

    private fun sizedProduct(sizes: List<String> = listOf("S", "M")): SizedProduct {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = PRODUCT_NAME,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        owningBrandCache.setOwningBrand(productToken, brandToken)
        val optionTokens = sizes.map { size ->
            val option = serviceEventFixture.createProductOption(
                brandToken = brandToken,
                productToken = productToken,
                productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = size)),
            )
            owningBrandCache.setOwningBrandForOption(option.token, brandToken)
            option.token
        }
        return SizedProduct(productToken, optionTokens)
    }

    private fun addPrepack(
        sizedProduct: SizedProduct,
        smallQuantity: Long,
        mediumQuantity: Long,
        largeQuantity: Long,
    ) {
        val quantityString = "$smallQuantity-$mediumQuantity-$largeQuantity"
        val options = serviceEventFixture.getProductOptionsByProduct(sizedProduct.productToken)
        serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Prepack: $quantityString",
            description = "$quantityString; S-L",
            bundle = STORE_TYPE,
            state = ProductCollection.State.PUBLISHED,
            ordering = 1,
            hasPreorders = false,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate(),
                    productOptionToken = options.single { option ->
                        option.productVariations.any { it.value == "S" }
                    }.token,
                    productToken = sizedProduct.productToken,
                    quantity = smallQuantity,
                    ordering = 1,
                ),
                ItemForCatalogSync(
                    token = Token.generate(),
                    productOptionToken = options.single { option ->
                        option.productVariations.any { it.value == "M" }
                    }.token,
                    productToken = sizedProduct.productToken,
                    quantity = mediumQuantity,
                    ordering = 2,
                ),
                ItemForCatalogSync(
                    token = Token.generate(),
                    productOptionToken = options.single { option ->
                        option.productVariations.any { it.value == "L" }
                    }.token,
                    productToken = sizedProduct.productToken,
                    quantity = largeQuantity,
                    ordering = 3,
                ),
            ),
            idempotenceToken = "idempotence-$quantityString-${Token.generate<TEST_TYPE>()}",
        )
        for (optionToken in sizedProduct.optionTokens) {
            serviceEventFixture.updateProductOption(optionToken) { ev ->
                ev.copy(soldInPrePacks = true)
            }
        }
    }

    private fun useBrandSession() {
        sessionDataProvider.set(FakeBrandSessionData(brandToken))
    }

    private fun useRetailerSession() {
        sessionDataProvider.set(FakeRetailerSessionData(usaRetailer.token!!.toToken()))
    }

    private fun useFrenchRetailerSession() {
        sessionDataProvider.set(FakeRetailerSessionData(frenchRetailer.token!!.toToken()))
    }

    private fun contextPanel(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): SingleProductSection {
        return actionScope.create(localeKey.seedMap()).inScope {
            fetcher.getProductContextPanel(productToken)
        }
    }

    private data class SizedProduct(
        val productToken: Token<PRODUCT>,
        val optionTokens: List<Token<PRODUCT_OPTION>>,
    )
}
