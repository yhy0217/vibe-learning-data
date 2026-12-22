package com.faire.carts.issues

import com.faire.brands.BrandEvent
import com.faire.carts.CartItemIssuesCalculator
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.MaybeRefreshIssuesResult.IssuesCreated
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason
import com.faire.proto.data.CartItemIssue.UpdatedCartItemInformation
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsCartItemIssuesServiceTest {
    val cartItemIssuesCalculatorStub = mockk<CartItemIssuesCalculator>(relaxed = true)

    @MiskTestModule
    val module = Modules.override(TestCartsAppModule(bindRealCartItemIssueResolvers = false))
        .with(object : KAbstractModule() {
            override fun configure() {
                bind<CartItemIssuesCalculator>().toInstance(cartItemIssuesCalculatorStub)
            }
        })

    @Inject
    private lateinit var cartsCartItemIssuesService: CartsCartItemIssuesService

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var cartItemToken: Token<CART_ITEM>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setTesterPrice(moneyOf(5_00, USD))
            .build(brand)

        val productOption = product.options.single()
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 6L,
                    includesTester = true,
                ),
            ),
        )
        cartItemToken = retailerUser.getCart().getAllCartItems().single().token!!.toToken<CART_ITEM>()
    }

    @Test
    @RunJobs
    fun `forceRefreshIssuesForCartItems with empty cart items returns zero created issues`() {
        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, listOf())
            assertThat(result).isEqualTo(IssuesCreated(0))
        }
    }

    @Test
    @RunJobs
    fun `forceRefreshIssuesForCartItems persists issues in database`() {
        val mockIssue1 = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_ONE,
            message = "Test issue 1",
            cartItemToken = cartItemToken.id,
        )

        val mockIssue2 = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_TWO,
            message = "Test issue 2",
            cartItemToken = cartItemToken.id,
        )

        every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
            mapOf(cartItemToken to setOf(mockIssue1, mockIssue2))

        val cartToken = retailerUser.getCart().token!!.toToken<CART>()
        val cartItems = listOf(
            CartItemForCartItemIssuesService(
                token = cartItemToken,
                cartToken = cartToken,
                cartItemVersion = 1L,
            ),
        )

        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
            assertThat(result).isEqualTo(IssuesCreated(2))
        }

        // Verify issues are persisted in database
        val persistedIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
        }
        assertThat(persistedIssues.values.flatten()).hasSize(2)
        assertThat(persistedIssues.values.flatten().map { it.reason }).containsExactlyInAnyOrder(
            Reason.TESTING_ONLY_ISSUE_ONE,
            Reason.TESTING_ONLY_ISSUE_TWO,
        )
    }

    @Test
    @RunJobs
    fun `deleteNonPersistingIssuesForCartItems only deletes issues that changed`() {
        val cartToken = retailerUser.getCart().token!!.toToken<CART>()

        // Create initial issues
        val initialIssue1 = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_ONE,
            message = "Test issue 1",
            cartItemToken = cartItemToken.id,
        )

        val initialIssue2 = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_TWO,
            message = "Test issue 2",
            cartItemToken = cartItemToken.id,
        )

        every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
            mapOf(cartItemToken to setOf(initialIssue1, initialIssue2))

        val cartItems = listOf(
            CartItemForCartItemIssuesService(
                token = cartItemToken,
                cartToken = cartToken,
                cartItemVersion = 1L,
            ),
        )

        // First refresh creates both issues
        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
            assertThat(result).isEqualTo(IssuesCreated(2))
        }

        val issuesAfterFirst = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
        }
        assertThat(issuesAfterFirst.values.flatten()).hasSize(2)

        // Now return only one issue, and it should only delete the missing one
        val modifiedIssue1 = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_ONE,
            message = "Modified test issue 1",
            cartItemToken = cartItemToken.id,
        )

        every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
            mapOf(cartItemToken to setOf(modifiedIssue1))

        // Second refresh should delete the missing issue and recreate the changed one
        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
            assertThat(result).isEqualTo(IssuesCreated(1))
        }

        val issuesAfterSecond = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
        }
        assertThat(issuesAfterSecond.values.flatten()).hasSize(1)
        assertThat(issuesAfterSecond.values.flatten().first().reason).isEqualTo(Reason.TESTING_ONLY_ISSUE_ONE)
        assertThat(issuesAfterSecond.values.flatten().first().message).isEqualTo("Modified test issue 1")
    }

    @Test
    @RunJobs
    fun `optimization behavior with existing identical issues avoids unnecessary DB operations`() {
        val cartToken = retailerUser.getCart().token!!.toToken<CART>()

        // Create an initial issue
        val mockIssue = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_ONE,
            message = "Test issue",
            cartItemToken = cartItemToken.id,
        )

        every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
            mapOf(cartItemToken to setOf(mockIssue))

        val cartItems = listOf(
            CartItemForCartItemIssuesService(
                token = cartItemToken,
                cartToken = cartToken,
                cartItemVersion = 1L,
            ),
        )

        // First refresh creates the issue
        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
            assertThat(result).isEqualTo(IssuesCreated(1))
        }

        val issuesAfterFirst = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
        }
        assertThat(issuesAfterFirst.values.flatten()).hasSize(1)

        // Second refresh with same issues should not recreate them
        transactor.callPrimary { session ->
            val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
            assertThat(result).isEqualTo(IssuesCreated(0))
        }

        val issuesAfterSecond = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
        }
        assertThat(issuesAfterSecond.values.flatten()).hasSize(1)
        // With optimization enabled, the issue should still exist with same reason
        assertThat(issuesAfterSecond.values.flatten().first().reason).isEqualTo(Reason.TESTING_ONLY_ISSUE_ONE)
    }

    @Test
    @RunJobs
    fun `isIdentical logic - only different issues get recreated`() {
        val cartToken = retailerUser.getCart().token!!.toToken<CART>()
        val cartItems = listOf(CartItemForCartItemIssuesService(cartItemToken, 1L, cartToken))

        val baseIssue = CartItemIssue(
            reason = Reason.TESTING_ONLY_ISSUE_ONE,
            message = "base message",
            cartItemToken = cartItemToken.id,
            actions = listOf(CartItemIssue.Action.REMOVE),
        )

        // Test cases: [description, baseIssue, modifier lambda (null = no change = should not recreate)]
        val testCases = listOf(
            Triple(
                "identical issue",
                baseIssue,
                null,
            ),
            Triple(
                "different message",
                baseIssue,
                { baseIssue: CartItemIssue -> baseIssue.copy(message = "different message") },
            ),
            Triple(
                "different suggestedQuantity",
                baseIssue,
                { baseIssue: CartItemIssue -> baseIssue.copy(suggestedQuantity = 10L) },
            ),
            Triple(
                "different actions",
                baseIssue,
                { baseIssue: CartItemIssue -> baseIssue.copy(actions = listOf(CartItemIssue.Action.CHANGE_QUANTITY)) },
            ),
            Triple(
                "empty actions",
                baseIssue,
                { baseIssue: CartItemIssue -> baseIssue.copy(actions = listOf()) },
            ),
            Triple(
                "same price field, different amount",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(10_00, USD)),
                ),
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(15_00, USD)))
                },
            ),
            Triple(
                "same testerPrice field, different amount",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(testerPrice = moneyOf(5_00, USD)),
                ),
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(testerPrice = moneyOf(8_00, USD)))
                },
            ),
            Triple(
                "same hasTester field, different value",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(hasTester = true),
                ),
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(hasTester = false))
                },
            ),
            Triple(
                "different updatedCartInformation field types - price to hasTester",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(10_00, USD)),
                ),
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(hasTester = true))
                },
            ),
            Triple(
                "different updatedCartInformation field types - hasTester to testerPrice",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(hasTester = true),
                ),
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(testerPrice = moneyOf(5_00, USD)))
                },
            ),
            Triple(
                "add updatedCartInformation - null to price",
                baseIssue,
                { baseIssue: CartItemIssue ->
                    baseIssue.copy(updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(10_00, USD)))
                },
            ),
            Triple(
                "remove updatedCartInformation - price to null",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(10_00, USD)),
                ),
                { baseIssue: CartItemIssue -> baseIssue.copy(updatedCartInformation = null) },
            ),
            Triple(
                "identical price field",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(price = moneyOf(10_00, USD)),
                ),
                null,
            ),
            Triple(
                "identical hasTester field",
                baseIssue.copy(
                    updatedCartInformation = UpdatedCartItemInformation(hasTester = true),
                ),
                null,
            ),
        )

        for ((description, baseIssue, modifier) in testCases) {
            val shouldRecreate = modifier != null

            every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
                mapOf(cartItemToken to setOf(baseIssue))

            transactor.callPrimary { session ->
                val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
                assertThat(result).isEqualTo(IssuesCreated(1))
            }

            val testIssue = modifier?.invoke(baseIssue) ?: baseIssue
            every { cartItemIssuesCalculatorStub.getCartItemIssues(any(), any(), any(), any(), any()) } returns
                mapOf(cartItemToken to setOf(testIssue))

            transactor.callPrimary { session ->
                val result = cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems)
                val expectedCount = if (shouldRecreate) 1 else 0
                assertThat(result).describedAs("Test case: $description").isEqualTo(IssuesCreated(expectedCount))
            }

            // Cleanup for next test
            transactor.callPrimary { session ->
                val existingIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, setOf(cartItemToken))
                for (dbCartItemIssues in existingIssues.values) {
                    for (dbCartItemIssue in dbCartItemIssues) {
                        for (action in dbCartItemIssue.actions) {
                            session.delete(action)
                        }
                        session.delete(dbCartItemIssue)
                    }
                }
            }
        }
    }
}
