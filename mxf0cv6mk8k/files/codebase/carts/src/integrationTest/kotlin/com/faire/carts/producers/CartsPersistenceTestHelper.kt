package com.faire.carts.producers

import com.faire.brands.BrandEvent
import com.faire.carts.issues.auto_resolution.CartItemIssueMetadata
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.DbCartItemIssueAction
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPersistenceTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val dbBrandCartFactory: DbBrandCart.Factory,
    private val dbCartItemFactory: DbCartItem.Factory,
    private val dbCartItemIssueFactory: DbCartItemIssue.Factory,
    private val dbCartItemIssueResolutionFactory: DbCartItemIssueResolution.Factory,
    private val clock: TestClock,
) {
    fun createBrandCartWithCartItem(
        cartToken: Token<CART>,
        savedForLater: Boolean,
        brand: BrandEvent,
        product: TestSetupProduct,
    ) {
        transactor.callPrimary { session ->
            val dbCart = session.createYawnCriteria(DbCartTable) { cart ->
                addEq(cart.token, cartToken)
            }.uniqueResult()!!
            val dbBrandCart = dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCart,
                brandToken = brand.token,
                savedForLater = savedForLater,
                fulfilledByFaireStatus = brand.fulfilledByFaireStatus,
            )
            dbCartItemFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCart,
                dbBrandCart = dbBrandCart,
                isCustomProduct = false,
                brandToken = brand.token,
                productToken = product.token,
                productOptionToken = product.options.single().token,
                price = moneyOf(10_00, "USD"),
                retailPrice = moneyOf(10_00, "USD"),
                quantity = 1L,
                includesTester = false,
                testerPriceCents = null,
                addedToCartAt = clock.currentDateTime(),
                productCollectionToken = null,
                savedForLater = false,
                selected = true,
            )
        }
    }

    fun createDbCartItemIssue(
        session: WriteSession,
        cartItemToken: Token<CART_ITEM>,
        reason: CartItemIssue.Reason = TESTING_ONLY_ISSUE_ONE,
    ) {
        val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)

        val dbCartItemIssue = dbCartItemIssueFactory.create(
            session = session,
            staleEntityVersion = 1L,
            staleEntityToken = dbCartItem.token,
            dbCartItem = dbCartItem,
            issue = CartItemIssue(
                reason = reason,
                message = "Testing only issue $reason",
            ),
            now = clock.currentDateTime(),
        )
        session.save(dbCartItemIssue)

        for (action in listOf(CartItemIssue.Action.ACK, CartItemIssue.Action.REMOVE)) {
            val dbCartItemIssueAction = DbCartItemIssueAction.Factory.create(
                session = session,
                cartItemToken = cartItemToken,
                reason = reason,
                action = action,
            )
            session.save(dbCartItemIssueAction)
        }
    }

    /**
     * Creates a DbCartItemIssue with full control over the issue details and returns it.
     * Useful for tests that need to inspect or use the created issue object.
     */
    fun createDbCartItemIssue(
        session: WriteSession,
        dbCartItem: DbCartItem,
        staleEntityToken: Token<*>,
        staleEntityVersion: Long,
        issue: CartItemIssue,
    ): DbCartItemIssue {
        return dbCartItemIssueFactory.create(
            session = session,
            staleEntityVersion = staleEntityVersion,
            staleEntityToken = staleEntityToken,
            dbCartItem = dbCartItem,
            issue = issue,
            now = clock.currentDateTime(),
        )
    }

    fun createDbCartItemIssueResolution(
        brandCartToken: Token<BRAND_CART>,
        cartItemToken: Token<CART_ITEM>,
        reason: CartItemIssue.Reason,
        type: ResolutionType,
        metadata: CartItemIssueMetadata? = null,
        stringKey: String = "",
    ) {
        transactor.callPrimary { session ->
            dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = brandCartToken,
                cartItemToken = cartItemToken,
                originalIssueReason = reason,
                type = type,
                stringKey = stringKey,
                metadata = metadata,
            )
        }
    }
}
