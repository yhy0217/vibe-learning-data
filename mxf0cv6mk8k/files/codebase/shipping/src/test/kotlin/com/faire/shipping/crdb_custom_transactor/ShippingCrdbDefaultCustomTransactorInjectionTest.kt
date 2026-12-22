package com.faire.shipping.crdb_custom_transactor

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.TransactorQualifierMismatchFinder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val CRDB_DEFAULT_CUSTOM_PACKAGES = setOf(
    "com.faire.fulfillment",
    "com.faire.shipments.documents",
    "com.faire.shipments.insurance",
    "com.faire.shipments.jobs.update_shipments",
    "com.faire.shipping.documents",
    "com.faire.shipping.fulfillment",
    "com.faire.shipping.rates",
    "com.faire.shipping.shipment_issues",
    "com.faire.shipping.shipment_refund",
    "com.faire.shipping.shipment_tracking",
    "com.faire.shipping.shipments",
    "com.faire.shipping.trackers",
    "com.faire.vendor.easypost.jobs",
    "com.faire.vendor.easypost.webhooks",
    "com.faire.vendor.sapient.jobs",
    "com.faire.vendor.shipbob",
)

/**
 * Classes listed one by one in `crdbDefaultCustomPaths` in `faire.detekt.yaml`, because the rest of their package still
 * injects other transactors. Keep this list in sync with those single-file entries.
 */
private val CRDB_DEFAULT_CUSTOM_CLASSES = listOf(
    "com.faire.shipments.cost_prediction.ShippingMigratingRatesAssistedShippingCostEstimator",
    "com.faire.shipments.event_consumers.ShipmentDutiesDetectedEventConsumer",
    "com.faire.shipments.event_consumers.ShipmentTrackerEventConsumer",
    "com.faire.shipments.factory.ShipmentEntityWriter",
    "com.faire.shipments.service.EasyPostShippingService",
    "com.faire.shipments.service.RealShippingRateAdjuster",
    "com.faire.shipments.service.ShipWithFaireRateBuyer",
    "com.faire.shipments.ship_with_faire.RealShipWithFaireVisualsSetter",
    "com.faire.shipments.shipment_tracking.RealShipmentTrackerWriter",
    "com.faire.shipments.ups_dap.RealUpsDapCarrierAccountService",
    "com.faire.shipping.authorization.ShippingOwnershipVerifier",
    "com.faire.shipping.backfills.ups_dap.UpsDapBlacklistFixBackfill",
    "com.faire.shipping.backfills.ups_dap.UpsDapBlacklistFixer",
    "com.faire.shipping.dtf_invoices.service.DtfInvoiceIngestionService",
    "com.faire.shipping.financial_events.ShipmentDetailsFactPublisher",
    "com.faire.shipping.pickups.actions.PickupShipmentOwnershipVerifier",
    "com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService",
    "com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient",
    "com.faire.vendor.sapient.shipment_tracking.SapientShipmentTrackingService",
    "com.faire.vendor.ups.UpsLeadTnShipmentFamilyPersister",
    "com.faire.vendor.ups.UpsShipmentDocumentApiClient",
)

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingCrdbDefaultCustomTransactorInjectionTest {
    @Test
    fun `packages moved off dual-database routing only inject the CRDB custom transactor`() {
        val mismatches = TransactorQualifierMismatchFinder.findInPackages(
            packageNames = CRDB_DEFAULT_CUSTOM_PACKAGES,
            requiredQualifier = CrdbDefaultCustom::class.java,
        )

        assertThat(mismatches).isEmpty()
    }

    @Test
    fun `classes moved off dual-database routing one by one only inject the CRDB custom transactor`() {
        val mismatches = TransactorQualifierMismatchFinder.findInClasses(
            classes = CRDB_DEFAULT_CUSTOM_CLASSES.map { Class.forName(it) },
            requiredQualifier = CrdbDefaultCustom::class.java,
        )

        assertThat(mismatches).isEmpty()
    }
}
