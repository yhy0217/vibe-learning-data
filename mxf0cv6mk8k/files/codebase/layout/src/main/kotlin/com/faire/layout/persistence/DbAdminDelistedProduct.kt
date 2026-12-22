package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.AdminDelistedProductEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "admin_delisted_products")
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class DbAdminDelistedProduct :
    DbReplicatedEntity<AdminDelistedProductEvent>,
    DbTimestampedEntity() {

    @javax.persistence.Id
    override lateinit var id: Id<DbAdminDelistedProduct>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var delistedAt: DateTime
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column
    var relistedAt: DateTime? = null
        protected set

    override fun sync(event: AdminDelistedProductEvent) {
        relistedAt = event.relistedAt
    }

    override fun initialize(session: WriteSession, event: AdminDelistedProductEvent) {
        id = Id.generate()
        productToken = event.productToken
        delistedAt = event.delistedAt
    }
}
