package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.pos.DbRetailerPosProductOptionInventory.RetailerPosProductOptionInventoryId
import com.faire.shop_integration.RetailerPosProductOptionInventoryEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "retailer_pos_product_option_inventory")
internal class DbRetailerPosProductOptionInventory :
    DbReplicatedEntity<RetailerPosProductOptionInventoryEvent>,
    DbTimestampedEntity(),
    DbCompositeKeyEntity<RetailerPosProductOptionInventoryId, DbRetailerPosProductOptionInventory> {
    @Embeddable
    data class RetailerPosProductOptionInventoryId(
        @Column(nullable = false, updatable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false, updatable = false)
        var productToken: Token<PRODUCT>,

        @Column(nullable = false, updatable = false)
        var productOptionToken: Token<PRODUCT_OPTION>,
    ) : CompositeId<DbRetailerPosProductOptionInventory> {
        override val id: Id<DbRetailerPosProductOptionInventory>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerPosProductOptionInventoryId
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    /**
     * The inventory count for the product option in the retailer's POS.
     * Null if the option match exists but we do not have reported inventory for the option,
     * or if the option had a match that is no longer linked.
     */
    @Column
    var inventoryCount: Long? = null
        protected set

    override fun sync(event: RetailerPosProductOptionInventoryEvent) {
        inventoryCount = event.inventoryCount
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerPosProductOptionInventoryEvent) {
        cid = RetailerPosProductOptionInventoryId(event.retailerToken, event.productToken, event.productOptionToken)
        inventoryCount = event.inventoryCount
        sourceVersion = event.version
    }
}
