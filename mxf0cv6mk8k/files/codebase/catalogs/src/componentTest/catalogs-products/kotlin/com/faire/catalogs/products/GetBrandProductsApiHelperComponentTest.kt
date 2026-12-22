package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.GetProductsResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.GetBrandProductsRequest
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.product.ProductInventoryStatus as ProtoProductInventoryStatus

/**
 * Component-test wiring for [GetBrandProductsApiHelperComponentTest]: full catalogs app
 * with [BrandProductsSearchService] replaced by a relaxed mock so tests avoid ES.
 *
 * Inlined here (rather than in a sibling `*TestModule.kt` file) because the Bazel
 * `auto_expand_integration_tests` macro only globs `*Test.kt` sources into each
 * per-class test target.
 */
private object GetBrandProductsApiHelperComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        bind<BrandProductsSearchService>().toInstance(mockk(relaxed = true))
    }
}

private const val ACTIVE_OPTION_GMV_DOLLARS = 100.00
private const val ANOTHER_ACTIVE_OPTION_GMV_DOLLARS = 50.50
private const val SOLO_ACTIVE_OPTION_GMV_DOLLARS = 30.00
private const val DELETED_OPTION_GMV_DOLLARS = 999.00

// Expected sums in cents (= dollars * 100).
private const val EXPECTED_SUM_OF_BOTH_ACTIVE_OPTIONS_CENTS = 15050L
private const val EXPECTED_SUM_EXCLUDING_DELETED_OPTION_CENTS = 3000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class GetBrandProductsApiHelperComponentTest {

    @MiskTestModule
    private val module = GetBrandProductsApiHelperComponentTestModule

    @Inject
    private lateinit var helper: GetBrandProductsApiHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var searchService: BrandProductsSearchService

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = brand.token)
        every { searchService.getBrandCatalogSize(any()) } returns 1L
    }

    @Test
    fun `recentSalesL30d sums gmv_30d across non-deleted options for a product`() {
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation(name = "size", value_ = "small")), "sku-small")
            .addProductOption(listOf(ProductVariation(name = "size", value_ = "large")), "sku-large")
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionTokens = product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        require(optionTokens.size >= 2) { "Fixture must include at least 2 options" }

        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionTokens[0],
                    last180DGmv = 0.0,
                    last30DGmv = ACTIVE_OPTION_GMV_DOLLARS,
                ),
            )
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionTokens[1],
                    last180DGmv = 0.0,
                    last30DGmv = ANOTHER_ACTIVE_OPTION_GMV_DOLLARS,
                ),
            )
        }
        stubSearchService(productToken = productToken, signal = null)

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        val recentSales = response.signalsByProductToken.getValue(productToken.id).recentSalesL30d!!
        assertThat(recentSales.amountCents).isEqualTo(EXPECTED_SUM_OF_BOTH_ACTIVE_OPTIONS_CENTS)
        assertThat(recentSales.currency).isEqualTo("USD")
    }

    @Test
    fun `recentSalesL30d excludes gmv from deleted options`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .addProductOption(listOf(ProductVariation(name = "size", value_ = "active")), "sku-active")
            .addProductOption(listOf(ProductVariation(name = "size", value_ = "deleted")), "sku-deleted")
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionTokens = product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        require(optionTokens.size >= 2) { "Fixture must include at least 2 options" }

        transactor.callPrimary { session ->
            val deletedOption = ProductOptionQueries.findByToken(session, optionTokens[1])
            deletedOption.states.lifecycleState = Product.LifecycleState.SOFT_DELETED
            session.update(deletedOption)
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionTokens[0],
                    last180DGmv = 0.0,
                    last30DGmv = SOLO_ACTIVE_OPTION_GMV_DOLLARS,
                ),
            )
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionTokens[1],
                    last180DGmv = 0.0,
                    last30DGmv = DELETED_OPTION_GMV_DOLLARS,
                ),
            )
        }
        stubSearchService(productToken = productToken, signal = null)

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        val recentSales = response.signalsByProductToken.getValue(productToken.id).recentSalesL30d!!
        assertThat(recentSales.amountCents).isEqualTo(EXPECTED_SUM_EXCLUDING_DELETED_OPTION_CENTS)
    }

    @Test
    fun `signalsByProductToken populates inventoryStatus from indexed signal map`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        stubSearchService(
            productToken = productToken,
            signal = IndexedProductSignalsHit(
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
            ),
        )

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.signalsByProductToken.getValue(productToken.id).inventoryStatus)
            .isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `signalsByProductToken suppresses LOW_STOCK inventory_status when product is preorderable`() {
        // Mirror the LOW_STOCK chip's eligibility predicate. A preorderable product belongs in
        // PREORDER, not the LOW_STOCK alert, so the badge response drops the signal even though
        // the indexed hit carried inventory_status = LOW_STOCK.
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        stubSearchService(
            productToken = productToken,
            signal = IndexedProductSignalsHit(
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
                allowSalesWhenOutOfStock = false,
                preorderable = true,
            ),
        )

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.signalsByProductToken).isEmpty()
    }

    @Test
    fun `signalsByProductToken empty when no signal data and no GMV`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        stubSearchService(productToken = productToken, signal = null)

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.signalsByProductToken).isEmpty()
    }

    private fun stubSearchService(
        productToken: Token<PRODUCT>,
        signal: IndexedProductSignalsHit?,
    ) {
        every { searchService.getProducts(any()) } returns GetProductsResult(
            products = listOf(Product(token = productToken.id)),
            totalResults = 1L,
            totalResultsByInventoryState = mapOf(),
            signalsByProductToken = if (signal != null) mapOf(productToken to signal) else mapOf(),
        )
    }
}
