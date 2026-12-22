package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCreation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductCreationEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        productToken = Token.generate()
        brandToken = brand.token!!.toToken()
    }

    @Test
    fun `consume product creation event does nothing when not source of truth`() {
        val product2 = serviceEventFixture.createProduct(
            brandToken = brandToken,
        )
        serviceEventFixture.createProductCreation(
            productToken = product2.token,
            brandToken = brandToken,
            createdAt = clock.currentDateTime(),
            source = ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = brandUser.getOwnerToken(),
                createdWith = Product.CreatedWith.EXTERNAL_API_V2,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductCreationSourceQueries.existsByProductToken(session, product2.token)).isFalse()
        }
    }
}
