package com.faire.product

import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.capabilities.ServiceAccount
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.product.api.InternalProductApi
import com.faire.proto.data.BatchProductRequest
import com.faire.proto.data.BatchProductResponse
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AbstractUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.ServiceAccountTestDelegator
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.AI_TOOLS)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
    ],
)
internal class InternalProductApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceAccountTestDelegator: ServiceAccountTestDelegator

    private lateinit var aiToolsServiceAccountTester: RetailerUserTester

    @Before
    fun setup() {
        // Setup AI_TOOLS service account user in the database
        serviceAccountTestDelegator.setup(ServiceAccount.AI_TOOLS)

        // Create a retailer user and delegate to AI_TOOLS service account
        val retailer = retailerUserTesterFactory.create()
        aiToolsServiceAccountTester = serviceAccountTestDelegator.delegate(retailer, ServiceAccount.AI_TOOLS)
    }

    @Test
    fun `invalid product`() {
        assertThatThrownBy {
            aiToolsServiceAccountTester.getProductsBatch("p_unknown")
        }.isNotFound()
    }

    @Test
    fun `multiple products`() {
        val brand1 = brandBuilderProvider.get().build()
        val brand2 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().build(brand1)
        val product2 = productBuilderProvider.get().build(brand2)

        with(aiToolsServiceAccountTester.getProductsBatch(product1.token!!, product2.token!!)) {
            assertThat(productResponses.getValue(product1.token!!).product!!.token!!).isEqualTo(product1.token)
            assertThat(productResponses.getValue(product2.token!!).product!!.token!!).isEqualTo(product2.token)
        }
    }

    @Test
    fun `returns eligible products and identifies ineligible products`() {
        val brand = brandBuilderProvider.get().build()
        val eligibleProduct = productBuilderProvider.get().build(brand)
        val ineligibleProduct = productBuilderProvider.get().makePreorderable().build(brand)

        with(aiToolsServiceAccountTester.getProductsBatch(eligibleProduct.token!!, ineligibleProduct.token!!)) {
            assertThat(productResponses.keys).containsExactly(eligibleProduct.token)
            assertThat(ineligibleProductTokens).containsExactly(ineligibleProduct.token)
        }
    }

    @Test
    fun `returns ineligible products when no product can be fetched`() {
        val brand = brandBuilderProvider.get().build()
        val ineligibleProduct = productBuilderProvider.get().makePreorderable().build(brand)

        with(aiToolsServiceAccountTester.getProductsBatch(ineligibleProduct.token!!)) {
            assertThat(productResponses).isEmpty()
            assertThat(ineligibleProductTokens).containsExactly(ineligibleProduct.token)
        }
    }

    @Test
    fun `no accessible by users`() {
        val loggedOut = anonymousUserTesterFactory.create()
        val retailer = retailerUserTesterFactory.create()
        val brand = brandUserTesterFactory.create(brandBuilderProvider.get().build())

        for (user in listOf(loggedOut, retailer, brand)) {
            assertThatThrownBy {
                user.getProductsBatch("p_token")
            }.isUnauthorized()
        }
    }
}

private fun AbstractUserTester.getProductsBatch(vararg productTokens: String): BatchProductResponse {
    return api<InternalProductApi>().getProductsBatch(BatchProductRequest(productTokens = productTokens.toList()))
}
