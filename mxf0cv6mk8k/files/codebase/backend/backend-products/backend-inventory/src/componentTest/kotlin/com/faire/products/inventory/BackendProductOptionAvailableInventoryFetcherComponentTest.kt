package com.faire.products.inventory

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.redis.FakeRedisClient
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsBinderModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.test.asserts.containsExactly
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.INVENTORY)
internal class BackendProductOptionAvailableInventoryFetcherComponentTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<ProductOptionAvailableInventoryFetcher.DataLoader>()
                        .to<BackendProductOptionAvailableInventoryFetcherDataLoader>()
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                }

                @Provides
                @Singleton
                @OrderingProductInventoryCacheTtl
                fun provideOrderingProductInventoryCacheTtl(): Long = Duration.ofMinutes(10).toMillis()
            },
        )
        .withClassUnderTest(BackendProductOptionAvailableInventoryFetcher::class)
        .build()

    @Inject
    private lateinit var fetcher: BackendProductOptionAvailableInventoryFetcher

    @Inject
    private lateinit var dataLoader: BackendProductOptionAvailableInventoryFetcherDataLoader

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var availableOptionToken: Token<PRODUCT_OPTION>
    private lateinit var unavailableOptionToken: Token<PRODUCT_OPTION>
    private lateinit var oversoldOptionToken: Token<PRODUCT_OPTION>

    private lateinit var availableKey: OptionInventoryKey
    private lateinit var unavailableKey: OptionInventoryKey
    private lateinit var oversoldKey: OptionInventoryKey

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        productToken = seedProduct()

        availableOptionToken = seedOption(productToken, "available")
        unavailableOptionToken = seedOption(productToken, "unavailable")
        oversoldOptionToken = seedOption(productToken, "oversold")

        availableKey = OptionInventoryKey(productToken, availableOptionToken)
        unavailableKey = OptionInventoryKey(productToken, unavailableOptionToken)
        oversoldKey = OptionInventoryKey(productToken, oversoldOptionToken)

        seedOnHandInventory(productToken, availableOptionToken, Quantity(10L))
        seedOnHandInventory(productToken, unavailableOptionToken, Untracked)
        seedOnHandInventory(productToken, oversoldOptionToken, Quantity(-10L))
    }

    @Test
    fun `getAvailableUnits reads from ProductOption availableUnits and caches results`() {
        redisClient.reset()
        val keys = setOf(availableKey, unavailableKey, oversoldKey)

        assertThat(fetcher.getAvailableUnits(keys)).containsExactly(
            availableKey to Quantity(10L),
            unavailableKey to Untracked,
            oversoldKey to Quantity(-10L),
        )
        assertThat(redisClient.mGetCount.get()).isEqualTo(1)
        assertThat(redisClient.successfulGetsCount.get()).isEqualTo(0)

        // second query should have identical results, but should have hit redis instead.
        assertThat(fetcher.getAvailableUnits(keys)).containsExactly(
            availableKey to Quantity(10L),
            unavailableKey to Untracked,
            oversoldKey to Quantity(-10L),
        )
        assertThat(redisClient.mGetCount.get()).isEqualTo(2)
        assertThat(redisClient.successfulGetsCount.get()).isEqualTo(3)
    }

    @Test
    fun `getAvailableUnits omits options that do not exist`() {
        redisClient.reset()
        val unknownKey = OptionInventoryKey(productToken, Token.generate<PRODUCT_OPTION>())

        assertThat(fetcher.getAvailableUnits(setOf(availableKey, unknownKey))).containsExactly(
            availableKey to Quantity(10L),
        )
    }

    @Test
    fun `getAvailableUnits omits options known to catalogs but not yet replicated to inventory`() {
        redisClient.reset()
        val unreplicatedOptionToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrandForOption(unreplicatedOptionToken, brandToken)
        val unreplicatedKey = OptionInventoryKey(productToken, unreplicatedOptionToken)

        assertThat(fetcher.getAvailableUnits(setOf(availableKey, unreplicatedKey))).containsExactly(
            availableKey to Quantity(10L),
        )
    }

    @Test
    fun `getAvailableUnits omits keys whose option token is not a product option token`() {
        redisClient.reset()
        val prePackKey = OptionInventoryKey(productToken, Token.generate<PREPACK>().id.toToken<PRODUCT_OPTION>())

        assertThat(fetcher.getAvailableUnits(setOf(availableKey, prePackKey))).containsExactly(
            availableKey to Quantity(10L),
        )
    }

    @Test
    fun `getAvailableUnitsForProducts reads from ProductOption availableUnits regardless of chunk size`() {
        // multiple chunks
        dataLoader.productOptionsChunkSize = 1
        assertThat(fetcher.getAvailableUnitsForProducts(setOf(productToken))).containsExactly(
            availableKey to Quantity(10L),
            unavailableKey to Untracked,
            oversoldKey to Quantity(-10L),
        )

        // single chunk
        dataLoader.productOptionsChunkSize = 20
        assertThat(fetcher.getAvailableUnitsForProducts(setOf(productToken))).containsExactly(
            availableKey to Quantity(10L),
            unavailableKey to Untracked,
            oversoldKey to Quantity(-10L),
        )
    }

    @Test
    fun `augmentProductOptionsWithAvailableUnits populates availableUnits from persisted inventory`() {
        val secondProductToken = seedProduct()
        val secondOptionToken = seedOption(secondProductToken, "second")
        seedOnHandInventory(secondProductToken, secondOptionToken, Quantity(5L))

        val strippedProduct = productWithOptions(
            productToken,
            availableOptionToken to null,
            unavailableOptionToken to null,
            oversoldOptionToken to null,
        )
        val strippedSecondProduct = productWithOptions(secondProductToken, secondOptionToken to null)

        val augmented = fetcher.augmentProductOptionsWithAvailableUnits(setOf(strippedProduct, strippedSecondProduct))

        assertThat(availableUnitsByOptionToken(augmented, productToken)).isEqualTo(
            mapOf(
                availableOptionToken.id to 10L,
                unavailableOptionToken.id to null,
                oversoldOptionToken.id to -10L,
            ),
        )
        assertThat(availableUnitsByOptionToken(augmented, secondProductToken)).isEqualTo(
            mapOf(secondOptionToken.id to 5L),
        )
    }

    @Test
    fun `augmentProductOptionsWithAvailableUnits leaves draft options with unresolved tokens unchanged`() {
        val strippedProduct = productWithOptions(productToken, availableOptionToken to null)
        val draftOption = ProductOption(token = null, productToken = null, availableUnits = 7L)
        val draftProduct = Product(token = null, brandToken = brandToken.id, options = listOf(draftOption))

        val augmented = fetcher.augmentProductOptionsWithAvailableUnits(setOf(strippedProduct, draftProduct))

        assertThat(availableUnitsByOptionToken(augmented, productToken)).isEqualTo(
            mapOf(availableOptionToken.id to 10L),
        )
        assertThat(augmented.single { it.token == null }.options.single().availableUnits).isEqualTo(7L)
    }

    private fun seedProduct(): Token<PRODUCT> = serviceEventFixture.createProduct(brandToken = brandToken).token

    private fun seedOption(productToken: Token<PRODUCT>, name: String): Token<PRODUCT_OPTION> {
        val optionToken = serviceEventFixture
            .createProductOption(brandToken = brandToken, productToken = productToken, name = name)
            .token
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        return optionToken
    }

    private fun seedOnHandInventory(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        onHandQuantity: InventoryQuantity,
    ) {
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            onHandQuantity = onHandQuantity,
        )
    }

    private fun productWithOptions(
        productToken: Token<PRODUCT>,
        vararg options: Pair<Token<PRODUCT_OPTION>, Long?>,
    ): Product {
        return Product(
            token = productToken.id,
            brandToken = brandToken.id,
            options = options.map { (optionToken, availableUnits) ->
                ProductOption(
                    token = optionToken.id,
                    productToken = productToken.id,
                    availableUnits = availableUnits,
                )
            },
        )
    }

    private fun availableUnitsByOptionToken(products: List<Product>, productToken: Token<PRODUCT>): Map<String?, Long?> {
        return products.single { it.token == productToken.id }.options.associate { it.token to it.availableUnits }
    }
}
