package com.faire.carts.persistence

import com.faire.carts.IssueState
import com.faire.carts.validators.CartItemForValidation
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private val VALID_STALE_ENTITY_TOKEN_TYPES = setOf(
    TokenType.BRAND,
    TokenType.CART,
    TokenType.CART_ITEM,
    TokenType.PRODUCT,
    TokenType.PRODUCT_OPTION,
    TokenType.PREPACK,
    TokenType.BRAND_CUSTOMER,
)
@Embeddable
internal data class CartItemIssueId(
    @Column(name = "cart_item_token")
    var cartItemToken: Token<CART_ITEM>,

    @Column(name = "reason")
    @Enumerated(EnumType.STRING)
    var reason: CartItemIssue.Reason,

    @Transient
    override val id: Id<DbCartItemIssue> = Id.of(0),
) : CompositeId<DbCartItemIssue>

@YawnEntity
@Entity
@Table(name = "cart_item_issues")
internal class DbCartItemIssue :
    DbCompositeKeyEntity<CartItemIssueId, DbCartItemIssue>,
    Wireable<CartItemIssue> {

    @EmbeddedId
    override lateinit var cid: CartItemIssueId
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var cartItem: DbCartItem
        protected set

    @Column(updatable = false)
    lateinit var cartToken: Token<CART>

    val reason: CartItemIssue.Reason
        get() = cid.reason

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var message: String

    @Column
    @Enumerated(EnumType.STRING)
    var state = IssueState.ACTION_PENDING

    @OneToMany(fetch = FetchType.EAGER, orphanRemoval = true)
    @JoinColumns(
        JoinColumn(
            name = "cart_item_token",
            referencedColumnName = "cart_item_token",
            updatable = false,
        ),
        JoinColumn(
            name = "reason",
            referencedColumnName = "reason",
            updatable = false,
        ),
    )
    var actions = mutableListOf<DbCartItemIssueAction>()
        protected set

    @Column
    var updatedWholesalePriceAmountMinor: Long? = null
        protected set

    @Column
    var updatedWholesalePriceCurrency: CurrencyUnit? = null
        protected set

    @Column
    var updatedHasTester: Boolean? = null
        protected set

    // this seems incorrect. Tester prices are still assumed USD, but there's work in progress to allow other currencies
    @Column
    var updatedTesterPriceAmountMinor: Long? = null
        protected set

    @Column
    var suggestedQuantity: Long? = null
        protected set

    @Column
    var staleEntityVersion: Long = 0
        protected set

    /**
     * This will either be a product token, or a product collection token. We support both token types because product
     * collections are not child entities of products and that is because we have collection types where the items do not
     * necessarily have the same backing product
     */
    @Column
    lateinit var staleEntityToken: Token<*>
        protected set

    @Column
    lateinit var createdAt: DateTime

    fun prepackOrCartItemToken(): String = cartItem.productCollection?.prepackTokenOrNull()?.id ?: cartItem.token.id

    fun createActions(
        session: WriteSession,
        cartItemToken: Token<CART_ITEM>,
        reason: CartItemIssue.Reason,
        actions: List<CartItemIssue.Action>,
    ) {
        for (action in this.actions) {
            // note: this might cause hibernate errors if we delete and then immediately recreate an issue with the same key
            session.delete(action)
        }
        this.actions.clear()

        for (action in actions.distinctBy { it.value }) {
            this.actions.add(DbCartItemIssueAction.Factory.create(session, cartItemToken, reason, action))
        }
    }

    fun isIdentical(issue: CartItemIssue): Boolean {
        return this.cid.cartItemToken.id == issue.cartItemToken &&
            this.message == issue.message!! &&
            this.state == IssueState.ACTION_PENDING &&
            this.updatedWholesalePriceAmountMinor == issue.updatedCartInformation?.price?.amountCents &&
            this.updatedWholesalePriceCurrency == (
                issue.updatedCartInformation?.price?.currencyUnit()
                    ?: issue.updatedCartInformation?.testerPrice?.currencyUnit()
                ) &&
            this.updatedHasTester == issue.updatedCartInformation?.hasTester &&
            this.updatedTesterPriceAmountMinor == issue.updatedCartInformation?.testerPrice?.amountCents &&
            this.suggestedQuantity == issue.suggestedQuantity &&
            this.actions.mapToSet { it.cid.action } == issue.actions.toSet()
    }

    override fun toWire(wireAdapter: WireAdapter): CartItemIssue {
        val updatedPrice = updatedWholesalePriceAmountMinor?.let { wholesalePriceMinor ->
            moneyOf(wholesalePriceMinor, updatedWholesalePriceCurrency!!)
        }
        val updatedTesterPrice = updatedTesterPriceAmountMinor?.let { testerPriceMinor ->
            moneyOf(testerPriceMinor, cartItem.brand.shopCurrency)
        }

        val shouldIncludeUpdatedCartInformation = (
            updatedPrice
                ?: updatedHasTester
                ?: updatedTesterPrice
            ) != null

        val updatedCartInformation = if (shouldIncludeUpdatedCartInformation) {
            CartItemIssue.UpdatedCartItemInformation(
                price = updatedPrice,
                hasTester = updatedHasTester,
                testerPrice = updatedTesterPrice,
            )
        } else {
            null
        }

        return CartItemIssue(
            reason = reason,
            actions = actions.map { it.cid.action },
            message = message,
            suggestedQuantity = suggestedQuantity,
            updatedCartInformation = updatedCartInformation,
            cartItemToken = cartItem.productCollection?.prepackTokenOrNull()?.id ?: cartItem.token.id,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            staleEntityVersion: Long,
            staleEntityToken: Token<*>,
            dbCartItem: DbCartItem,
            issue: CartItemIssue,
            now: DateTime,
        ): DbCartItemIssue {
            require(staleEntityToken.type() in VALID_STALE_ENTITY_TOKEN_TYPES)

            val dbCartItemIssue = createDbCartItemIssue(
                session = session,
                staleEntityVersion = staleEntityVersion,
                staleEntityToken = staleEntityToken,
                dbCartItem = dbCartItem,
                issue = issue,
                now = now,
            )

            dbCartItemIssue.createActions(
                session = session,
                cartItemToken = dbCartItemIssue.cid.cartItemToken,
                reason = dbCartItemIssue.cid.reason,
                actions = issue.actions,
            )

            session.save(dbCartItemIssue)

            return dbCartItemIssue
        }

        fun batchCreate(
            session: WriteSession,
            cartItemsForValidationByItemToken: Map<Token<CART_ITEM>, CartItemForValidation>,
            dbCartItems: List<DbCartItem>,
            issuesToCreate: Map<Token<CART_ITEM>, Set<CartItemIssue>>,
            now: DateTime,
        ): List<DbCartItemIssue> {
            val dbCartItemIssuesAndActionsPair = dbCartItems.flatMap { dbCartItem ->
                val cartItemForValidation = cartItemsForValidationByItemToken.getValue(dbCartItem.token)
                issuesToCreate.getValue(dbCartItem.token).map { issue ->
                    require(cartItemForValidation.staleEntityToken.type() in VALID_STALE_ENTITY_TOKEN_TYPES)

                    val dbCartItemIssue = createDbCartItemIssue(
                        session = session,
                        staleEntityVersion = cartItemForValidation.staleEntityVersion,
                        staleEntityToken = cartItemForValidation.staleEntityToken,
                        dbCartItem = dbCartItem,
                        issue = issue,
                        now = now,
                    )
                    session.save(dbCartItemIssue)
                    Pair(dbCartItemIssue, issue.actions)
                }
            }
            for ((dbCartItemIssue, actions) in dbCartItemIssuesAndActionsPair) {
                dbCartItemIssue.createActions(
                    session = session,
                    cartItemToken = dbCartItemIssue.cid.cartItemToken,
                    reason = dbCartItemIssue.cid.reason,
                    actions = actions,
                )

                session.save(dbCartItemIssue)
            }
            return dbCartItemIssuesAndActionsPair.map { it.first }
        }

        private fun createDbCartItemIssue(
            session: WriteSession,
            staleEntityVersion: Long,
            staleEntityToken: Token<*>,
            dbCartItem: DbCartItem,
            issue: CartItemIssue,
            now: DateTime,
        ): DbCartItemIssue {
            return DbCartItemIssue().apply {
                cartItem = dbCartItem
                cid = CartItemIssueId(
                    cartItemToken = dbCartItem.token,
                    reason = issue.reason!!,
                )
                cartToken = dbCartItem.cartToken
                message = issue.message!!
                state = IssueState.ACTION_PENDING
                updatedWholesalePriceAmountMinor = issue.updatedCartInformation?.price?.amountCents
                updatedWholesalePriceCurrency = issue.updatedCartInformation?.price?.currencyUnit()
                    ?: issue.updatedCartInformation?.testerPrice?.currencyUnit()
                updatedHasTester = issue.updatedCartInformation?.hasTester
                updatedTesterPriceAmountMinor = issue.updatedCartInformation?.testerPrice?.amountCents
                suggestedQuantity = issue.suggestedQuantity

                this.staleEntityVersion = staleEntityVersion
                this.staleEntityToken = staleEntityToken
                createdAt = now
            }
        }
    }
}
