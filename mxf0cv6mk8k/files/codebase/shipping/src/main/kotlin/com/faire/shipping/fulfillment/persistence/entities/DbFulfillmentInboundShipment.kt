package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.FulfillmentInboundShipmentEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentInboundShippingDbMigrationConfiguration.BrandTokenedFulfillmentInboundMigratingEntity
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "fulfillment_inbound_shipments")
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
class DbFulfillmentInboundShipment :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_INBOUND_SHIPMENT>,
    DbShippingMigratingReplicatedEntity<FulfillmentInboundShipmentEvent>,
    BrandTokenedFulfillmentInboundMigratingEntity {

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_INBOUND_SHIPMENT>
        protected set

    @Transient
    override val id: Id<DbFulfillmentInboundShipment> = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentInboundShipmentEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentInboundShipmentEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false, updatable = false)
    override lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column
    var fulfillmentCenterToken: Token<FULFILLMENT_CENTER>? = null
        protected set

    @Column(name = "external_id")
    var vendorId: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: Status
        protected set

    @Column
    var vendorStatus: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var packageType: PackageType
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var packagingStrategy: PackagingStrategy
        protected set

    @Column
    var expectedArrivalDate: LocalDate? = null
        protected set

    @Column
    var purchaseOrderNumber: String? = null
        protected set

    @Column
    var originalInboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>? = null
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var createdVia: CreatedVia
        protected set

    @Column(length = 1024)
    @SerializeAsJson
    var lastSubmissionError: SubmissionError? = null
        protected set

    @Column
    var lastSubmissionErrorAt: DateTime? = null
        protected set

    @Column
    var submittedAt: DateTime? = null
        protected set

    @Column
    var dangerousGoodsConfirmedAt: DateTime? = null
        protected set

    @Column
    var arrivedAt: DateTime? = null
        protected set

    @Column
    var receivingStartedAt: DateTime? = null
        protected set

    @Column
    var completedAt: DateTime? = null
        protected set

    @Column
    var cancelledAt: DateTime? = null
        protected set

    @Column
    var boxLabelsUri: String? = null
        protected set

    @Column
    var externalSyncSetAt: DateTime? = null
        protected set

    @Column
    var notificationSentAt: DateTime? = null
        protected set

    @Column
    var lastSyncedAt: DateTime? = null
        protected set

    @Column
    var vendorLastUpdatedAt: DateTime? = null
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Version
    @Column
    var version: Long = 0L
        protected set

    fun setReceivingStatus(status: Status, vendorStatus: String) {
        this.status = status
        this.vendorStatus = vendorStatus
    }

    fun setVendorFields(
        status: Status,
        vendorStatus: String,
        packageType: PackageType,
        packagingStrategy: PackagingStrategy,
        expectedArrivalDate: LocalDate?,
        purchaseOrderNumber: String?,
        boxLabelsUri: String?,
        submittedAt: DateTime?,
        arrivedAt: DateTime?,
        receivingStartedAt: DateTime?,
        completedAt: DateTime?,
        cancelledAt: DateTime?,
        vendorLastUpdatedAt: DateTime,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>?,
    ) {
        setReceivingStatus(status, vendorStatus)
        this.packageType = packageType
        this.packagingStrategy = packagingStrategy
        this.expectedArrivalDate = expectedArrivalDate
        this.purchaseOrderNumber = purchaseOrderNumber
        this.boxLabelsUri = boxLabelsUri
        this.submittedAt = submittedAt
        this.arrivedAt = arrivedAt
        this.receivingStartedAt = receivingStartedAt
        this.completedAt = completedAt
        this.cancelledAt = cancelledAt
        this.vendorLastUpdatedAt = vendorLastUpdatedAt
        this.fulfillmentCenterToken = fulfillmentCenterToken
    }

    fun updateDraftFields(
        packageType: PackageType,
        packagingStrategy: PackagingStrategy,
        expectedArrivalDate: LocalDate?,
        purchaseOrderNumber: String?,
        dangerousGoodsConfirmedAt: DateTime?,
    ) {
        this.packageType = packageType
        this.packagingStrategy = packagingStrategy
        this.expectedArrivalDate = expectedArrivalDate
        this.purchaseOrderNumber = purchaseOrderNumber
        this.dangerousGoodsConfirmedAt = dangerousGoodsConfirmedAt
    }

    val isEditable: Boolean
        get() = status == Status.DRAFT || status == Status.FAILED

    val isTrackingUpdatable: Boolean
        get() = status in TRACKING_UPDATABLE_STATUSES

    fun reopenAsDraft() {
        status = Status.DRAFT
    }

    fun markSubmitted(submittedAt: DateTime) {
        status = Status.SUBMITTED
        this.submittedAt = submittedAt
        lastSubmissionError = null
        lastSubmissionErrorAt = null
    }

    fun markSentToVendor(vendorId: String, boxLabelsUri: String?) {
        this.vendorId = vendorId
        this.boxLabelsUri = boxLabelsUri
        status = Status.AWAITING
        lastSubmissionError = null
        lastSubmissionErrorAt = null
    }

    fun markCancelled(vendorStatus: String, cancelledAt: DateTime, vendorLastUpdatedAt: DateTime) {
        setReceivingStatus(Status.CANCELLED, vendorStatus)
        this.cancelledAt = cancelledAt
        this.vendorLastUpdatedAt = vendorLastUpdatedAt
    }

    fun markSubmissionFailed(submissionError: SubmissionError, failedAt: DateTime) {
        lastSubmissionError = submissionError
        lastSubmissionErrorAt = failedAt
        status = Status.FAILED
    }

    fun markLastSyncedAt(lastSyncedAt: DateTime) {
        this.lastSyncedAt = lastSyncedAt
    }

    fun markDeleted(now: DateTime) {
        deletedAt = now
    }

    data class SubmissionError(
        val issues: List<Issue> = listOf(),
    ) {
        data class Issue(
            val code: FulfillmentInboundShipmentRejectionCode? = null,
        )
    }

    internal constructor(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        status: Status,
        packageType: PackageType,
        packagingStrategy: PackagingStrategy,
        createdVia: CreatedVia,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>?,
        vendorId: String?,
        vendorStatus: String?,
        expectedArrivalDate: LocalDate?,
        purchaseOrderNumber: String?,
        originalInboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>?,
        boxLabelsUri: String?,
        dangerousGoodsConfirmedAt: DateTime?,
        lastSubmissionError: SubmissionError?,
        lastSubmissionErrorAt: DateTime?,
        createdAt: DateTime?,
    ) : super() {
        this.token = Token.generate()
        this.brandToken = brandToken
        this.fulfillmentVendor = fulfillmentVendor
        this.status = status
        this.packageType = packageType
        this.packagingStrategy = packagingStrategy
        this.createdVia = createdVia
        this.fulfillmentCenterToken = fulfillmentCenterToken
        this.vendorId = vendorId
        this.vendorStatus = vendorStatus
        this.expectedArrivalDate = expectedArrivalDate
        this.purchaseOrderNumber = purchaseOrderNumber
        this.originalInboundShipmentToken = originalInboundShipmentToken
        this.boxLabelsUri = boxLabelsUri
        this.dangerousGoodsConfirmedAt = dangerousGoodsConfirmedAt
        this.lastSubmissionError = lastSubmissionError
        this.lastSubmissionErrorAt = lastSubmissionErrorAt
        if (createdAt != null) {
            this.createdAt = createdAt
        }
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            fulfillmentVendor: FulfillmentVendor,
            status: Status,
            packageType: PackageType,
            packagingStrategy: PackagingStrategy,
            createdVia: CreatedVia,
            fulfillmentCenterToken: Token<FULFILLMENT_CENTER>? = null,
            vendorId: String? = null,
            vendorStatus: String? = null,
            expectedArrivalDate: LocalDate? = null,
            purchaseOrderNumber: String? = null,
            originalInboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>? = null,
            boxLabelsUri: String? = null,
            dangerousGoodsConfirmedAt: DateTime? = null,
            lastSubmissionError: SubmissionError? = null,
            lastSubmissionErrorAt: DateTime? = null,
            createdAt: DateTime? = null,
        ): DbFulfillmentInboundShipment {
            return session.save(
                DbFulfillmentInboundShipment(
                    brandToken = brandToken,
                    fulfillmentVendor = fulfillmentVendor,
                    status = status,
                    packageType = packageType,
                    packagingStrategy = packagingStrategy,
                    createdVia = createdVia,
                    fulfillmentCenterToken = fulfillmentCenterToken,
                    vendorId = vendorId,
                    vendorStatus = vendorStatus,
                    expectedArrivalDate = expectedArrivalDate,
                    purchaseOrderNumber = purchaseOrderNumber,
                    originalInboundShipmentToken = originalInboundShipmentToken,
                    boxLabelsUri = boxLabelsUri,
                    dangerousGoodsConfirmedAt = dangerousGoodsConfirmedAt,
                    lastSubmissionError = lastSubmissionError,
                    lastSubmissionErrorAt = lastSubmissionErrorAt,
                    createdAt = createdAt,
                ),
            )
        }
    }
}

private val TRACKING_UPDATABLE_STATUSES = setOf(
    Status.AWAITING,
    Status.ARRIVED,
    Status.RECEIVING,
    Status.COMPLETED_WITH_DISCREPANCIES,
    Status.COMPLETED_WITHOUT_DISCREPANCIES,
)
