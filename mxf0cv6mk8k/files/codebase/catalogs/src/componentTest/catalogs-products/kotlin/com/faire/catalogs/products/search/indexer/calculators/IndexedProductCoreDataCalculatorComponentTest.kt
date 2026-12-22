package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCoreDataCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ProductOptionFulfillmentStrategyReader
import com.faire.catalogs.products.search.indexer.calculators.service.RealProductOptionFulfillmentStrategyReader
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxonomyType
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private object IndexedProductCoreDataCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        // TestCatalogsAppModule wires the DB-only search path, which skips IndexedProductIndexerModule (the real
        // indexer's bindings). Bind this calculator's own dependency directly since nothing else here needs it.
        bind<ProductOptionFulfillmentStrategyReader>().to<RealProductOptionFulfillmentStrategyReader>()
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductCoreDataCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductCoreDataCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var taxonomyTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var coreDataCalculator: IndexedProductCoreDataCalculator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `core data of a product is calculated correctly`() {
        val now = clock.currentDateTime()
        val shipDate = now.plusDays(30)
        val taxonomyTypeHatToken = taxonomyTestUtils.createTaxonomyTypeWithName("Hats")
        val taxonomyTypeShirtToken = taxonomyTestUtils.createTaxonomyTypeWithName("Shirts")

        val product = productBuilderProvider.get()
            .setName("Test Hat")
            .makePreorderable(shipDate)
            .setTaxonomyType(TaxonomyType(token = taxonomyTypeHatToken.id))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val calculatedProduct = coreDataCalculator.calculateProduct(productToken)
        with(calculatedProduct) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(name).isEqualTo("Test Hat")
            assertThat(productCreatedAt).isEqualTo(now.millis)
            assertThat(productUpdatedAt).isEqualTo(now.millis)
            assertThat(expectedShipDate).isEqualTo(shipDate.setTimeForPreorderDates().millis)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
            assertThat(preorderable).isTrue()
            assertThat(backorderable).isFalse()
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyTypeHatToken.id)
        }

        clock.advance(Duration.ofHours(2))
        val nowPlusTwoHours = clock.currentDateTime()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(taxonomyType = TaxonomyType(token = taxonomyTypeShirtToken.id)),
        )

        val updatedProduct = coreDataCalculator.calculateProduct(productToken)
        with(updatedProduct) {
            assertThat(productCreatedAt).isEqualTo(now.millis)
            assertThat(productUpdatedAt).isEqualTo(nowPlusTwoHours.millis)
            assertThat(taxonomyTypeToken).isEqualTo(taxonomyTypeShirtToken.id)
        }
    }

    @Test
    fun `product options are mapped and deleted options are excluded`() {
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                listOf(ProductVariation("Color", "Red")),
                brandCode = "SKU_001",
            )
            .addProductOption(
                listOf(ProductVariation("Color", "Green")),
                brandCode = "SKU_002",
            )
            .build(brand)
        val productOption001 = product.options.single { it.brandCode == "SKU_001" }
        val productOption002 = product.options.single { it.brandCode == "SKU_002" }

        val calculatedProduct =
            coreDataCalculator.calculateProduct(product.token!!.toToken())
        with(calculatedProduct) {
            assertThat(token).isEqualTo(product.token!!)
            val redOption = options.single { it.token == productOption001.token }
            assertThat(redOption.name).isEqualTo("Red")
            assertThat(redOption.sku).isEqualTo("SKU_001")
            assertThat(redOption.fulfillmentStrategy)
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name)
            val greenOption = options.single { it.token == productOption002.token }
            assertThat(greenOption.name).isEqualTo("Green")
            assertThat(greenOption.sku).isEqualTo("SKU_002")
        }

        deleteProductOption(product, productOption001.token!!.toToken())

        val updatedProduct =
            coreDataCalculator.calculateProduct(product.token!!.toToken())
        with(updatedProduct) {
            assertThat(token).isEqualTo(product.token!!)
            assertThat(options.single().token).isEqualTo(productOption002.token)
        }
    }

    @Test
    fun `option fulfillment strategy reflects an explicit fulfillment strategy row`() {
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")))
            .addProductOption(listOf(ProductVariation("Color", "Blue")))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val fulfilledByFaireOptionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            fulfillmentStrategyFactory.create(
                session = session,
                productOptionToken = fulfilledByFaireOptionToken,
                productToken = productToken,
                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            )
        }

        val calculatedProduct = coreDataCalculator.calculateProduct(productToken)
        assertThat(
            calculatedProduct.options.single { it.token == fulfilledByFaireOptionToken.id }.fulfillmentStrategy,
        ).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name)
        assertThat(
            calculatedProduct.options.single { it.token != fulfilledByFaireOptionToken.id }.fulfillmentStrategy,
        ).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name)
    }

    private fun deleteProductOption(product: Product, optionToken: Token<PRODUCT_OPTION>) {
        val productUpdate = product.withoutLegacyStateFields().toBrandProductUpdate()
        catalogsCRUDApiHelper.updateProduct(
            productUpdate.copy(
                options = listOf(
                    productUpdate.options.single { it.token == optionToken.id }.copy(
                        state = Product.State.DELETED,
                        lifecycleState = LifecycleState.SOFT_DELETED,
                    ),
                ),
            ),
        )
    }

    private fun IndexedProductCoreDataCalculator.calculateProduct(
        productToken: Token<PRODUCT>,
    ) = transactor.callPrimaryReadOnly { session ->
        calculate(session, ProductQueries.findByToken(session, productToken))
    }
}
