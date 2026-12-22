package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shipments.DbShipmentTrackerAssociation
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.FEDEX
import com.faire.shipments.ShipmentTrackerAssociationQueries
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.backend_views.MigratingShipmentViewQueries
import com.faire.vendor.fedex.FedExTrackApiClient
import com.faire.vendor.fedex.FedExTrackDataService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class MultiParcelShipmentAssociatedShipmentLookupService @Inject internal constructor(
    private val fedExTrackApiClient: FedExTrackApiClient,
    private val fedExTrackDataService: FedExTrackDataService,
    private val dbShipmentTrackerAssociationFactory: DbShipmentTrackerAssociation.Factory,
    private val transactor: Transactor,
    private val clock: Clock,
) {

    fun findMultiParcelLookupShipments(shipmentTokens: List<Token<SHIPMENT>>): List<MultiParcelLookupShipment> {
        return transactor.callReplicaReadOnly { session ->
            MigratingShipmentViewQueries.findByTokens(session, shipmentTokens)
                .map { it.toMultiParcelLookupShipment() }
        }
    }

    /*
      For each of the input shipments, this method will look up the associated tracking codes and persist them in
      the `shipping_tracking_associations` table.

      @param shipments The shipments to process, as returned by [findMultiParcelLookupShipments].
      */
    fun lookupAndPersistAssociatedTrackingCodes(
        shipments: List<MultiParcelLookupShipment>,
    ) {
        logger.info("Processing multi-parcel shipments for shipmentTokens=${shipments.map { it.shipmentToken }}")

        for (shipment in shipments.filter { it.provider == FEDEX }) {
            fetchAssociatedTrackingCodes(shipment.shipmentToken) { shipment }
        }
    }

    /*
      Fetches the associated tracking codes for a given shipment token.
      Note: It will persist tracking codes if they haven't already been fetched.

      @param shipmentToken The token representing the shipment for which to fetch associated tracking codes.
      @return A list of associated tracking codes for the specified shipment. Does not include the tracking
      code of the shipment itself.
      */
    fun getAssociatedTrackingCodes(
        shipmentToken: Token<SHIPMENT>,
    ): List<String> {
        return fetchAssociatedTrackingCodes(shipmentToken) {
            transactor.callReplicaReadOnly { session ->
                MigratingShipmentViewQueries.findByToken(session, shipmentToken).toMultiParcelLookupShipment()
            }
        }
    }

    private fun fetchAssociatedTrackingCodes(
        shipmentToken: Token<SHIPMENT>,
        loadShipment: () -> MultiParcelLookupShipment,
    ): List<String> {
        logger.info("Getting associated tracking codes for shipmentToken=$shipmentToken")
        try {
            val shipmentData = loadShipment()

            val carrierEasyPostName = shipmentData.provider?.easyPostName
                ?: throw IllegalArgumentException(
                    "No provider for shipment: $shipmentToken found! Cannot persist tracking codes.",
                )

            val trackingCode = shipmentData.trackingCode
            if (shipmentData.provider != FEDEX || trackingCode == null) return listOf()

            // Check if we already have associated codes in database
            val associatedCodes = transactor.callPrimaryReadOnly { session ->
                val masterTrackingCode = ShipmentTrackerAssociationQueries.findMasterByChildAndCarrier(
                    session,
                    trackingCode,
                    carrierEasyPostName,
                    clock.currentDateTime().minusMonths(3),
                )?.masterTrackingCode ?: return@callPrimaryReadOnly listOf()

                ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(
                    session,
                    masterTrackingCode,
                    carrierEasyPostName,
                    clock.currentDateTime().minusMonths(3),
                ).map { it.childTrackingCode }
            }
            if (associatedCodes.isNotEmpty()) {
                return associatedCodes
            }

            // Synchronously call FedEx API to get associated tracking codes
            val masterTrackingCode = fedExTrackDataService.getMasterTrackingNumber(trackingCode)
                ?: return listOf()

            val associatedTrackingCodes = getAssociatedTrackingCodesFromMaster(masterTrackingCode)

            if (associatedTrackingCodes.isNotEmpty()) {
                logger.info(
                    "Found ${associatedTrackingCodes.size} associated tracking codes for master=$masterTrackingCode",
                    metadata = mapOf(
                        "associatedTrackingCodes" to associatedTrackingCodes,
                        "shipmentToken" to shipmentToken,
                    ),
                )
                persistAssociatedCodes(carrierEasyPostName, masterTrackingCode, associatedTrackingCodes)
            }

            return associatedTrackingCodes
        } catch (e: Exception) {
            logger.warn(
                "Could not fetch associated tracking codes for shipmentToken: $shipmentToken.",
                metadata = mapOf("error" to "$e"),
            )
        }
        return listOf()
    }

    /* Fetch associated tracking codes from FedEx API using the master tracking code.
     * Throws If API call fails.
     */
    private fun getAssociatedTrackingCodesFromMaster(masterTrackingCode: String): List<String> {
        val response = fedExTrackApiClient.getAssociatedShipments(masterTrackingCode)
        return response.output?.completeTrackResults?.flatMap { trackResult ->
            trackResult.trackResults.mapNotNull { it.trackingNumberInfo?.trackingNumber }
        }?.filter { it != masterTrackingCode }
            ?: listOf()
    }

    private fun persistAssociatedCodes(
        carrierName: String,
        masterTrackingCode: String,
        associatedTrackingCodes: List<String>,
    ) {
        logger.info("Persisting associated codes: master=$masterTrackingCode, associated=$associatedTrackingCodes")
        transactor.callPrimary { session ->
            for (childCode in associatedTrackingCodes) {
                dbShipmentTrackerAssociationFactory.create(
                    session = session,
                    carrier = carrierName,
                    childTrackingCode = childCode,
                    masterTrackingCode = masterTrackingCode,
                )
            }
        }
    }
}

data class MultiParcelLookupShipment(
    val shipmentToken: Token<SHIPMENT>,
    val provider: ShipmentCarrier?,
    val trackingCode: String?,
)

private fun DbShippingShipmentView.toMultiParcelLookupShipment(): MultiParcelLookupShipment {
    return MultiParcelLookupShipment(
        shipmentToken = token,
        provider = provider,
        trackingCode = trackingCode,
    )
}
