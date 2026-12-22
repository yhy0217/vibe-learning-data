package com.faire.product.wire.response_filters

import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductQueries
import com.faire.product.getProductFromV2ApiInV1Format
import com.faire.proto.data.Brand
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionProductDataFilterTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(
            BackendExclusivityAgreementModule,
            BackendProductPageModule,
        )
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setup() {
        brand = brandBuilderProvider.get().build()
        retailerUser = retailerUserTesterFactory.signUp()
        productToken = productBuilderProvider.get()
            .setUnitMultiplier(5)
            .setMinOrderQuantity(20)
            .build(brand)
            .token!!.toToken()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can we replicate the caching bug and does the filter patch it `() {
        val product = retailerUser.getProductFromV2ApiInV1Format(productToken.id)
        assertThat(product.unitMultiplier).isEqualTo(5)
        assertThat(product.options.single().unitMultiplier).isEqualTo(5)

        // Simulate a change in the product
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                unitMultiplier = 2,
            )
        }

        // Check that this test does reproduce FD-269984 - the wireAdapter should return an outdated ProductOption
        val updatedProductInternal = transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ProductQueries.findByToken(session, productToken))
        }
        assertThat(updatedProductInternal.unitMultiplier).isEqualTo(2)
        // The unit multiplier of the option SHOULD be 2, but due to the caching bug, it is still 5
        assertThat(updatedProductInternal.options.single().unitMultiplier).isEqualTo(5)

        // However, if calling the API, the wire filter will update the option
        val productAfter = retailerUser.getProductFromV2ApiInV1Format(productToken.id)
        assertThat(productAfter.unitMultiplier).isEqualTo(2)
        assertThat(productAfter.options.single().unitMultiplier).isEqualTo(2)
    }
}
