package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentValidationIssue.Code
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private const val SHIPBOB_ARRIVAL_HOUR_UTC = 12

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentSubmitValidator {
    fun validateRequest(requestedDraft: FulfillmentInboundShipmentDraft, now: DateTime) {
        if (requestedDraft.containers.isEmpty()) {
            throw ApiException.badRequest("Inbound shipment has no containers")
        }
        val emptyContainerIndex = requestedDraft.containers.indexOfFirst { it.items.isEmpty() }
        if (emptyContainerIndex >= 0) {
            throw ApiException.badRequest("Container ${emptyContainerIndex + 1} has no items")
        }
        if (requestedDraft.packageType == PackageType.FLOOR_LOADED_CONTAINER && requestedDraft.containers.size > 1) {
            throw ApiException.badRequest("Floor-loaded shipments must have exactly one container")
        }
        if (requestedDraft.packagingStrategy == PackagingStrategy.ONE_SKU_PER_CONTAINER) {
            val mixedContainerIndex = requestedDraft.containers.indexOfFirst { it.items.size > 1 }
            if (mixedContainerIndex >= 0) {
                throw ApiException.badRequest(
                    "Container ${mixedContainerIndex + 1} has more than one product option in a one SKU per container shipment",
                )
            }
        }
        val expectedArrivalDate = requestedDraft.expectedArrivalDate
            ?: throw ApiException.badRequest("Expected arrival date is required")
        val arrivalAtShipbobHour = expectedArrivalDate.toDateTimeAtStartOfDay(DateTimeZone.UTC)
            .plusHours(SHIPBOB_ARRIVAL_HOUR_UTC)
        if (!arrivalAtShipbobHour.isAfter(now)) {
            throw ApiException.badRequest("Expected arrival date $expectedArrivalDate must be in the future at noon UTC")
        }
        if (!requestedDraft.dangerousGoodsConfirmed) {
            throw ApiException.badRequest("Dangerous goods must be confirmed")
        }
        validateUniqueTrackingNumbers(requestedDraft)
    }

    private fun validateUniqueTrackingNumbers(requestedDraft: FulfillmentInboundShipmentDraft) {
        val seenTrackingNumbers = mutableSetOf<String>()
        requestedDraft.containers.forEachIndexed { containerIndex, requestedContainer ->
            val trackingNumber = requestedContainer.trackingNumber?.trimToNull() ?: return@forEachIndexed
            if (!seenTrackingNumbers.add(trackingNumber.lowercase())) {
                throw ApiException.badRequest("Container ${containerIndex + 1} repeats tracking number $trackingNumber")
            }
        }
    }

    fun validateOwnership(
        requestedDraft: FulfillmentInboundShipmentDraft,
        brandToken: Token<BRAND>,
        owningBrandsResponses: List<InternalGetOwningBrandsResponse>,
    ) {
        val ownedProductOptionTokenIds = owningBrandsResponses.asSequence()
            .flatMap { it.owningBrandOptions }
            .filter { it.brandToken == brandToken.id }
            .mapNotNullToSet { it.optionToken }
        val ownedProductTokenIds = owningBrandsResponses.asSequence()
            .flatMap { it.owningBrandProducts }
            .filter { it.brandToken == brandToken.id }
            .mapNotNullToSet { it.productToken }
        requestedDraft.containers.asSequence().flatMap { it.items }.forEach { requestedItem ->
            if (requestedItem.productOptionToken.id !in ownedProductOptionTokenIds) {
                throw ApiException.badRequest(
                    "Product option ${requestedItem.productOptionToken.id} is not owned by this brand",
                )
            }
            if (requestedItem.productToken.id !in ownedProductTokenIds) {
                throw ApiException.badRequest("Product ${requestedItem.productToken.id} is not owned by this brand")
            }
        }
    }

    fun findBarcodedProductOptionTokens(
        fulfillmentPreferencesByOptionToken: Map<String, FulfillmentPreferences>,
    ): Set<Token<PRODUCT_OPTION>> =
        fulfillmentPreferencesByOptionToken.entries.mapNotNullToSet { (productOptionToken, fulfillmentPreferences) ->
            productOptionToken.toToken<PRODUCT_OPTION>().takeIf { hasBarcode(fulfillmentPreferences) }
        }

    fun findIssues(
        requestedDraft: FulfillmentInboundShipmentDraft,
        savedContainerTokens: List<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
        barcodedProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
        shipbobMatchedProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<FulfillmentInboundShipmentValidationIssue> =
        requestedDraft.containers.flatMapIndexed { containerIndex, requestedContainer ->
            requestedContainer.items.mapNotNull { requestedItem ->
                val code = when (requestedItem.productOptionToken) {
                    !in barcodedProductOptionTokens -> Code.MISSING_BARCODE
                    !in shipbobMatchedProductOptionTokens -> Code.PRODUCT_NOT_SYNCED
                    else -> return@mapNotNull null
                }
                FulfillmentInboundShipmentValidationIssue(
                    code = code,
                    containerToken = savedContainerTokens[containerIndex],
                    productOptionToken = requestedItem.productOptionToken,
                )
            }
        }
}

private fun hasBarcode(fulfillmentPreferences: FulfillmentPreferences): Boolean =
    fulfillmentPreferences.fulfillmentBarcodes.any { it.isNotBlank() }
