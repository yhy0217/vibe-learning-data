package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolutionEngineSkipReasonsTest {
    @MiskTestModule
    val module = TestCartsAppModule(bindRealCartItemIssueResolvers = false)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var skipReasonsResolver: AutoResolutionSkipReasonsResolver

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product1: TestSetupProduct
    private lateinit var product2: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product1 = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand)
    }

    @Test
    @RunJobs
    fun `skips OOS issues for non-prepack items but resolves other issues`() {
        val productOption1 = product1.options.single()
        val productOption2 = product2.options.single()

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 6L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 12L,
                ),
            ),
        )

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItems = cart.brandCarts.single().cartItems.values.toList()
        val cartItemToken1 = cartItems.first { it.productToken == product1.token.id }.token!!.toToken<CART_ITEM>()
        val cartItemToken2 = cartItems.first { it.productToken == product2.token.id }.token!!.toToken<CART_ITEM>()

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken1, PRODUCT_OUT_OF_STOCK)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken2, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(
            cartToken = cart.token!!.toToken(),
            brandToken = brand.token,
            skipReasonsForNonPrepackItems = setOf(PRODUCT_OUT_OF_STOCK),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem1 = CartItemQueries.findByToken(session, cartItemToken1)
            assertThat(dbCartItem1.quantity).isEqualTo(6L)

            val oosIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItemToken1))
            assertThat(oosIssues[cartItemToken1]).isNotEmpty()

            val dbCartItem2 = CartItemQueries.findByToken(session, cartItemToken2)
            assertThat(dbCartItem2.quantity).isEqualTo(0L)

            val testIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItemToken2))
            assertThat(testIssues).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `skip reasons for non-prepack items do not affect prepack items`() {
        val prepackToken = addPrepackWithIssuesToCart()

        autoResolutionEngine.autoResolveCartItemIssues(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            skipReasonsForNonPrepackItems = setOf(TESTING_ONLY_ISSUE_ONE),
        )

        assertThat(prepackCartItemQuantities(prepackToken)).containsOnly(0L)
        assertThat(prepackCartItemIssues(prepackToken)).isEmpty()
    }

    @Test
    @RunJobs
    fun `skips prepack issues whose reason is in the prepack skip reasons`() {
        val prepackToken = addPrepackWithIssuesToCart()
        val quantitiesBefore = prepackCartItemQuantities(prepackToken)

        autoResolutionEngine.autoResolveCartItemIssues(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            skipReasonsForNonPrepackItems = setOf(),
            skipReasonsForPrepackItems = setOf(TESTING_ONLY_ISSUE_ONE),
        )

        assertThat(prepackCartItemQuantities(prepackToken)).isEqualTo(quantitiesBefore).doesNotContain(0L)
        assertThat(prepackCartItemIssues(prepackToken)).isNotEmpty().allMatch { it == TESTING_ONLY_ISSUE_ONE }
    }

    @Test
    fun `skips out-of-stock prepack issues only while the flattened prepack toggle is on for the retailer`() {
        val retailerToken = retailerUser.retailerToken
        assertThat(skipReasonsResolver.forNonPrepackItems).containsExactly(PRODUCT_OUT_OF_STOCK)
        assertThat(skipReasonsResolver.forPrepackItems(retailerToken)).containsExactly(PRODUCT_OUT_OF_STOCK)
        assertThat(skipReasonsResolver.forPrepackItems(null)).isEmpty()

        settingsMutator.writeSingleValue(LIVE_OOS_CART_ITEMS_PREPACK_261117, false)

        assertThat(skipReasonsResolver.forNonPrepackItems).containsExactly(PRODUCT_OUT_OF_STOCK)
        assertThat(skipReasonsResolver.forPrepackItems(retailerToken)).isEmpty()
    }

    private fun addPrepackWithIssuesToCart(): Token<PREPACK> {
        val prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .build(brand)
        val prepackToken = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.options[0],
            productOption2 = prepackProduct.options[1],
        ).token

        retailerUser.addPrePackToCart(prepackToken, quantity = 6L)

        transactor.callPrimary { session ->
            val allDbCartItems = CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = retailerUser.cartToken,
                productCollectionTokens = setOf(prepackToken),
            ).values.flatten()

            for (cartItem in allDbCartItems) {
                cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem.token, TESTING_ONLY_ISSUE_ONE)
            }
        }
        return prepackToken
    }

    private fun prepackCartItemQuantities(prepackToken: Token<PREPACK>): List<Long> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = retailerUser.cartToken,
                productCollectionTokens = setOf(prepackToken),
            ).values.flatten().map { it.quantity }
        }
    }

    private fun prepackCartItemIssues(prepackToken: Token<PREPACK>): List<CartItemIssue.Reason> {
        return transactor.callPrimaryReadOnly { session ->
            val cartItemTokens = CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = retailerUser.cartToken,
                productCollectionTokens = setOf(prepackToken),
            ).values.flatten().map { it.token }
            CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, cartItemTokens).values.flatten().map { it.reason }
        }
    }
}
