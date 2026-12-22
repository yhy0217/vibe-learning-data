package com.faire.catalogs.products.internal

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.internal.service.ShopIntegrationInternalUnpublishProductHelper
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ShopIntegrationInternalUnpublishProductHelperTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class ShopIntegrationInternalUnpublishProductHelperTest {
    @MiskTestModule
    private val module = ShopIntegrationInternalUnpublishProductHelperTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopIntegrationInternalUnpublishProductHelper: ShopIntegrationInternalUnpublishProductHelper

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `unpublishes a published product`() {
        val product = productBuilderProvider.get().build(brand)

        unpublish(product)

        assertLifecycleState(product, UNPUBLISHED)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skips a soft-deleted product and logs a warning`() {
        val product = productBuilderProvider.get().setLifecycleState(SOFT_DELETED).build(brand)

        unpublish(product)

        assertLifecycleState(product, SOFT_DELETED)
        assertSkippedWarningLogged(product)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skips a product already in UNPUBLISHED state`() {
        val product = productBuilderProvider.get().setLifecycleState(UNPUBLISHED).build(brand)

        unpublish(product)

        assertLifecycleState(product, UNPUBLISHED)
        assertSkippedWarningLogged(product)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skips a product in DRAFT state`() {
        val product = productBuilderProvider.get().setLifecycleState(DRAFT).build(brand)

        unpublish(product)

        assertLifecycleState(product, DRAFT)
        assertSkippedWarningLogged(product)
    }

    private fun unpublish(product: Product) {
        shopIntegrationInternalUnpublishProductHelper.unpublishProduct(
            InternalUnpublishProductRequest(productToken = product.token),
        )
    }

    private fun assertLifecycleState(product: Product, expected: Product.LifecycleState) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(expected)
        }
    }

    private fun assertSkippedWarningLogged(product: Product) {
        assertThat(TestWarningAppender.takeLastMessage()).isEqualTo(
            "Product is not published [productToken: ${product.token}], skipping unpublishing.",
        )
    }
}
