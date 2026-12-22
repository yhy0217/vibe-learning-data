package com.faire.layout.persistence

import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_inventory_units")
internal class DbProductOptionInventoryUnit : DbReplicatedEntity<AvailableInventoryChangeEvent> {
    @Transient
    override val id: Id<DbProductOptionInventoryUnit> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var availableUnits: InventoryQuantity
        protected set

    @Column
    lateinit var sourceUpdatedAt: DateTime

    override fun sync(event: AvailableInventoryChangeEvent) {
        availableUnits = event.availableQuantity
        sourceUpdatedAt = event.updatedAt
        sourceVersion = event.version
        productToken = event.productToken
    }

    override fun initialize(session: WriteSession, event: AvailableInventoryChangeEvent) {
        productOptionToken = event.productOptionToken
    }
}
