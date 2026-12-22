package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@Embeddable
internal data class CartItemIssueActionId(
    var cartItemIssuePk: CartItemIssueId,

    @Column(name = "action")
    @Enumerated(EnumType.STRING)
    var action: CartItemIssue.Action,

    @Transient
    override val id: Id<DbCartItemIssueAction> = Id.of(0),
) : CompositeId<DbCartItemIssueAction>

@YawnEntity
@Entity
@Immutable
@Table(name = "cart_item_issue_actions")
internal class DbCartItemIssueAction : DbCompositeKeyEntity<CartItemIssueActionId, DbCartItemIssueAction> {

    @EmbeddedId
    override lateinit var cid: CartItemIssueActionId
        protected set

    internal object Factory {
        fun create(
            session: WriteSession,
            cartItemToken: Token<CART_ITEM>,
            reason: CartItemIssue.Reason,
            action: CartItemIssue.Action,
        ): DbCartItemIssueAction {
            val dbCartItemIssueAction = DbCartItemIssueAction().apply {
                cid = CartItemIssueActionId(
                    cartItemIssuePk = CartItemIssueId(
                        cartItemToken = cartItemToken,
                        reason = reason,
                    ),
                    action = action,
                )
            }
            session.save(dbCartItemIssueAction)

            return dbCartItemIssueAction
        }
    }
}
