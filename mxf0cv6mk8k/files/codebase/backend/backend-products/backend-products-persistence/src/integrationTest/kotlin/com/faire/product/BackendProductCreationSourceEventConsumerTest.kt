package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductCreationSourceEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get()
            .setName("CreationSourceTestBrand")
            .build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    fun `create product creation source - sync product before creation source`() {
        val product = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken())
        val productToken = product.token
        val brandToken = product.brandToken

        serviceEventFixture.createProductCreationSource(
            productToken = productToken,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.getOwnerToken(),
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
            brandToken = brandToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductCreationSource = ProductCreationSourceQueries
                .singleOrNullByProductToken(session, productToken)!!
            with(dbProductCreationSource) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(createdBy!!).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdByUserToken!!).isEqualTo(brandUser.getOwnerToken())
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdWithApiPartnerToken).isNull()
            }
        }
    }

    @Test
    fun `create product creation source - ignore duplicate events`() {
        val product = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken())
        val productToken = product.token
        val brandToken = product.brandToken
        val brandUserToken = brandUser.getOwnerToken()

        serviceEventFixture.createProductCreationSource(
            productToken = productToken,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserToken,
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
            brandToken = brandToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductCreationSource = ProductCreationSourceQueries
                .singleOrNullByProductToken(session, productToken)!!
            with(dbProductCreationSource) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(createdBy!!).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdByUserToken!!).isEqualTo(brandUserToken)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdWithApiPartnerToken).isNull()
            }
        }

        // Using a different createdWith for the second event, we confirm it was ignored.
        serviceEventFixture.createProductCreationSource(
            productToken = productToken,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserToken,
            createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
            createdWithApiPartnerToken = null,
            brandToken = brandToken,
        )
        transactor.callReplicaReadOnly { session ->
            val dbProductCreationSource = ProductCreationSourceQueries
                .singleOrNullByProductToken(session, productToken)!!
            with(dbProductCreationSource) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(createdBy!!).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdByUserToken!!).isEqualTo(brandUserToken)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdWithApiPartnerToken).isNull()
            }
        }
    }

    @Test
    fun `create product creation source - sync creation source before other entities`() {
        val productToken = Token.generate<PRODUCT>()
        val brandUserToken = brandUser.getOwnerToken()

        // The ProductCreationSourceEvent arrives first
        serviceEventFixture.createProductCreationSource(
            productToken = productToken,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserToken,
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
            brandToken = brand.token!!.toToken(),
        )

        // followed by the Product events
        serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
        )

        // The resulting DB state contains all the data expected, including product token.
        transactor.callReplicaReadOnly { session ->
            val dbProductCreationSource = ProductCreationSourceQueries
                .singleOrNullByProductToken(session, productToken)!!
            with(dbProductCreationSource) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(createdBy!!).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdByUserToken!!).isEqualTo(brandUserToken)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdWithApiPartnerToken).isNull()
            }
        }
    }
}
