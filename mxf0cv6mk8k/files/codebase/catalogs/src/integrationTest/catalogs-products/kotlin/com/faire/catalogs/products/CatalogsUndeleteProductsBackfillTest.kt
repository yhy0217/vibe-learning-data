package com.faire.catalogs.products

import app.cash.backfila.embedded.Backfila
import com.faire.api.isNotFound
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.backfill.CatalogsUndeleteProductsBackfill
import com.faire.catalogs.products.backfill.CatalogsUndeleteProductsBackfill.Parameters
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isDefaultOption
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.getDefaultOption
import com.faire.product.getOption
import com.faire.product.getOptions
import com.faire.product.greenOption
import com.faire.product.name
import com.faire.product.redOption
import com.faire.product.updateSpecificOption
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsUndeleteProductsBackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `undelete product with no options`() {
        val product = productBuilderProvider.get().build(brand)
        product.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        product.getDefaultOption().assertLifecycleState(Product.LifecycleState.PUBLISHED)
        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()

        backfila.runBackfill<CatalogsUndeleteProductsBackfill, _>(
            params = Parameters(product.token!!.toToken()),
        )

        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
            val undeletedOption = options.single()
            assertThat(undeletedOption.isDefaultOption()).isTrue()
            undeletedOption.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        }

        // Publish the product, default option is published
        val bulkUpdateProductLifecycleStateResponse = brandUser.bulkUpdateProductLifecycleState(
            brandUser.brandToken,
            listOf(product.token!!),
            Product.LifecycleState.PUBLISHED,
        )

        assertThat(bulkUpdateProductLifecycleStateResponse.errors).isEmpty()
        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.PUBLISHED)
            val undeletedOption = options.single()
            assertThat(undeletedOption.isDefaultOption()).isTrue()
            undeletedOption.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `undelete product with options`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "blue")
            .addProductOptionVariant("Color", "green")
            .addProductOptionVariant("Color", "red")
            .addProductOptionVariant("Color", "yellow")
            .build(brand)

        product.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        product.getOption("blue").assertLifecycleState(Product.LifecycleState.PUBLISHED)
        product.getOption("green").assertLifecycleState(Product.LifecycleState.PUBLISHED)
        product.getOption("red").assertLifecycleState(Product.LifecycleState.PUBLISHED)
        product.getOption("yellow").assertLifecycleState(Product.LifecycleState.PUBLISHED)

        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()

        // Undelete product and re-delete some options
        backfila.runBackfill<CatalogsUndeleteProductsBackfill, _>(
            params = Parameters(product.token!!.toToken()),
        )

        brandUser.updateProduct(
            product.copy(
                options = product.getOptions("red", "green")
                    .map { it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED) },
            ),
        )
        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
            assertThat(options.map { it.name() }).containsExactlyInAnyOrder("blue", "yellow")
            assertThat(options).allSatisfy { undeletedOption ->
                undeletedOption.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
            }
        }

        // Publish the product, all undeleted options are published

        // Note that bulkUpdateProductLifecycleState() does not currently support publishing products that only has
        // unpublished options. So manually update the state of the product and options we want to publish
        val initialProduct = brandUser.getProduct(product.token!!)
        val updatedProduct = initialProduct
            .copy(lifecycleState = Product.LifecycleState.PUBLISHED)
            .updateSpecificOption(initialProduct.getOption("blue")) {
                copy(lifecycleState = Product.LifecycleState.PUBLISHED)
            }
            .updateSpecificOption(initialProduct.getOption("yellow")) {
                copy(lifecycleState = Product.LifecycleState.PUBLISHED)
            }
        brandUser.updateProduct(updatedProduct)

        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.PUBLISHED)
            assertThat(options.map { it.name() }).containsExactlyInAnyOrder("blue", "yellow")
            assertThat(options).allSatisfy { undeletedOption ->
                undeletedOption.assertLifecycleState(Product.LifecycleState.PUBLISHED)
            }
        }

        // Undelete option on a published product
        brandUser.updateProduct(
            product.copy(
                options = product.getOptions("green")
                    .map { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) },
            ),
        )
        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.PUBLISHED)
            assertThat(options.map { it.name() }).containsExactlyInAnyOrder("blue", "yellow", "green")
            blueOption().assertLifecycleState(Product.LifecycleState.PUBLISHED)
            greenOption().assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        }

        // Undelete all remaining deleted options
        backfila.runBackfill<CatalogsUndeleteProductsBackfill, _>(
            params = Parameters(product.token!!.toToken()),
        )

        with(brandUser.getProduct(product.token!!)) {
            assertLifecycleState(Product.LifecycleState.PUBLISHED)
            assertThat(options.map { it.name() }).containsExactlyInAnyOrder("blue", "yellow", "green", "red")
            blueOption().assertLifecycleState(Product.LifecycleState.PUBLISHED)
            greenOption().assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
            redOption().assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        }
    }

    @Test
    fun `verify parameters are parsed correctly`() {
        val token1 = "p_000001"
        val token2 = "p_000002"

        assertThat(Parameters("  $token1     $token2    ").productTokens)
            .containsExactly(token1.toToken(), token2.toToken())

        assertThat(Parameters("  $token1    ").productTokens)
            .containsExactly(token1.toToken())
    }
}
