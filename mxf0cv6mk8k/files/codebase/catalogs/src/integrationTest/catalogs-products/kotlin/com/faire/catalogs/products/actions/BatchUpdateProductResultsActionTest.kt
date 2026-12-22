package com.faire.catalogs.products.actions

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.getBatchProductUpdateResults
import com.faire.catalogs.products.submitBatchProductUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.product.SubmitProductBatchUpdateRequest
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
internal class BatchUpdateProductResultsActionTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `batch results can be retrieved after a batch update is submitted`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    name = "NewName",
                    patchName = true,
                ),
            ),
        )

        val batchToken = brandUserTester.submitBatchProductUpdate(request).batchOperationToken

        assertThat(batchToken).isNotNull()
        val resultResponse = brandUserTester.getBatchProductUpdateResults(batchToken!!)
        with(resultResponse) {
            assertThat(results).hasSize(1)
            assertThat(results.first().itemToken).isEqualTo(productToken.id)
        }
    }
}
