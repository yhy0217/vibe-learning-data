package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class CartItemTaxDetailId(
    @Column(name = "cart_item_token", updatable = false, nullable = false)
    var cartItemToken: Token<CART_ITEM>,

    @Column(name = "tax_detail_token", updatable = false, nullable = false)
    var taxDetailToken: Token<TAX_DETAIL>,

    @Transient
    override val id: Id<DbCartItemTaxDetail> = Id.of(0),
) : CompositeId<DbCartItemTaxDetail>

@YawnEntity
@Entity
@Table(name = "cart_item_tax_details")
@Immutable
internal class DbCartItemTaxDetail : DbCompositeKeyEntity<CartItemTaxDetailId, DbCartItemTaxDetail> {
    @EmbeddedId
    override lateinit var cid: CartItemTaxDetailId
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var taxDetail: DbTaxDetail

    @Column
    @Version
    var version: Long = 0
        protected set

    companion object {
        fun create(
            session: WriteSession,
            cartItemToken: Token<CART_ITEM>,
            taxDetailToken: Token<TAX_DETAIL>,
        ): DbCartItemTaxDetail {
            val dbCartItemTaxDetail = DbCartItemTaxDetail()
            dbCartItemTaxDetail.cid = CartItemTaxDetailId(cartItemToken, taxDetailToken)
            session.save(dbCartItemTaxDetail)

            return dbCartItemTaxDetail
        }
    }
}
