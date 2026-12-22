package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ProductLifecycleStateManagerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductLifecycleStateManagerTest {
    @MiskTestModule
    private val module = Modules.override(ProductLifecycleStateManagerTestModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `unpublish populates the change source context`() {
        val product = productBuilderProvider.get().build(brand)
        assertLifecycleState(product.token!!, PUBLISHED)

        productChangeSourceContext.reset()

        productLifecycleStateManager.unpublish(
            productToken = product.token!!.toToken(),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertLifecycleState(product.token!!, UNPUBLISHED)
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after update
        )
    }

    @Test
    fun `makeDraft populates the change source context`() {
        val product = productBuilderProvider.get().build(brand)
        assertLifecycleState(product.token!!, PUBLISHED)

        productChangeSourceContext.reset()

        productLifecycleStateManager.makeDraft(
            productToken = product.token!!.toToken(),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertLifecycleState(product.token!!, DRAFT)
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after update
        )
    }

    @Test
    fun `publish populates the change source context`() {
        val product = productBuilderProvider.get().setLifecycleState(UNPUBLISHED).build(brand)
        assertLifecycleState(product.token!!, UNPUBLISHED)

        productChangeSourceContext.reset()

        productLifecycleStateManager.publish(
            productToken = product.token!!.toToken(),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertLifecycleState(product.token!!, PUBLISHED)
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after update
        )
    }

    @Test
    fun `softDelete populates the change source context`() {
        val product = productBuilderProvider.get().setLifecycleState(UNPUBLISHED).build(brand)
        assertLifecycleState(product.token!!, UNPUBLISHED)

        productChangeSourceContext.reset()

        productLifecycleStateManager.softDelete(
            productToken = product.token!!.toToken(),
            changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        assertLifecycleState(product.token!!, SOFT_DELETED)
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after update
        )
    }

    private fun assertLifecycleState(productToken: String, state: Product.LifecycleState) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken.toToken()).states.lifecycleState)
                .isEqualTo(state)
        }
    }
}
