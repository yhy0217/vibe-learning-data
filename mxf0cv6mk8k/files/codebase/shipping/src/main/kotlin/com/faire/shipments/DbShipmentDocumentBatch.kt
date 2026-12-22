package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.ShipmentDocumentBatch
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "shipment_document_batches")
@Table(name = "shipment_document_batches")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentDocumentBatch :
    DbTimestampedEntity,
    DbExposedEntity<SHIPMENT_DOCUMENT_BATCH>,
    Wireable<ShipmentDocumentBatch>,
    DbShippingMigratingReplicatedEntity<ShipmentDocumentBatchEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(brandOrderToken: Token<BRAND_ORDER>) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandOrderToken = brandOrderToken
    }

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentDocumentBatchEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentDocumentBatchEvent): Unit =
        error("Replication not implemented for ${{this::class.simpleName}}")

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentDocumentBatch>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SHIPMENT_DOCUMENT_BATCH>
        protected set

    @Column(nullable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>
        protected set

    // Set when shipments are canceled for a brand order
    @Column
    var canceledAt: DateTime? = null

    override fun toWire(wireAdapter: WireAdapter): ShipmentDocumentBatch {
        return ShipmentDocumentBatch(
            token = token.id,
            brandOrderToken = brandOrderToken.id,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, brandOrderToken: Token<BRAND_ORDER>): DbShipmentDocumentBatch {
            return session.save(DbShipmentDocumentBatch(brandOrderToken = brandOrderToken))
        }
    }
}
