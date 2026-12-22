package com.faire.carts.producers

import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.metrics.AutoResolutionAppliedMetric
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.protos.cartItemToken
import com.faire.core.protos.productToken
import com.faire.persistence.TestDbFailureQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.exception.LockAcquisitionException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.sql.SQLException
import java.util.stream.Stream

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolveCartItemIssuesProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule(bindRealCartItemIssueResolvers = false)

    @Inject
    private lateinit var producer: AutoResolveCartItemIssuesProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var testDbFailureQueryInterceptor: TestDbFailureQueryInterceptor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var product1: TestSetupProduct
    private lateinit var product2: TestSetupProduct
    private lateinit var brandTokensToBrandCartTokens: Map<Token<BRAND>, Token<BRAND_CART>>

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, false)
        retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        product1 = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand)

        val cart = retailerUserTester.addToCart(product1)
        retailerUserTester.addToCart(product2)

        brandTokensToBrandCartTokens = mapOf(
            brand.token to cart.brandCarts.single().token!!.toToken(),
        )
    }

    @Test
    fun `returns unresolved cart items when auto resolution hits db contention`() {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem1.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }

        val cartItemIssues = mapOf(
            cartItem1.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem1.cartItemToken.id,
                ),
            ),
        )

        val validatedGetCartRequest = getValidatedGetCartRequest()

        testDbFailureQueryInterceptor.maybeBuildThrowable = {
            LockAcquisitionException("lock timeout", SQLException())
        }

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = cartItemIssues,
            validatedGetCartRequest = validatedGetCartRequest,
        ).cartItemsWithoutProductFields
        testDbFailureQueryInterceptor.maybeBuildThrowable = null

        assertThat(result).isEqualTo(cartItemsWithoutProductFields)

        val remainingIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItem1.cartItemToken))
        }
        assertThat(remainingIssues[cartItem1.cartItemToken]).isNotEmpty()
    }

    private fun getCartItemsWithoutProductFields(): List<CartItemWithoutProductFields> {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(CartItemQueries.getAllCartItemsForCart(session, retailerUserTester.cartToken))
        }
    }

    @Test
    fun `resolves cart item issues and returns updated cart items`() {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        // Create issue only for first cart item
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem1.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }

        val cartItemIssues = mapOf(
            cartItem1.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem1.cartItemToken.id,
                ),
            ),
        )

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = cartItemIssues,
            validatedGetCartRequest = getValidatedGetCartRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result).hasSize(2)
        assertThat(result.map { it.cartItem?.quantity }).containsExactlyInAnyOrder(6L, 0L)
        MetricAssert.assertThatMetric(AutoResolutionAppliedMetric)
            .withLabels(
                AutoResolutionAppliedMetric.Labels.PATH withValue AutoResolutionAppliedMetric.Path.SYNC,
                AutoResolutionAppliedMetric.Labels.REASON withValue CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `does not resolve issues in read-only mode`() {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem1.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }

        val cartItemIssues = mapOf(
            cartItem1.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem1.cartItemToken.id,
                ),
            ),
        )

        val validatedGetCartRequest = getValidatedGetCartRequest()

        val result = retailerUserTester.inReadOnlySession {
            producer.produces(
                isCartForBrandInvoice = false,
                isCartForPurchaseOrder = false,
                cartItemsWithoutProductFields = cartItemsWithoutProductFields,
                brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
                cartItemIssues = cartItemIssues,
                validatedGetCartRequest = validatedGetCartRequest,
            ).cartItemsWithoutProductFields
        }

        assertThat(result).hasSize(2)
        assertThat(result).isEqualTo(cartItemsWithoutProductFields)

        val remainingIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItem1.cartItemToken))
        }
        assertThat(remainingIssues[cartItem1.cartItemToken]).isNotEmpty()
    }

    @Test
    fun `returns unchanged cart items when no issues exist`() {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItemIssues = mapOf<String, Set<CartItemIssue>>()

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = cartItemIssues,
            validatedGetCartRequest = getValidatedGetCartRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result).hasSize(2)
        assertThat(result).isEqualTo(cartItemsWithoutProductFields)
    }

    @Test
    fun `does not resolve issues on non-paginated requests`() {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem1.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }

        val cartItemIssues = mapOf(
            cartItem1.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem1.cartItemToken.id,
                ),
            ),
        )
        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = cartItemIssues,
            validatedGetCartRequest = getValidatedGetCartRequest(withoutPagination = true),
        ).cartItemsWithoutProductFields

        // Verify that cart items remain unchanged (issues were not resolved)
        assertThat(result).hasSize(2)
        assertThat(result).isEqualTo(cartItemsWithoutProductFields)

        val resultItem1 = result.first { it.productToken == product1.token }
        val resultItem2 = result.first { it.productToken == product2.token }

        // Both items should still have their original quantity of 6
        assertThat(resultItem1.cartItem!!.quantity).isEqualTo(6)
        assertThat(resultItem2.cartItem!!.quantity).isEqualTo(6)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `does not resolve issues on cart fetches when the skip experiment is on`(byBrandTokens: Boolean) {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, true)
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, false)
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = createTestingOnlyIssue(cartItem1),
            validatedGetCartRequest = if (byBrandTokens) getBrandCartsRequest() else getValidatedGetCartRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result).isEqualTo(cartItemsWithoutProductFields)

        val remainingIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItem1.cartItemToken))
        }
        assertThat(remainingIssues[cartItem1.cartItemToken]).isNotEmpty()
    }

    @Test
    fun `resolves issues on cart fetches by brand tokens when the skip experiment is off`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, true)
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = createTestingOnlyIssue(cartItem1),
            validatedGetCartRequest = getBrandCartsRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result.map { it.cartItem?.quantity }).containsExactlyInAnyOrder(6L, 0L)
    }

    @Test
    fun `does not resolve issues in the refetch after a cart update when the skip experiment is on`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, true)
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = createTestingOnlyIssue(cartItem1),
            validatedGetCartRequest = getFetchAfterCartUpdateRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result).isEqualTo(cartItemsWithoutProductFields)

        val remainingIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItem1.cartItemToken))
        }
        assertThat(remainingIssues[cartItem1.cartItemToken]).isNotEmpty()
    }

    @Test
    fun `resolves issues in the refetch after a cart update when the skip experiment is off`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, false)
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, true)
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        val result = producer.produces(
            isCartForBrandInvoice = false,
            isCartForPurchaseOrder = false,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = createTestingOnlyIssue(cartItem1),
            validatedGetCartRequest = getFetchAfterCartUpdateRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result.map { it.cartItem?.quantity }).containsExactlyInAnyOrder(6L, 0L)
    }

    @ParameterizedTest
    @MethodSource("brandInvoiceAndPurchaseOrderCartTypes")
    fun `does not resolve issues for non-standard cart types`(
        isCartForBrandInvoice: Boolean,
        isCartForPurchaseOrder: Boolean,
    ) {
        val cartItemsWithoutProductFields = getCartItemsWithoutProductFields()
        val cartItem1 = cartItemsWithoutProductFields.first { it.productToken == product1.token }

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem1.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }

        val cartItemIssues = mapOf(
            cartItem1.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem1.cartItemToken.id,
                ),
            ),
        )
        val result = producer.produces(
            isCartForBrandInvoice = isCartForBrandInvoice,
            isCartForPurchaseOrder = isCartForPurchaseOrder,
            cartItemsWithoutProductFields = cartItemsWithoutProductFields,
            brandCartTokensByBrandToken = brandTokensToBrandCartTokens,
            cartItemIssues = cartItemIssues,
            validatedGetCartRequest = getValidatedGetCartRequest(),
        ).cartItemsWithoutProductFields

        assertThat(result).hasSize(2)
        assertThat(result).isEqualTo(cartItemsWithoutProductFields)
    }

    companion object {
        @JvmStatic
        fun brandInvoiceAndPurchaseOrderCartTypes(): Stream<Arguments> = Stream.of(
            Arguments.of(true, false),
            Arguments.of(false, true),
        )
    }

    private fun createTestingOnlyIssue(cartItem: CartItemWithoutProductFields): Map<String, Set<CartItemIssue>> {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem.cartItemToken, CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE)
        }
        return mapOf(
            cartItem.cartItemToken.id to setOf(
                CartItemIssue(
                    reason = CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE,
                    cartItemToken = cartItem.cartItemToken.id,
                ),
            ),
        )
    }

    private fun getFetchAfterCartUpdateRequest(): ValidatedGetCartRequest {
        return getCartRequestValidator.validateFetchAfterCartUpdateRequest(
            cartToken = retailerUserTester.cartToken,
            retailerToken = retailerUserTester.retailerToken,
            brandTokens = brandTokensToBrandCartTokens.keys,
            amountAddedByCartItem = mapOf(),
            editedShipmentKeysByBrand = mapOf(),
        )
    }

    private fun getBrandCartsRequest(): ValidatedGetCartRequest {
        return getCartRequestValidator.validateBrandCartsRequest(
            cartToken = retailerUserTester.cartToken,
            brandTokens = brandTokensToBrandCartTokens.keys,
            retailerToken = retailerUserTester.retailerToken,
        )
    }

    private fun getValidatedGetCartRequest(withoutPagination: Boolean = false): ValidatedGetCartRequest {
        return retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(
                request = GetCartRequest(
                    cartToken = retailerUserTester.cartToken.id,
                    maxResults = if (withoutPagination) null else 10,
                ),
            )
        }
    }
}
