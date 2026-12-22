package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductOptionTaxProfile
import com.faire.catalogs.products.updateProductOptionTaxProfile
import com.faire.common.ReducedTaxRate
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
import com.faire.users.BrandUserTester
import com.google.common.hash.HashCode
import com.google.common.hash.Hashing
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductOptionTaxProfileEventConsumerTest {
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

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        // TODO(FD-237723): Remove once existing Product is not needed.
        productToken = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken()).token
    }

    @Test
    fun `create and update option tax profile`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val expectedReducedRates = listOf(ReducedTaxRate.BEL_0_VAT)
        val reducedRatesString = Hashing.sha256().hashString(
            expectedReducedRates.sorted().joinToString(";"),
            Charsets.UTF_8,
        ).toString()

        // send the product option first so we can populate the join on initial sync
        // temporarily required until we can add the productToken to the event
        serviceEventFixture.createProductOption(optionToken = productOptionToken, productToken = productToken)

        serviceEventFixture.createProductOptionTaxProfile(
            optionToken = productOptionToken,
            brandToken = brand.token!!.toToken(),
            reducedRatesHash = reducedRatesString,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductOptionTaxProfile =
                ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(session, productOptionToken)!!
            with(dbProductOptionTaxProfile) {
                assertThat(productOptionToken).isEqualTo(productOptionToken)
                assertThat(reduceRatesSha256Hash).isEqualTo(HashCode.fromString(reducedRatesString).asBytes())
            }
        }

        serviceEventFixture.updateProductOptionTaxProfile(
            optionToken = productOptionToken,
        ) { event -> event.copy(reducedRatesSha256Hash = null) }

        transactor.callReplicaReadOnly { session ->
            val dbProductOptionTaxProfile =
                ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(session, productOptionToken)!!
            with(dbProductOptionTaxProfile) {
                assertThat(productOptionToken).isEqualTo(productOptionToken)
                assertThat(reduceRatesSha256Hash).isNull()
            }
        }
    }
}
