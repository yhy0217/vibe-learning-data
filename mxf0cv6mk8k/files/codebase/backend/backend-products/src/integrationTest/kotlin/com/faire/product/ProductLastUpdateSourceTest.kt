package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.toJavaDuration

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductLastUpdateSourceTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productLastUpdateSourceFactory: DbProductLastUpdateSource.Factory

    @Inject
    private lateinit var catalogsProductUpdater: CatalogsProductUpdater

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var userToken: Token<USER>
    private lateinit var testDate: DateTime

    @Before
    fun setUp() {
        val brand = brandBuilderProvider.get()
            .build()
        brandToken = brand.token!!.toToken()
        userToken = brandUserTesterFactory.signUp(brand.token!!).userToken.toToken()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
        testDate = DateTime(2021, 1, 1, 0, 0)
    }

    @Test
    fun `DbProductLastUpdateSource is persisted correctly`() {
        transactor.callPrimary { session ->
            productLastUpdateSourceFactory.create(
                session,
                productToken = productToken,
                updatedBy = userToken,
                updatedProductVersion = 1,
                updatedWith = Product.CreatedWith.EXTERNAL_API_V2,
                productUpdatedAt = testDate,
            )
        }
        assertLastUpdateSource(
            expectedUpdatedWith = Product.CreatedWith.EXTERNAL_API_V2,
            expectedProductUpdatedAt = testDate,
            expectedUpdatedByUserToken = userToken,
        )
    }

    @Test
    fun `DbProductLastUpdateSource is created and updated from ProductLastUpdateSourceEvent`() {
        clock.setNow(testDate)
        generateLastUpdateSourceEvent(
            ProductCreationSource(
                createdBy = null,
                createdByUserToken = userToken,
                createdWith = Product.CreatedWith.SINGLE_PRODUCT_EDITOR,
            ),
        )

        assertLastUpdateSource(
            expectedUpdatedWith = Product.CreatedWith.SINGLE_PRODUCT_EDITOR,
            expectedProductUpdatedAt = testDate,
            expectedUpdatedByUserToken = userToken,
        )

        clock.advance(10.days.toJavaDuration())
        generateLastUpdateSourceEvent(
            source = ProductCreationSource(
                createdBy = null,
                createdByUserToken = userToken,
                createdWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
            ),
        )

        assertLastUpdateSource(
            expectedUpdatedWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
            expectedProductUpdatedAt = testDate.plusDays(10),
            expectedUpdatedByUserToken = userToken,
        )
    }

    @Test
    fun `ProductLastUpdateSourceEvent accepts a null user token`() {
        clock.setNow(testDate.plusDays(10))
        generateLastUpdateSourceEvent(
            source = ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
            ),
        )
        assertLastUpdateSource(
            expectedUpdatedWith = Product.CreatedWith.BULK_PRODUCT_EDITOR,
            expectedProductUpdatedAt = testDate.plusDays(10),
            expectedUpdatedByUserToken = null,
        )
    }

    private fun assertLastUpdateSource(
        expectedUpdatedWith: Product.CreatedWith,
        expectedProductUpdatedAt: DateTime,
        expectedUpdatedByUserToken: Token<USER>?,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbProductLastUpdateSource = session.createYawnCriteria(DbProductLastUpdateSourceTable).uniqueResult()!!
            with(dbProductLastUpdateSource) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(updatedBy).isEqualTo(expectedUpdatedByUserToken)
                assertThat(updatedWith).isEqualTo(expectedUpdatedWith)
                assertThat(productUpdatedAt).isEqualTo(expectedProductUpdatedAt)
            }
        }
    }

    private fun generateLastUpdateSourceEvent(source: ProductCreationSource) {
        catalogsProductUpdater.updateProductBySource(productToken, source) { it }
    }
}
