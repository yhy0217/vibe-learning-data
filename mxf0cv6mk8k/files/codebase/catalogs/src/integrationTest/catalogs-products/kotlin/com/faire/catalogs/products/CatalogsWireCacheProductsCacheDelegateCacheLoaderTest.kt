package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.CatalogsWireCacheProductsCacheDelegateCacheLoader
import com.faire.catalogs.settings.CatalogsServiceSetting.CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.FakeWireCache
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_CHUNK_SIZE = 5

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsWireCacheProductsCacheDelegateCacheLoaderTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var cacheLoader: CatalogsWireCacheProductsCacheDelegateCacheLoader

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dynamoLocalizableWireCache: DynamoLocalizableWireCache

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        TestWarningAppender.reset()
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `products owning brand is returned when product exists in DB`() {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val notFoundToken = Token.generate<PRODUCT>()

        val result = cacheLoader.getOwningBrands(setOf(productToken, notFoundToken))
        assertThat(result).isNotNull()
        assertThat(result).containsEntry(productToken, brand.token)
        assertThat(result).doesNotContainKey(notFoundToken)
    }

    @Test
    fun `options owning brand is returned when product exists in DB`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val notFoundToken = tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION)

        val result = cacheLoader.getOwningBrandsForOptions(setOf(optionToken, notFoundToken))
        assertThat(result).isNotNull()
        assertThat(result).containsEntry(optionToken, brand.token)
        assertThat(result).doesNotContainKey(notFoundToken)
    }

    @Test
    fun `options owning brands returns empty map for empty tokens`() {
        assertThat(cacheLoader.getOwningBrandsForOptions(listOf())).isEmpty()
    }

    @Test
    fun `products owning brands are returned from RDS in read chunks when cache misses`() {
        settingsMutator.writeSingleValue(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE, TEST_CHUNK_SIZE)
        val productTokens = buildProductTokens(brand, TEST_CHUNK_SIZE * 2 + 3)
        val cacheMissingLoader = CatalogsWireCacheProductsCacheDelegateCacheLoader(
            transactor = transactor,
            wireCache = FakeWireCache(),
            dynamoLocalizableWireCache = dynamoLocalizableWireCache,
            settings = settings,
        )

        val result = cacheMissingLoader.getOwningBrands(productTokens)

        assertThat(result).hasSize(productTokens.size)
        assertThat(result).containsAllEntriesOf(productTokens.associateWith { brand.token })
        assertThat(TestWarningAppender.takeLastMessageContaining("Unbounded query returned")).isNull()
    }

    @Test
    fun `options owning brands are returned from RDS in read chunks when cache misses`() {
        settingsMutator.writeSingleValue(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE, TEST_CHUNK_SIZE)
        val optionTokens = buildProductOptionTokens(brand, TEST_CHUNK_SIZE * 2 + 3)
        val cacheMissingLoader = CatalogsWireCacheProductsCacheDelegateCacheLoader(
            transactor = transactor,
            wireCache = FakeWireCache(),
            dynamoLocalizableWireCache = dynamoLocalizableWireCache,
            settings = settings,
        )

        val result = cacheMissingLoader.getOwningBrandsForOptions(optionTokens)

        assertThat(result).hasSize(optionTokens.size)
        assertThat(result).containsAllEntriesOf(optionTokens.associateWith { brand.token })
        assertThat(TestWarningAppender.takeLastMessageContaining("Unbounded query returned")).isNull()
    }

    @Test
    fun `option products are returned when options exist in DB`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val notFoundToken = tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION)

        val result = cacheLoader.getProductTokensForOptions(setOf(optionToken, notFoundToken))
        assertThat(result).containsEntry(optionToken, product.token!!.toToken())
        assertThat(result).doesNotContainKey(notFoundToken)
    }

    @Test
    fun `option products are returned from RDS in read chunks`() {
        settingsMutator.writeSingleValue(CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE, TEST_CHUNK_SIZE)
        val optionTokens = buildProductOptionTokens(brand, TEST_CHUNK_SIZE * 2 + 3)

        val result = cacheLoader.getProductTokensForOptions(optionTokens)

        assertThat(result).hasSize(optionTokens.size)
        assertThat(result.values.toSet()).hasSize(1)
        assertThat(TestWarningAppender.takeLastMessageContaining("Unbounded query returned")).isNull()
    }

    @Test
    fun `raw products carry the product's option tokens`() {
        val product = productBuilderProvider.get()
            .setProductOptions(List(2) { productOption(it) })
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val notFoundToken = Token.generate<PRODUCT>()

        val result = cacheLoader.getRawProductsByTokens(setOf(productToken, notFoundToken))

        assertThat(result.keys).containsExactly(productToken)
        assertThat(result.getValue(productToken).options.map { it.token })
            .containsExactlyElementsOf(product.options.map { it.token })
    }

    private fun buildProductTokens(
        brand: BrandEvent,
        count: Int,
    ): List<Token<PRODUCT>> {
        return List(count) {
            productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        }
    }

    private fun buildProductOptionTokens(
        brand: BrandEvent,
        count: Int,
    ): List<Token<PRODUCT_OPTION>> {
        val product = productBuilderProvider.get()
            .setProductOptions(List(count) { productOption(it) })
            .build(brand)
        return product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
    }

    private fun productOption(index: Int): ProductOption {
        return ProductOption(
            variations = listOf(
                ProductVariation(
                    name = "Size",
                    value_ = "Size $index",
                ),
            ),
        )
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpClass() {
            Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        }
    }
}
