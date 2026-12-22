package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsProductLifecycleStateChangeHibernateEventListenerTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        SpyProductLifecycleStateChangeListenerModule,
    )

    @Inject
    private lateinit var spyProductLifecycleStateChangeListener: SpyProductLifecycleStateChangeListener

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    @Inject
    lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var product: BrandProductUpdate
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun `setup scenario`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        product = testScenario.product.toBrandProductUpdate().copy(taxonomyType = null)
        productToken = testScenario.product.token!!.toToken()

        spyProductLifecycleStateChangeListener.clear()
    }

    @Test
    fun `when product is deleted, event handler is triggered`() {
        productLifecycleStateService.deleteProduct(productToken, source = null)

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = product.options.map { it.token!!.toToken() },
        )

        catalogsCRUDApiHelper.updateProduct(
            product.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::name)
                    .build(),
                name = "foo",
            ),
        )

        // no re-trigger because already deleted
        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = product.options.map { it.token!!.toToken() },
        )
    }

    @Test
    fun `when product is deleted and event handler throws, operation fails`() {
        val expectedException = RuntimeException("boom")
        spyProductLifecycleStateChangeListener.throwOnProductDeleted = expectedException

        assertThatThrownBy {
            productLifecycleStateService.deleteProduct(productToken, source = null)
        }.isEqualTo(expectedException)

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(), // deleted isn't handled
        )
    }

    @Test
    fun `when product is deleted and option event handler throws, operation fails`() {
        val expectedException = RuntimeException("boom")
        spyProductLifecycleStateChangeListener.throwOnProductOptionDeleted = expectedException

        assertThatThrownBy {
            productLifecycleStateService.deleteProduct(productToken, source = null)
        }.isEqualTo(expectedException)

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = listOf(), // throws before deleting options
        )
    }

    @Test
    fun `when product lifecycle state changes, beforeStateChange event handler is triggered`() {
        catalogsCRUDApiHelper.updateProduct(product.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED))

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
        )

        catalogsCRUDApiHelper.updateProduct(product.copy(lifecycleState = Product.LifecycleState.DRAFT))

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken),
        )
    }

    @Test
    fun `when product lifecycle state changes and beforeStateChange throws, operation is aborted`() {
        val expectedException = RuntimeException("boom")
        spyProductLifecycleStateChangeListener.throwBeforeStateChange = expectedException

        assertThatThrownBy {
            catalogsCRUDApiHelper.updateProduct(product.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED))
        }.isEqualTo(expectedException)

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(), // throws before processing
        )
    }

    @Test
    fun `when product first published, onProductFirstPublished event handler is triggered`() {
        val draftProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)
            .toBrandProductUpdate()

        spyProductLifecycleStateChangeListener.clear()

        val productToken = draftProduct.token!!.toToken<PRODUCT>()

        // set first publishable at
        val publishedProduct = catalogsCRUDApiHelper.updateProduct(
            draftProduct.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::lifecycleState)
                    .build(),
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        ).toBrandProductUpdate()

        // State changes; firstPublish runs once and published runs once
        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductFirstPublishedTokens = listOf(productToken),
            onProductPublishedTokens = listOf(productToken),
        )

        catalogsCRUDApiHelper.updateProduct(
            publishedProduct.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::lifecycleState)
                    .build(),
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
        )

        // State changes, but the first published only runs once
        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken),
            onProductFirstPublishedTokens = listOf(productToken),
            onProductPublishedTokens = listOf(productToken),
        )

        catalogsCRUDApiHelper.updateProduct(publishedProduct)

        // State changes; first published still only runs once, but published runs again
        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken, productToken),
            onProductFirstPublishedTokens = listOf(productToken),
            onProductPublishedTokens = listOf(productToken, productToken),
        )
    }

    @Test
    fun `when product onProductFirstPublished and onProductFirstPublished throws, operation is aborted`() {
        val draftProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)
            .toBrandProductUpdate()

        spyProductLifecycleStateChangeListener.clear()

        val productToken = draftProduct.token!!.toToken<PRODUCT>()

        val expectedException = RuntimeException("boom")
        spyProductLifecycleStateChangeListener.throwOnProductFirstPublished = expectedException

        assertThatThrownBy {
            catalogsCRUDApiHelper.updateProduct(
                draftProduct.copy(
                    updateMask = FieldMaskBuilder<Product>()
                        .add(Product::lifecycleState)
                        .build(),
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                ),
            )
        }.isEqualTo(expectedException)

        spyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductFirstPublishedTokens = listOf(), // first publish isn't triggered
        )
    }
}
