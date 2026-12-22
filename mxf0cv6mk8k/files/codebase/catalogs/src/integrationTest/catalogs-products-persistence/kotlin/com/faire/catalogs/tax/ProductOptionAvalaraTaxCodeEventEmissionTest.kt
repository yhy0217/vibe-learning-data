package com.faire.catalogs.tax

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.products.tax.ProductOptionAvalaraTaxCodeEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionAvalaraTaxCodeEventEmissionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productOptionAvalaraTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `create product option avalara tax code emits event`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            productOptionAvalaraTaxCodeFactory.create(
                session = session,
                productOptionToken = optionToken,
                avalaraTaxCode = "P0000000",
                source = "test-source",
                batchId = "test-batch-id",
            )
        }

        with(eventBus.takeEvents<ProductOptionAvalaraTaxCodeEvent>().single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(avalaraTaxCode).isEqualTo("P0000000")
            assertThat(version).isEqualTo(0)
            assertThat(source).isEqualTo("test-source")
            assertThat(batchId).isEqualTo("test-batch-id")
        }
    }
}
