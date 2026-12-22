package com.faire.carts.persistence

import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_inventory_units")
@IdClass(DbProductOptionInventoryUnit.PrimaryKey::class)
internal class DbProductOptionInventoryUnit : DbReplicatedEntity<AvailableInventoryChangeEvent> {
    @Transient
    override val id: Id<DbProductOptionInventoryUnit> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductOptionInventoryUnit> {
        @Column(name = "product_option_token")
        lateinit var productOptionToken: Token<PRODUCT_OPTION>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @RecomputeCartItemIssuesOnUpdate
    @Column
    lateinit var availableUnits: InventoryQuantity
        protected set

    override fun sync(event: AvailableInventoryChangeEvent) {
        productToken = event.productToken
        productOptionToken = event.productOptionToken
        availableUnits = event.availableQuantity
    }

    override fun initialize(session: WriteSession, event: AvailableInventoryChangeEvent) = Unit
}
