package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.taxonomy.createProductTaxonomyTypeSource
import com.faire.catalogs.taxonomy.ProductTaxonomyTypeSourceEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.CONFIRMED_BY_BRAND
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.INFERRED_BY_DS
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductBatchUpdateApiEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventTestFixture: ServiceEventFixture

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    @Disabled("FD-236705: Test is invalid as it creates sources via events and expects to trigger them.")
    fun `submitting batch update on product with taxonomy type inferred by DS publishes ProductTaxonomyTypeSourceEvent`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        serviceEventTestFixture.createProductTaxonomyTypeSource(
            productToken = productToken,
            brandToken = brand.token,
            status = INFERRED_BY_DS,
        )

        eventBus.clearAllEvents()

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    name = "NewName",
                    patchName = true,
                ),
            ),
        )

        brandUserTester.submitBatchProductUpdate(request)

        with(eventBus.listPublishedEvents<ProductTaxonomyTypeSourceEvent>().single()) {
            assertThat(productToken).isEqualTo(productToken)
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(status).isEqualTo(CONFIRMED_BY_BRAND)
        }
    }

    @Test
    @RunJobs
    fun `submitting batch update on product with taxonomy type from brand does not publish ProductTaxonomyTypeSourceEvent`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        serviceEventTestFixture.createProductTaxonomyTypeSource(
            productToken = productToken,
            brandToken = brand.token,
            status = SPECIFIED_BY_BRAND,
        )

        eventBus.clearAllEvents()

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    name = "NewName",
                    patchName = true,
                ),
            ),
        )

        brandUserTester.submitBatchProductUpdate(request)

        assertThat(eventBus.listPublishedEvents<ProductTaxonomyTypeSourceEvent>()).isEmpty()
    }
}
