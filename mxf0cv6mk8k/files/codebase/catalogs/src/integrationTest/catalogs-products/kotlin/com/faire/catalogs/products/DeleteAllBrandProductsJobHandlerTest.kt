package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.jobs.DeleteAllBrandProductsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DeleteAllBrandProductsJobHandlerTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var jobHandler: DeleteAllBrandProductsJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `deleting all of a brand's products uses the job's change source`() {
        val brand: BrandEvent = brandBuilderProvider.get().build()
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()

        productChangeSourceContext.reset()

        jobHandler.handle(DeleteAllBrandProductsJob(brand.token, ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE))

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(SOFT_DELETED)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            null, // cleaned after deletion
        )
    }
}
