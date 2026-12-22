package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toDateTime
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.UpsLeadTnMultiParcelEvent
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJob
import com.faire.shipments.jobs.ups.UpsLeadTnPersistShipmentFamilyJob
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToCreate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Persists the shipping-owned side of a UPS LeadTN family: the sibling shipments. These are Main shipping entities,
 * so this runs on the `@CrdbDefaultCustom` transactor. The UPS SFTP queue tables stay on MySQL and are written by
 * [UpsLeadTnSftpOutputService].
 */
@Singleton
internal class UpsLeadTnShipmentFamilyPersister @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbShipmentFactory: DbShipmentFactory,
    private val eventPublisher: EventPublisher,
    private val jobPublisher: JobPublisher,
) {
    /**
     * Creates any missing sibling shipments for one LeadTN family, publishes
     * [UpsLeadTnMultiParcelEvent] for new shipments so backend-orders can link them, and enqueues
     * [QueueUpsCustomSolutionInputShipmentsJob] for the MySQL CustomSolution queue writes. Idempotent
     * on re-delivery: [createMissingShipmentsForRemaining] skips tracking numbers that already have a
     * shipment.
     */
    fun persistShipmentFamily(job: UpsLeadTnPersistShipmentFamilyJob) {
        val fetchedAt = job.nowMillis.toDateTime()

        val queueEntries = transactor.callPrimary { session ->
            val resolved = job.resolved ?: return@callPrimary null
            val allFamilyTrackingNumbers =
                (listOf(job.leadTrackingNumberFromCsv) + job.childTrackingNumbers).distinct()
            val remainingTrackingNumbers = allFamilyTrackingNumbers.filter {
                it != resolved.inputTrackingNumber
            }
            val existingShipmentTokensByTrackingNumber = resolved.existingShipmentTokensByTrackingNumber
                .mapValues { (_, tokens) -> tokens.toSet() }

            val createdShipments = createMissingShipmentsForRemaining(
                session = session,
                remainingTrackingNumbers = remainingTrackingNumbers,
                existingShipmentTokensByTrackingNumber = existingShipmentTokensByTrackingNumber,
                inputShipment = resolved.inputShipment,
                fetchedAt = fetchedAt,
            )
            val createdShipmentEvents = createdShipments.map { it.second }

            logger.info(
                message = "LeadTN output family: created shipments",
                metadata = mapOf(
                    "newShipmentTokens" to createdShipmentEvents.map { it.token },
                ),
            )

            if (createdShipmentEvents.isNotEmpty()) {
                eventPublisher.publish(
                    UpsLeadTnMultiParcelEvent(
                        inputShipmentToken = resolved.inputShipment.token,
                        newShipmentEvents = createdShipmentEvents,
                    ),
                )
            }

            val shipmentTokensByTrackingNumber = buildShipmentTokensByTrackingNumber(
                existingShipmentTokensByTrackingNumber = existingShipmentTokensByTrackingNumber,
                createdShipments = createdShipments,
            )
            job.childTrackingNumbers.map { trackingCode ->
                QueueUpsCustomSolutionInputShipmentsJob.Entry(
                    trackingCode = trackingCode,
                    shipmentTokens = shipmentTokensByTrackingNumber[trackingCode].orEmpty().toList(),
                )
            }
        }

        if (queueEntries?.any { it.shipmentTokens.isNotEmpty() } == true) {
            jobPublisher.publish(
                QueueUpsCustomSolutionInputShipmentsJob(nowMillis = job.nowMillis, entries = queueEntries),
            )
        }
    }

    private fun createMissingShipmentsForRemaining(
        session: WriteSession,
        remainingTrackingNumbers: List<String>,
        existingShipmentTokensByTrackingNumber: Map<String, Set<Token<SHIPMENT>>>,
        inputShipment: UpsLeadTnPersistShipmentFamilyJob.InputShipment,
        fetchedAt: DateTime,
    ): List<Pair<String, ShipmentEvent>> {
        return remainingTrackingNumbers.mapNotNull { trackingNumber ->
            if (existingShipmentTokensByTrackingNumber[trackingNumber].orEmpty().isNotEmpty()) {
                return@mapNotNull null
            }
            if (LeadTnShipmentLookup.findForRedelivery(session, trackingNumber, fetchedAt).isNotEmpty()) {
                return@mapNotNull null
            }
            trackingNumber to createShipmentFromReference(session, trackingNumber, inputShipment.toReference())
        }
    }

    private fun buildShipmentTokensByTrackingNumber(
        existingShipmentTokensByTrackingNumber: Map<String, Set<Token<SHIPMENT>>>,
        createdShipments: List<Pair<String, ShipmentEvent>>,
    ): Map<String, Set<Token<SHIPMENT>>> {
        if (createdShipments.isEmpty()) return existingShipmentTokensByTrackingNumber

        val createdShipmentTokensByTrackingNumber = createdShipments.associate { (trackingNumber, shipmentEvent) ->
            trackingNumber to setOf(shipmentEvent.token)
        }
        return existingShipmentTokensByTrackingNumber.mapValues { (trackingNumber, existingTokens) ->
            existingTokens.ifEmpty {
                createdShipmentTokensByTrackingNumber[trackingNumber].orEmpty()
            }
        }
    }

    private fun createShipmentFromReference(
        session: WriteSession,
        trackingCode: String,
        reference: LeadTnShipmentReference,
    ): ShipmentEvent {
        val brandCurrency = reference.brandCurrency ?: CurrencyUnit.USD
        val retailerCurrency = reference.retailerCurrency ?: CurrencyUnit.USD
        val shipmentEvent = dbShipmentFactory.createShipments(
            session = session,
            request = CreateShipmentsRpcRequest(
                brandOwnerToken = reference.brandOwnerToken?.id,
                retailerCurrency = retailerCurrency.code,
                brandCurrency = brandCurrency.code,
                originAddressToken = reference.originAddressToken?.id,
                destinationAddressToken = reference.destinationAddressToken?.id,
                shipments = listOf(
                    ShipmentToCreate(
                        fulfillmentMethod = reference.fulfillmentMethod,
                        isShipWithFaire = reference.isShipWithFaire,
                        trackingCode = trackingCode,
                        provider = ShipmentCarrier.UPS.easyPostName,
                        faireCostInBrandCurrency = moneyOf(0L, brandCurrency),
                        faireCostInUsd = moneyOf(0L, CurrencyUnit.USD),
                    ),
                ),
            ),
        ).single()
        logger.info(
            message = "Created shipment for multi-parcel child tracking code",
            metadata = mapOf(
                "trackingCode" to trackingCode,
                "shipmentToken" to shipmentEvent.token,
                "referenceShipmentToken" to reference.token,
            ),
        )
        return shipmentEvent
    }
}

internal data class LeadTnShipmentReference(
    val token: Token<SHIPMENT>,
    val isShipWithFaire: Boolean,
    val fulfillmentMethod: Shipment.FulfillmentMethod,
    val brandCurrency: CurrencyUnit?,
    val retailerCurrency: CurrencyUnit?,
    val brandOwnerToken: Token<BRAND>?,
    val originAddressToken: Token<ADDRESS>?,
    val destinationAddressToken: Token<ADDRESS>?,
)

private fun UpsLeadTnPersistShipmentFamilyJob.InputShipment.toReference(): LeadTnShipmentReference {
    return LeadTnShipmentReference(
        token = token,
        isShipWithFaire = isShipWithFaire,
        fulfillmentMethod = Shipment.FulfillmentMethod.valueOf(fulfillmentMethodName),
        brandCurrency = brandCurrencyCode?.takeIf { it.isNotBlank() }?.let { CurrencyUnit.of(it) },
        retailerCurrency = retailerCurrencyCode?.takeIf { it.isNotBlank() }?.let { CurrencyUnit.of(it) },
        brandOwnerToken = brandOwnerToken,
        originAddressToken = originAddressToken,
        destinationAddressToken = destinationAddressToken,
    )
}
