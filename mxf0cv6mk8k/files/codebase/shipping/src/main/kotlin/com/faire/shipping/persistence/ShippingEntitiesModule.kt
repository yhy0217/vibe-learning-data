package com.faire.shipping.persistence

import com.faire.common.TokenType
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_STATUS_CHANGE
import com.faire.core.event.PublishableEntityBackfillModule
import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.DbPickupSupportedPostalCode
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.DbShipmentDocumentUpload
import com.faire.shipments.DbShipmentInsurance
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.DbShipmentPhysicalMeasurements
import com.faire.shipments.DbShipmentTrackingValidity
import com.faire.shipments.backend_views.DbShippingBrandMilestoneView
import com.faire.shipments.backend_views.DbShippingBrandShippingCarrierView
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.easypost.DbEasyPostEndShipper
import kotlin.reflect.KClass

object ShippingEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbShippingShipmentView::class,
        DbShippingBrandMilestoneView::class,
        DbShippingBrandShippingCarrierView::class,
        DbEasyPostShipment::class,
        DbShipmentDocument::class,
        DbShipmentDocumentBatch::class,
        DbShipmentDocumentUpload::class,
        DbShipmentInsurance::class,
        DbShipmentInsurancePurchaseAttempt::class,
        DbShipmentIssue::class,
        DbShipmentPhysicalMeasurements::class,
        DbShipmentTracker::class,
        DbShipmentTrackingValidity::class,
        DbShippingPhysicalMeasurements::class,
        DbShippingShipment::class,
        DbBrandShippingAddressUpsDapCarrierAccount::class,
        DbScheduledPickup::class,
        DbScheduledPickupShipment::class,
        DbPickupSupportedPostalCode::class,
        DbEasyPostEndShipper::class,
        DbShipWithFaireMarginDiscount::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.SHIPMENT_ISSUE to DbShipmentIssue::class,
        TokenType.SHIPMENT_TRACKING_VALIDATION to DbShipmentTrackingValidity::class,
        TokenType.SHIPMENT_DOCUMENT to DbShipmentDocument::class,
        TokenType.SHIPMENT_DOCUMENT_BATCH to DbShipmentDocumentBatch::class,
        TokenType.SCHEDULED_PICKUP to DbScheduledPickup::class,
        TokenType.PICKUP_SUPPORTED_POSTAL_CODE to DbPickupSupportedPostalCode::class,
        FULFILLMENT_CENTER to DbFulfillmentCenter::class,
        FULFILLMENT_INBOUND_SHIPMENT to DbFulfillmentInboundShipment::class,
        FULFILLMENT_INBOUND_SHIPMENT_CONTAINER to DbFulfillmentInboundShipmentContainer::class,
        FULFILLMENT_INBOUND_SHIPMENT_ITEM to DbFulfillmentInboundShipmentItem::class,
        FULFILLMENT_INBOUND_SHIPMENT_STATUS_CHANGE to DbFulfillmentInboundShipmentStatusChange::class,
    )

    override fun configureOther() {
        install(PublishableEntityModule<DbShipmentTracker>())
        install(PublishableEntityBackfillModule)
    }
}
