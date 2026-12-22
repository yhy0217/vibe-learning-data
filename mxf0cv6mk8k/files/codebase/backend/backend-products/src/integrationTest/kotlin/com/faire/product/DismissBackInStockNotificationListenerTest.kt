package com.faire.product

import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductVariation
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
internal class DismissBackInStockNotificationListenerTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder().build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var product: Product

    @Before
    fun setup() {
        val brand = brandBuilderProvider.get().setName("brand").build()
        product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                availableUnits = 10L
                lifecycleState = PUBLISHED
            }.build(brand)
    }

    @Test
    @RunJobs
    fun `option FOR_SALE to SALES_PAUSED publishes a dismiss job for the product`() {
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }

        assertJobCountMatchesExpected(1)
        assertThat(jobPublisher.publishedJobs<DismissBackInStockNotificationJob>().single().productToken)
            .isEqualTo(product.token!!.toToken<PRODUCT>())
    }

    @Test
    @RunJobs
    fun `product FOR_SALE to SALES_PAUSED publishes a dismiss job for the product`() {
        serviceEventFixture.updateProduct(product.token!!.toToken<PRODUCT>()) { event ->
            event.copy(state = SALES_PAUSED)
        }

        assertJobCountMatchesExpected(1)
        assertThat(jobPublisher.publishedJobs<DismissBackInStockNotificationJob>().single().productToken)
            .isEqualTo(product.token!!.toToken<PRODUCT>())
    }

    @Test
    @RunJobs
    fun `product PUBLISHED to UNPUBLISHED publishes a dismiss job for the product`() {
        serviceEventFixture.updateProduct(product.token!!.toToken<PRODUCT>()) { event ->
            event.copy(lifecycleState = UNPUBLISHED)
        }

        assertJobCountMatchesExpected(1)
        with(jobPublisher.publishedJobs<DismissBackInStockNotificationJob>().single()) {
            assertThat(productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(productOptionToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `option PUBLISHED to UNPUBLISHED publishes a dismiss job for the option`() {
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(lifecycleState = UNPUBLISHED)
        }

        assertJobCountMatchesExpected(1)
        with(jobPublisher.publishedJobs<DismissBackInStockNotificationJob>().single()) {
            assertThat(productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(productOptionToken).isEqualTo(optionToken)
        }
    }

    @Test
    @RunJobs
    fun `option FOR_SALE to NOT_FOR_SALE does not publish a dismiss job`() {
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(state = NOT_FOR_SALE, brandAvailability = IN_STOCK)
        }

        assertJobCountMatchesExpected(0)
    }

    @Test
    @RunJobs
    fun `option staying FOR_SALE does not publish a dismiss job`() {
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(state = FOR_SALE, brandAvailability = IN_STOCK)
        }

        assertJobCountMatchesExpected(0)
    }

    private fun assertJobCountMatchesExpected(expectedCount: Int) {
        assertThat(jobPublisher.publishedJobsCount<DismissBackInStockNotificationJob>()).isEqualTo(expectedCount)
    }
}
