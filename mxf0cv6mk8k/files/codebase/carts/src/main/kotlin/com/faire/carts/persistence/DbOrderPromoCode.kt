package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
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
import javax.persistence.Table
import javax.persistence.Transient

@Embeddable
internal data class OrderPromoCodeId(
    @Column(name = "order_token", updatable = false, nullable = false)
    var orderToken: Token<ORDER>,

    @Column(updatable = false, nullable = false)
    var code: String,

    @Transient
    override val id: Id<DbOrderPromoCode> = Id.of(0),
) : CompositeId<DbOrderPromoCode>

@YawnEntity
@Entity
@Table(name = "order_promo_codes")
@Immutable
internal class DbOrderPromoCode : DbCompositeKeyEntity<OrderPromoCodeId, DbOrderPromoCode> {
    @EmbeddedId
    override lateinit var cid: OrderPromoCodeId

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    internal object Factory {
        fun create(
            session: WriteSession,
            orderToken: Token<ORDER>,
            code: String,
            retailerToken: Token<RETAILER>,
        ): DbOrderPromoCode {
            val dbOrderPromoCode = DbOrderPromoCode()
            dbOrderPromoCode.cid = OrderPromoCodeId(orderToken, code)
            dbOrderPromoCode.retailerToken = retailerToken
            session.save(dbOrderPromoCode)
            return dbOrderPromoCode
        }
    }
}
