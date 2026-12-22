package com.faire.catalogs.products.search.query

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsKeysetSearcher
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductSelection
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.products.createProductRelativePosition
import com.faire.proto.data.Product
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsRequest.SortBy.A_TO_Z
import com.faire.proto.product.GetBrandProductsRequest.SortBy.PRODUCT_ARRANGEMENT
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsKeysetSearcherComponentTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var keysetSearcher: CatalogsBrandProductsKeysetSearcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `keyset pages return every product exactly once when duplicate names straddle a page boundary`() {
        val products = listOf("Alpha", "Mug", "Mug", "Mug", "Zebra").map { name -> buildProduct(name) }
        elasticsearchTestHelper.indexProducts(products)

        val pages = fetchAllPages(pageSize = 2)

        val returnedProducts = pages.flatten()
        assertThat(pages.map { it.size }).containsExactly(2, 2, 1)
        assertThat(returnedProducts.map { it.token }).containsExactlyInAnyOrderElementsOf(products.map { it.token })
        assertThat(returnedProducts.map { it.name }).containsExactly("Alpha", "Mug", "Mug", "Mug", "Zebra")
    }

    @Test
    fun `keyset pages return only the requested products across page boundaries`() {
        val products = listOf("Apron", "Basket", "Candle", "Doormat").map { name -> buildProduct(name) }
        elasticsearchTestHelper.indexProducts(products)
        val selectedTokens = listOf(products[0], products[2], products[3])
            .mapToSet { it.token!!.toToken<PRODUCT>() }

        val pages = fetchAllPages(pageSize = 2, productTokens = selectedTokens)

        assertThat(pages.map { it.size }).containsExactly(2, 1)
        assertThat(pages.flatten().map { it.name }).containsExactly("Apron", "Candle", "Doormat")
    }

    @Test
    fun `keyset pages return a selection's groups and included products without its excluded products`() {
        val basket = buildProduct("Basket")
        val candle = buildProduct("Candle")
        val easel = buildProduct("Easel")
        elasticsearchTestHelper.indexProducts(listOf(buildProduct("Apron"), basket, candle, buildProduct("Doormat"), easel))
        val selection = InternalProductSelection(
            groups = listOf(InternalProductFilters(query = "Basket"), InternalProductFilters(query = "Candle")),
            includedProductTokens = setOf(easel.token!!.toToken()),
            excludedProductTokens = setOf(candle.token!!.toToken()),
        )

        val pages = fetchAllPages(pageSize = 2, selection = selection)

        assertThat(pages.flatten().map { it.name }).containsExactly(basket.name, easel.name)
    }

    @Test
    fun `product arrangement keyset pages put positioned products first and page through unpositioned ones by name`() {
        val candle = buildProduct("Candle")
        val mug = buildProduct("Mug")
        val unpositioned = listOf("Doormat", "Apron", "Basket").map { name -> buildProduct(name) }
        setPosition(mug, position = 1L)
        setPosition(candle, position = 2L)
        elasticsearchTestHelper.indexProducts(listOf(candle, mug) + unpositioned)

        val pages = fetchAllPages(pageSize = 2, sortBy = PRODUCT_ARRANGEMENT)

        assertThat(pages.map { page -> page.map { it.name } })
            .containsExactly(listOf("Mug", "Candle"), listOf("Apron", "Basket"), listOf("Doormat"))
    }

    @Test
    fun `product arrangement keyset pages order products sharing a position by name without skipping any`() {
        val sharedPosition = listOf("Vase", "Bowl", "Tray").map { name -> buildProduct(name) }
        val apron = buildProduct("Apron")
        val candle = buildProduct("Candle")
        for (product in sharedPosition) {
            setPosition(product, position = 1L)
        }
        setPosition(apron, position = 2L)
        setPosition(candle, position = 3L)
        elasticsearchTestHelper.indexProducts(sharedPosition + apron + candle)

        val pages = fetchAllPages(pageSize = 2, sortBy = PRODUCT_ARRANGEMENT)

        assertThat(pages.map { page -> page.map { it.name } })
            .containsExactly(listOf("Bowl", "Tray"), listOf("Vase", "Apron"), listOf("Candle"))
    }

    private fun buildProduct(name: String): Product = productBuilderProvider.get().setName(name).build(brand)

    private fun setPosition(product: Product, position: Long) {
        serviceEventFixture.createProductRelativePosition(
            productToken = product.token!!.toToken(),
            brandToken = brand.token,
            makerRelativePosition = position,
        )
    }

    @Test
    fun `token pages list a selection's products across page boundaries`() {
        val basket = buildProduct("Basket")
        val candle = buildProduct("Candle")
        val easel = buildProduct("Easel")
        elasticsearchTestHelper.indexProducts(listOf(buildProduct("Apron"), basket, candle, easel))
        val selection = InternalProductSelection(
            groups = listOf(InternalProductFilters(query = "Basket"), InternalProductFilters(query = "Candle")),
            includedProductTokens = setOf(easel.token!!.toToken()),
            excludedProductTokens = setOf(candle.token!!.toToken()),
        )

        val pages = mutableListOf<List<Token<PRODUCT>>>()
        var searchAfter: List<FieldValue>? = listOf()
        while (searchAfter != null) {
            val result = keysetSearcher.queryProductTokensAfter(
                GetProductsAfterRequest(
                    brandToken = brand.token,
                    pageSize = 1,
                    sortBy = A_TO_Z,
                    productFilters = InternalProductFilters(selection = selection),
                    overrideLocaleKey = null,
                    searchAfter = searchAfter,
                ),
            )
            pages += result.productTokens
            searchAfter = result.nextSearchAfter
        }

        assertThat(pages.flatten()).containsExactly(basket.token!!.toToken(), easel.token!!.toToken())
    }

    private fun fetchAllPages(
        pageSize: Int,
        productTokens: Set<Token<PRODUCT>> = setOf(),
        sortBy: GetBrandProductsRequest.SortBy = A_TO_Z,
        selection: InternalProductSelection? = null,
    ): List<List<Product>> {
        val pages = mutableListOf<List<Product>>()
        var searchAfter: List<FieldValue>? = listOf()
        while (searchAfter != null) {
            val result = keysetSearcher.queryProductsAfter(
                GetProductsAfterRequest(
                    brandToken = brand.token,
                    pageSize = pageSize,
                    sortBy = sortBy,
                    productFilters = InternalProductFilters(productTokens = productTokens, selection = selection),
                    overrideLocaleKey = null,
                    searchAfter = searchAfter,
                ),
            )
            pages += result.products
            searchAfter = result.nextSearchAfter
        }
        return pages
    }
}
