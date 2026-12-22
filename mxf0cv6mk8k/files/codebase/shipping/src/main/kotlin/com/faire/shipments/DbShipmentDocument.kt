package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "shipment_documents")
@Table(name = "shipment_documents")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentDocument :
    DbTimestampedEntity,
    DbExposedEntity<SHIPMENT_DOCUMENT>,
    Wireable<ShipmentDocument>,
    DbShippingMigratingReplicatedEntity<ShipmentDocumentEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        shipmentDocumentBatch: DbShipmentDocumentBatch,
        type: ShipmentDocument.Type,
        fileName: String,
        filePath: String,
        fileExtension: ShipmentDocument.Extension,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.shipmentDocumentBatch = shipmentDocumentBatch
        this.type = type
        this.fileName = fileName
        this.filePath = filePath
        this.fileExtension = fileExtension
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentDocument>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentDocumentEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentDocumentEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SHIPMENT_DOCUMENT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipmentDocumentBatch: DbShipmentDocumentBatch
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var type: ShipmentDocument.Type? = null

    @Column
    var fileName: String? = null

    @Column
    var filePath: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var fileExtension: ShipmentDocument.Extension? = null

    @Column
    var isDeleted: Boolean = false

    override fun toWire(wireAdapter: WireAdapter): ShipmentDocument {
        return ShipmentDocument(
            token = token.id,
            shipmentDocumentBatchToken = shipmentDocumentBatch.token.id,
            type = type,
            fileName = fileName,
            filePath = filePath,
            fileExtension = fileExtension,
            isDeleted = isDeleted,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbShipmentDocumentBatch: DbShipmentDocumentBatch,
            type: ShipmentDocument.Type,
            fileName: String,
            filePath: String,
            fileExtension: ShipmentDocument.Extension,
        ): DbShipmentDocument {
            return session.save(
                DbShipmentDocument(
                    shipmentDocumentBatch = dbShipmentDocumentBatch,
                    type = type,
                    fileName = fileName,
                    filePath = filePath,
                    fileExtension = fileExtension,
                ),
            )
        }
    }
}
