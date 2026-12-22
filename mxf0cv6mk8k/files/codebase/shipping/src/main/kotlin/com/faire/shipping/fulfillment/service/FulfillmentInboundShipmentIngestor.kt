package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.mapNotNullValues
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentIngestor @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val fulfillmentInboundShipmentWriter: FulfillmentInboundShipmentWriter,
    private val fulfillmentInboundShipmentContainerWriter: FulfillmentInboundShipmentContainerWriter,
    private val fulfillmentInboundShipmentItemWriter: FulfillmentInboundShipmentItemWriter,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
) {
    fun fetchContainersAndCreateOrUpdate(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        inboundShipments: List<FulfillmentInboundShipmentResponse>,
    ) {
        val fetchResults = inboundShipments.map { inboundShipment ->
            fulfillmentVendorClient.fetchInboundShipmentContainers(
                brandToken = brandToken,
                inboundShipment = inboundShipment,
            )
        }
        for (fetchResult in fetchResults) {
            createOrUpdate(
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                inboundShipment = fetchResult.inboundShipment,
                vendorContainers = fetchResult.containers,
            )
        }
    }

    fun createOrUpdate(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        inboundShipment: FulfillmentInboundShipmentResponse,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): FulfillmentInboundShipmentCreateOrUpdateResult {
        val fulfillmentCenterToken = lookupFulfillmentCenterToken(
            fulfillmentVendor = fulfillmentVendor,
            inboundShipment = inboundShipment,
        )
        val matchedProductOptionByVendorInventoryId = lookupMatchedProductOptions(
            fulfillmentVendor = fulfillmentVendor,
            vendorContainers = vendorContainers,
        )
        return transactor.callPrimary { session ->
            val inboundShipmentWrite = fulfillmentInboundShipmentWriter.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                inboundShipment = inboundShipment,
                fulfillmentCenterToken = fulfillmentCenterToken,
                lastSyncedAt = clock.currentDateTime(),
            )
            if (inboundShipmentWrite.vendorFieldsWritten) {
                val containerTokensByExternalId = fulfillmentInboundShipmentContainerWriter.createOrUpdate(
                    session = session,
                    inboundShipmentToken = inboundShipmentWrite.inboundShipmentToken,
                    vendorContainers = vendorContainers,
                )
                fulfillmentInboundShipmentItemWriter.createOrUpdate(
                    session = session,
                    inboundShipmentToken = inboundShipmentWrite.inboundShipmentToken,
                    vendorContainers = vendorContainers,
                    containerTokensByExternalId = containerTokensByExternalId,
                    matchedProductOptionByVendorInventoryId = matchedProductOptionByVendorInventoryId,
                )
            }
            inboundShipmentWrite
        }
    }

    private fun lookupMatchedProductOptions(
        fulfillmentVendor: FulfillmentVendor,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): Map<String, MatchedProductOption> {
        val vendorInventoryIds = vendorContainers.asSequence()
            .flatMap { it.items }
            .mapToSet { it.vendorInventoryId }
        if (vendorInventoryIds.isEmpty()) {
            return mapOf()
        }

        val productVendorMatches = transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(
                session = session,
                vendorInventoryIds = vendorInventoryIds,
                fulfillmentVendor = fulfillmentVendor,
            )
        }
        return uniqueMatchedProductOptionByVendorInventoryId(productVendorMatches)
    }

    private fun uniqueMatchedProductOptionByVendorInventoryId(
        productVendorMatches: List<ProductVendorMatch>,
    ): Map<String, MatchedProductOption> = productVendorMatches.asSequence()
        .mapNotNull { match ->
            match.productOptionToken?.let { productOptionToken ->
                match.vendorInventoryId to MatchedProductOption(
                    productToken = match.productToken,
                    productOptionToken = productOptionToken,
                )
            }
        }
        .groupBy({ it.first }, { it.second })
        .mapNotNullValues { it.second.distinct().singleOrNull() }

    private fun lookupFulfillmentCenterToken(
        fulfillmentVendor: FulfillmentVendor,
        inboundShipment: FulfillmentInboundShipmentResponse,
    ): Token<FULFILLMENT_CENTER> {
        val vendorFulfillmentCenterId = inboundShipment.vendorFulfillmentCenter.externalId
        val dbFulfillmentCenter = transactor.callPrimaryReadOnly { session ->
            FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                externalFulfillmentCenterId = vendorFulfillmentCenterId,
            )
        }
        return dbFulfillmentCenter?.token
            ?: error(
                "No Faire fulfillment center for $fulfillmentVendor warehouse " +
                    "$vendorFulfillmentCenterId on inbound shipment ${inboundShipment.vendorId}",
            )
    }
}
