package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.RETURNS)
@Entity
@Table(name = "next_order_return_eligibilities")
internal class DbNextOrderReturnEligibility : DbReplicatedEntity<NextOrderReturnEligibility> {

    @javax.persistence.Id
    override lateinit var id: Id<DbNextOrderReturnEligibility>
        protected set

    @Column
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var state: NextOrderReturnEligibility.State = NextOrderReturnEligibility.State.ACTIVE
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: NextOrderReturnEligibility) {
        this.retailerToken = event.retailerToken
        this.brandToken = event.brandToken
        this.state = event.state
    }

    override fun initialize(session: WriteSession, event: NextOrderReturnEligibility) {
        this.id = Id.generate()
    }
}
