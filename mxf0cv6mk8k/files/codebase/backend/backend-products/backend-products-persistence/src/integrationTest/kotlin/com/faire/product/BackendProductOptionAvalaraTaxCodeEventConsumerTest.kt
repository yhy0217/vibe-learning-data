package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductOptionAvalaraTaxCode
import com.faire.catalogs.products.updateProductOptionAvalaraTaxCode
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductOptionAvalaraTaxCodeEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: Brand
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        productToken = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken()).token
    }

    @Test
    fun `replicates product option avalara tax code on create and update`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        serviceEventFixture.createProductOption(optionToken = productOptionToken, productToken = productToken)

        serviceEventFixture.createProductOptionAvalaraTaxCode(
            productOptionToken = productOptionToken,
            avalaraTaxCode = "P0000000",
            source = "test-source",
            batchId = "test-batch-id",
        )

        transactor.callReplicaReadOnly { session ->
            val entity = BackendProductOptionAvalaraTaxCodeQueries.singleOrNullByProductOptionToken(
                session,
                productOptionToken,
            )!!
            assertThat(entity.productOptionToken).isEqualTo(productOptionToken)
            assertThat(entity.avalaraTaxCode).isEqualTo("P0000000")
            assertThat(entity.source).isEqualTo("test-source")
            assertThat(entity.batchId).isEqualTo("test-batch-id")
            assertThat(entity.sourceVersion).isEqualTo(1L)
        }

        serviceEventFixture.updateProductOptionAvalaraTaxCode(productOptionToken) { event ->
            event.copy(avalaraTaxCode = "P1111111")
        }

        transactor.callReplicaReadOnly { session ->
            val entity = BackendProductOptionAvalaraTaxCodeQueries.singleOrNullByProductOptionToken(
                session,
                productOptionToken,
            )!!
            assertThat(entity.avalaraTaxCode).isEqualTo("P1111111")
            assertThat(entity.sourceVersion).isEqualTo(2L)
        }
    }
}
