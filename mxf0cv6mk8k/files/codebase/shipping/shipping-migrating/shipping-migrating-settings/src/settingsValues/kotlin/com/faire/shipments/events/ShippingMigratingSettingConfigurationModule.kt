package com.faire.shipments.events

import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_SHADOW_LOGGING_ENABLED

private val SHADOW_MODE_ENTITIES = listOf<String>()

private val ENFORCE_MODE_ENTITIES = listOf(
    "DbEasyPostEndShipper",
    "DbEasyPostShipment",
    "DbFulfillmentCenter",
    "DbFulfillmentCredentials",
    "DbFulfillmentInboundShipment",
    "DbFulfillmentInboundShipmentContainer",
    "DbFulfillmentInboundShipmentItem",
    "DbFulfillmentInboundShipmentStatusChange",
    "DbFulfillmentProductVendorMatches",
    "DbFulfillmentRequest",
    "DbFulfillmentRequestItem",
    "DbFulfillmentShipment",
    "DbFulfillmentShipmentItem",
    "DbFulfillmentSyncSettings",
    "DbScheduledPickup",
    "DbScheduledPickupShipment",
    "DbShipWithFaireMarginDiscount",
    "DbShipment",
    "DbShipmentDocument",
    "DbShipmentDocumentBatch",
    "DbShipmentDocumentUpload",
    "DbShipmentInsurance",
    "DbShipmentInsurancePurchaseAttempt",
    "DbShipmentIssue",
    "DbShipmentPhysicalMeasurements",
    "DbShipmentTracker",
    "DbShipmentTrackingValidity",
    "DbUpsDapCarrierAccountBlackListAddress",
)

internal object ShippingMigratingSettingConfigurationModule : SettingConfigurationModule(ShippingMigratingSetting) {
    override fun configureValues() {
        setting(SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES) {
            staging { singleValue { SHADOW_MODE_ENTITIES } }
            production { singleValue { SHADOW_MODE_ENTITIES } }
        }

        setting(SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES) {
            staging { singleValue { ENFORCE_MODE_ENTITIES } }
            production { singleValue { ENFORCE_MODE_ENTITIES } }
        }

        setting(SHIPPING_WRITE_ENFORCEMENT_SHADOW_LOGGING_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }
    }
}
