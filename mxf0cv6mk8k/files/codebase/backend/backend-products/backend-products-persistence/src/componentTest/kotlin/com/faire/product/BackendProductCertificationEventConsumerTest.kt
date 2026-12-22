package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCertification
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCertificationType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class BackendProductCertificationEventConsumerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .withEntities(DbBrand::class, DbBackendProduct::class, DbBackendProductCertification::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(SingleEventConsumerModule.create<ProductCertificationEventConsumer>())
        .buildMiskTestModule(BackendProductCertificationEventConsumerTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brandToken = brandDbSeeder.seed()
        productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
    }

    @Test
    fun `creating a product certification works correctly in replicated monolith`() {
        serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )

        val certifications = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, productToken)
                .map { it.certificationType }
        }

        assertThat(certifications).contains(ProductCertificationType.USMCA)
    }
}
