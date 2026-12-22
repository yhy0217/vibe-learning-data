package com.faire.shipping.backend_views

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `inventory_locations` table, used by shipping's MySQL-backed tests.
 *
 * Declares the same columns as [com.faire.shipping.persistence.entities.DbShippingInventoryLocation]. It exists separately
 * because the MySQL table carries an `id` column and has no `source_version` column, so the CockroachDB entity cannot
 * be mapped against it. Only one writable entity per table may be bound in a given application, so
 * `TestShippingPersistenceModule` binds this twin for MySQL tests and the CRDB entity for CRDB tests. Rows are written
 * by consuming [InventoryLocationEvent] ([ShippingInventoryLocationMysqlTestReplicationEventConsumer]) rather than
 * inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_inventory_locations")
@Table(name = "inventory_locations")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingInventoryLocation internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<INVENTORY_LOCATION>,
    DbReplicatedEntity<InventoryLocationEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbTestShippingInventoryLocation>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<INVENTORY_LOCATION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = true, length = 100)
    @Enumerated(EnumType.STRING)
    var managedBy: InventoryLocationManagedBy? = null
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: InventoryLocationEvent) {
        token = event.token
        brandToken = event.brandToken
        managedBy = event.managedBy
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: InventoryLocationEvent) {
        id = Id.generate()
    }
}
