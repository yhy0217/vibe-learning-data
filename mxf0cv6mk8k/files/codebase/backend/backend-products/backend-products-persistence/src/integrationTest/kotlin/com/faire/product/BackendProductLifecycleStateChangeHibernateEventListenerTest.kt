package com.faire.product

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.updateProduct
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandWithProductTestScenario
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", BackendSpyProductLifecycleStateChangeListenerModule::class)
internal class BackendProductLifecycleStateChangeHibernateEventListenerTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var backendSpyProductLifecycleStateChangeListener: BackendSpyProductLifecycleStateChangeListener

    @Inject
    private lateinit var catalogsServiceClient: CatalogsServiceClient

    @Inject
    lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    lateinit var clock: TestClock

    private lateinit var brand: Brand
    private lateinit var product: BrandProductUpdate
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun `setup scenario`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        product = testScenario.product.toBrandProductUpdate().copy(taxonomyType = null)
        productToken = testScenario.product.token!!.toToken()
    }

    @Test
    fun `when product is deleted, event handler is triggered`() {
        serviceEventFixture.deleteProduct(brand.token!!.toToken(), productToken)

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = product.options.map { it.token!!.toToken() },
        )

        catalogsServiceClient.updateProduct(
            product.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::name)
                    .build(),
                name = "foo",
            ),
        )

        // no re-trigger because already deleted
        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = product.options.map { it.token!!.toToken() },
        )
    }

    @Test
    fun `when product is deleted and event handler throws, operation fails`() {
        val expectedException = RuntimeException("boom")
        backendSpyProductLifecycleStateChangeListener.throwOnProductDeleted = expectedException

        assertThatThrownBy {
            serviceEventFixture.deleteProduct(brand.token!!.toToken(), productToken)
        }.isEqualTo(expectedException)

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(), // deleted isn't handled
        )
    }

    @Test
    fun `when product is deleted and option event handler throws, operation fails`() {
        val expectedException = RuntimeException("boom")
        backendSpyProductLifecycleStateChangeListener.throwOnProductOptionDeleted = expectedException

        assertThatThrownBy {
            serviceEventFixture.deleteProduct(brand.token!!.toToken(), productToken)
        }.isEqualTo(expectedException)

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductDeletedTokens = listOf(productToken),
            onProductOptionDeletedTokens = listOf(), // throws before deleting options
        )
    }

    @Test
    fun `when product lifecycle state changes, beforeStateChange event handler is triggered`() {
        catalogsServiceClient.updateProduct(product.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED))

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
        )

        catalogsServiceClient.updateProduct(product.copy(lifecycleState = Product.LifecycleState.DRAFT))

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken),
        )
    }

    @Test
    fun `when product lifecycle state changes and beforeStateChange throws, operation is aborted`() {
        val expectedException = RuntimeException("boom")
        backendSpyProductLifecycleStateChangeListener.throwBeforeStateChange = expectedException

        assertThatThrownBy {
            catalogsServiceClient.updateProduct(product.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED))
        }.isEqualTo(expectedException)

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(), // throws before processing
        )
    }

    @Test
    fun `when product first published, onProductFirstPublished event handler is triggered`() {
        val draftProductEvent = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        backendSpyProductLifecycleStateChangeListener.clear()

//    val productToken = draftProduct.token!!.toToken<PRODUCT>()
        val productToken = draftProductEvent.token

        // set first publishable at
        serviceEventFixture.updateProduct(productToken) { product ->
            product.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                firstPurchasableAt = clock.currentDateTime(),
            )
        }

        // State changes and firstPublish runs
        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductFirstPublishedTokens = listOf(productToken),
        )

        serviceEventFixture.updateProduct(productToken) { it.copy(lifecycleState = Product.LifecycleState.DRAFT) }

        // State changes, but the first published only runs once
        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken),
            onProductFirstPublishedTokens = listOf(productToken),
        )

        serviceEventFixture.updateProduct(productToken) { it.copy(lifecycleState = Product.LifecycleState.PUBLISHED) }

        // State changes, but the first published only runs once
        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken, productToken, productToken),
            onProductFirstPublishedTokens = listOf(productToken),
        )
    }

    @Test
    fun `when product onProductFirstPublished and onProductFirstPublished throws, operation is aborted`() {
        val draftProductEvent = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        backendSpyProductLifecycleStateChangeListener.clear()

        val productToken = draftProductEvent.token

        val expectedException = RuntimeException("boom")
        backendSpyProductLifecycleStateChangeListener.throwOnProductFirstPublished = expectedException

        assertThatThrownBy {
            serviceEventFixture.updateProduct(productToken) { product ->
                product.copy(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    firstPurchasableAt = clock.currentDateTime(),
                )
            }
        }.isEqualTo(expectedException)

        backendSpyProductLifecycleStateChangeListener.assertCalls(
            beforeStateChangeTokens = listOf(productToken),
            onProductFirstPublishedTokens = listOf(), // first publish isn't triggered
        )
    }
}
