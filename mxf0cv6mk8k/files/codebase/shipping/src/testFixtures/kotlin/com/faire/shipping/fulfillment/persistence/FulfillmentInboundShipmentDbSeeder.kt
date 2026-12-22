package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.LocalDate

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory,
) {
    fun seed(
        brandToken: Token<BRAND> = Token.generate(),
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        status: Status = Status.AWAITING,
        packageType: PackageType = PackageType.BOX,
        packagingStrategy: PackagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
        createdVia: CreatedVia = CreatedVia.VENDOR_PORTAL,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>? = null,
        externalId: String? = null,
        expectedArrivalDate: LocalDate? = null,
        purchaseOrderNumber: String? = null,
        dangerousGoodsConfirmedAt: DateTime? = null,
        deletedAt: DateTime? = null,
        lastSubmissionError: DbFulfillmentInboundShipment.SubmissionError? = null,
        lastSubmissionErrorAt: DateTime? = null,
        arrivedAt: DateTime? = null,
        completedAt: DateTime? = null,
        cancelledAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> = transactor.callPrimary { session ->
        val dbInboundShipment = dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            status = status,
            packageType = packageType,
            packagingStrategy = packagingStrategy,
            createdVia = createdVia,
            fulfillmentCenterToken = fulfillmentCenterToken,
            vendorId = externalId,
            expectedArrivalDate = expectedArrivalDate,
            purchaseOrderNumber = purchaseOrderNumber,
            dangerousGoodsConfirmedAt = dangerousGoodsConfirmedAt,
            lastSubmissionError = lastSubmissionError,
            lastSubmissionErrorAt = lastSubmissionErrorAt,
        )
        if (listOfNotNull(arrivedAt, completedAt, cancelledAt).isNotEmpty()) {
            dbInboundShipment.setVendorFields(
                status = status,
                vendorStatus = status.name,
                packageType = packageType,
                packagingStrategy = packagingStrategy,
                expectedArrivalDate = expectedArrivalDate,
                purchaseOrderNumber = purchaseOrderNumber,
                boxLabelsUri = null,
                submittedAt = null,
                arrivedAt = arrivedAt,
                receivingStartedAt = null,
                completedAt = completedAt,
                cancelledAt = cancelledAt,
                vendorLastUpdatedAt = dbInboundShipment.createdAt,
                fulfillmentCenterToken = fulfillmentCenterToken,
            )
            session.update(dbInboundShipment)
        }
        if (deletedAt != null) {
            dbInboundShipment.markDeleted(deletedAt)
            session.update(dbInboundShipment)
        }
        dbInboundShipment.token
    }

    fun seedDraft(
        brandToken: Token<BRAND>,
        status: Status = Status.DRAFT,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>? = null,
        dangerousGoodsConfirmedAt: DateTime? = null,
        deletedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> = seed(
        brandToken = brandToken,
        status = status,
        createdVia = CreatedVia.BRAND_PORTAL,
        fulfillmentCenterToken = fulfillmentCenterToken,
        dangerousGoodsConfirmedAt = dangerousGoodsConfirmedAt,
        deletedAt = deletedAt,
    )
}
