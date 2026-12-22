package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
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
internal data class OrderMinimumOverrideId(
    @Column(name = "retailer_token", updatable = false, nullable = false)
    var retailerToken: Token<RETAILER>,

    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Transient
    override val id: Id<DbOrderMinimumOverride> = Id.of(0),
) : CompositeId<DbOrderMinimumOverride>

@YawnEntity
@Entity
@Immutable
@Table(name = "order_minimum_overrides")
internal class DbOrderMinimumOverride :
    DbEntity,
    DbCompositeKeyEntity<OrderMinimumOverrideId, DbOrderMinimumOverride> {
    @EmbeddedId
    override lateinit var cid: OrderMinimumOverrideId
        protected set

    internal object Factory {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            retailerToken: Token<RETAILER>,
        ): DbOrderMinimumOverride {
            val dbOrderMinimumOverride = DbOrderMinimumOverride()
            dbOrderMinimumOverride.cid = OrderMinimumOverrideId(retailerToken, brandToken)
            session.save(dbOrderMinimumOverride)
            return dbOrderMinimumOverride
        }
    }
}
