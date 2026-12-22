package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "shipment_document_uploads")
@Table(name = "shipment_document_uploads")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentDocumentUpload :
    DbTimestampedEntity,
    DbShippingMigratingReplicatedEntity<ShipmentDocumentUploadEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        shipment: DbShippingShipment?,
        shipmentDocument: DbShipmentDocument,
        vendorBatchId: String?,
        vendorDocumentId: String?,
        wasSuccessful: Boolean,
        errorMessage: String?,
    ) : super() {
        this.id = Id.generate()
        this.shipment = shipment
        this.shipmentDocument = shipmentDocument
        this.vendorBatchId = vendorBatchId
        this.vendorDocumentId = vendorDocumentId
        this.wasSuccessful = wasSuccessful
        this.errorMessage = errorMessage
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentDocumentUpload>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentDocumentUploadEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentDocumentUploadEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var shipment: DbShippingShipment? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipmentDocument: DbShipmentDocument
        protected set

    @Column
    var vendorBatchId: String? = null
        protected set

    @Column
    var vendorDocumentId: String? = null
        protected set

    @Column
    var wasSuccessful: Boolean = false
        protected set

    @Column
    var errorMessage: String? = null
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbShipment: DbShippingShipment?,
            dbShipmentDocument: DbShipmentDocument,
            vendorBatchId: String? = null,
            vendorDocumentId: String? = null,
            wasSuccessful: Boolean = true,
            errorMessage: String? = null,
        ): DbShipmentDocumentUpload {
            return session.save(
                DbShipmentDocumentUpload(
                    shipment = dbShipment,
                    shipmentDocument = dbShipmentDocument,
                    vendorBatchId = vendorBatchId,
                    vendorDocumentId = vendorDocumentId,
                    wasSuccessful = wasSuccessful,
                    errorMessage = errorMessage,
                ),
            )
        }
    }
}
