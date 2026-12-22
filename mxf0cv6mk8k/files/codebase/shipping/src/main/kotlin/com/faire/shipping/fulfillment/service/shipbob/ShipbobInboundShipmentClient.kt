package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.isPdf
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentRequest
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFetchResult
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentListPage
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.vendor.shipbob.ForShipbob
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobServiceApi.Companion.PAGE_SIZE_HEADER
import com.faire.vendor.shipbob.ShipbobServiceApi.Companion.TOTAL_COUNT_HEADER
import com.faire.vendor.shipbob.ShipbobServiceApi.Companion.TOTAL_PAGES_HEADER
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingBoxItemRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingBoxRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingFulfillmentCenterRequest
import com.faire.vendor.shipbob.models.ShipbobCreateReceivingOrderRequest
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobUpdateReceivingBoxTrackingRequest
import com.faire.vendor.shipbob.models.ShipbobUpdateReceivingOrderTrackingRequest
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val OTHER_VENDOR_CARRIER_NAME = "Other"
private const val MAX_OTHER_CARRIER_NAME_LENGTH = 50
private const val MAX_REJECTION_BODY_LENGTH = 500

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobInboundShipmentClient @Inject constructor(
    private val shipbobServiceApi: ShipbobServiceApi,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
    @ForShipbob private val gson: Gson,
) {
    fun createInboundShipment(
        brandToken: Token<BRAND>,
        vendorFulfillmentCenterId: String,
        request: FulfillmentCreateInboundShipmentRequest,
    ): FulfillmentInboundShipmentResponse {
        val createResult = shipbobServiceApi.createReceivingOrder(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            request = ShipbobCreateReceivingOrderRequest(
                packageType = request.packageType.toShipbobReceivingPackageType(),
                boxPackagingType = request.packagingStrategy.toShipbobReceivingBoxPackagingType(),
                expectedArrivalDate = request.expectedArrivalDate.toNoonUtcInstant(),
                fulfillmentCenter = ShipbobCreateReceivingFulfillmentCenterRequest(
                    id = vendorFulfillmentCenterId.toLong(),
                ),
                purchaseOrderNumber = request.purchaseOrderNumber?.trimToNull(),
                boxes = request.containers.map { container ->
                    ShipbobCreateReceivingBoxRequest(
                        trackingNumber = container.trackingCode?.trimToNull(),
                        boxItems = container.items.map { item ->
                            ShipbobCreateReceivingBoxItemRequest(
                                inventoryId = item.vendorInventoryId.toLong(),
                                quantity = item.quantity,
                            )
                        },
                    )
                },
            ),
        ).safeExecute(logErrors = false)
        if (ShipbobRetrofitErrors.isReceivingOrderTemporarilyUnavailableError(createResult)) {
            throw FulfillmentVendorClientException.TemporarilyUnavailable(
                message = "ShipBob could not take the receiving order right now ${createResult.failureDetail()}",
            )
        }
        if (ShipbobRetrofitErrors.isReceivingOrderRejectedError(createResult)) {
            throw FulfillmentVendorClientException.InboundShipmentRejected(
                rejectionCodes = ShipbobReceivingErrorMapper.toRejectionCodes(createResult.failure, gson),
                message = "ShipBob rejected the receiving order ${createResult.failureDetail()}",
            )
        }

        return ShipbobInboundShipmentResponseMapper.toInboundShipment(createResult.getOrThrowFulfillmentError(gson))
    }

    fun updateInboundShipmentTracking(
        brandToken: Token<BRAND>,
        vendorId: String,
        request: FulfillmentUpdateInboundShipmentTrackingRequest,
    ) {
        val carrierName = request.carrierName.trimToNull()?.take(MAX_OTHER_CARRIER_NAME_LENGTH) ?: return
        val boxes = request.containers.mapNotNull { container ->
            container.trackingCode.trimToNull()?.let { trackingCode ->
                ShipbobUpdateReceivingBoxTrackingRequest(
                    boxNumber = container.containerNumber,
                    trackingNumber = trackingCode,
                )
            }
        }
        if (boxes.isEmpty()) {
            return
        }
        val updateResult = shipbobServiceApi.updateReceivingOrderTracking(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            receivingOrderId = vendorId,
            request = ShipbobUpdateReceivingOrderTrackingRequest(
                vendorCarrierName = OTHER_VENDOR_CARRIER_NAME,
                otherCarrierName = carrierName,
                boxes = boxes,
            ),
        ).safeExecute(logErrors = false)
        if (ShipbobRetrofitErrors.isReceivingTrackingTemporarilyUnavailableError(updateResult)) {
            throw FulfillmentVendorClientException.TemporarilyUnavailable(
                message = "ShipBob could not update tracking for receiving order $vendorId right now " +
                    updateResult.failureDetail(),
            )
        }
        if (ShipbobRetrofitErrors.isReceivingOrderRejectedError(updateResult)) {
            throw FulfillmentVendorClientException.InboundShipmentTrackingRejected(
                trackingIssue = ShipbobReceivingTrackingErrorMapper.toTrackingIssue(updateResult.failure),
                message = "ShipBob rejected the tracking update for receiving order $vendorId: " +
                    "${updateResult.failure?.take(MAX_REJECTION_BODY_LENGTH)}",
            )
        }
        updateResult.getOrThrowFulfillmentError(gson)
    }

    fun cancelInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentResponse {
        val cancelResult = shipbobServiceApi.cancelReceivingOrder(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            receivingOrderId = vendorId,
        ).safeExecute(logErrors = false)
        if (ShipbobRetrofitErrors.isReceivingOrderTemporarilyUnavailableError(cancelResult)) {
            throw FulfillmentVendorClientException.TemporarilyUnavailable(
                message = "ShipBob could not cancel receiving order $vendorId right now ${cancelResult.failureDetail()}",
            )
        }
        if (ShipbobRetrofitErrors.isReceivingCancelRejectedError(cancelResult)) {
            throw FulfillmentVendorClientException.InboundShipmentCancelRejected(
                cancelIssue = ShipbobCancelErrorMapper.toCancelIssue(cancelResult.failure, gson),
                message = "ShipBob rejected the cancel for receiving order $vendorId ${cancelResult.failureDetail()}",
            )
        }

        return ShipbobInboundShipmentResponseMapper.toInboundShipment(cancelResult.getOrThrowFulfillmentError(gson))
    }

    fun fetchInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentFetchResult {
        val shipbobReceivingOrder = shipbobServiceApi.getReceivingOrder(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            receivingOrderId = vendorId,
        ).safeExecuteOrThrowFulfillmentError(gson)

        return fetchInboundShipmentContainers(
            brandToken = brandToken,
            inboundShipment = ShipbobInboundShipmentResponseMapper.toInboundShipment(shipbobReceivingOrder),
        )
    }

    fun fetchInboundShipmentContainers(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse,
    ): FulfillmentInboundShipmentFetchResult {
        return FulfillmentInboundShipmentFetchResult(
            inboundShipment = inboundShipment,
            containers = ShipbobInboundShipmentResponseMapper.toContainers(
                inboundShipment = inboundShipment,
                boxes = fetchReceivingOrderBoxes(
                    brandToken = brandToken,
                    vendorId = inboundShipment.vendorId,
                ),
            ),
        )
    }

    fun fetchInboundShipmentReceivingLabels(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): ByteArray {
        val labelsResult = shipbobServiceApi.getReceivingOrderBoxLabels(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            receivingOrderId = vendorId,
        ).safeExecute(logErrors = false)
        if (ShipbobRetrofitErrors.isReceivingLabelsNotReadyError(labelsResult)) {
            throw FulfillmentVendorClientException.ReceivingLabelsNotReady()
        }

        val pdfBytes = labelsResult.getOrThrowFulfillmentError(gson).use { it.bytes() }
        if (!pdfBytes.isPdf()) {
            throw FulfillmentVendorClientException.Unknown(
                "ShipBob returned receiving labels for receiving order $vendorId that are not a PDF",
            )
        }
        return pdfBytes
    }

    fun listInboundShipments(
        brandToken: Token<BRAND>,
        page: Int,
        pageSize: Int,
        vendorIds: List<String>?,
        vendorStatuses: List<String>?,
        externalSync: Boolean?,
    ): FulfillmentInboundShipmentListPage {
        require(page >= 1) { "page must be >= 1" }
        require(pageSize in 1..PAGE_SIZE_DEFAULT) { "pageSize must be in 1..$PAGE_SIZE_DEFAULT" }

        val listResult = shipbobServiceApi.listReceivingOrders(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            page = page,
            limit = pageSize,
            ids = vendorIds.toCommaSeparatedQuery(),
            statuses = vendorStatuses.toCommaSeparatedQuery(),
            externalSync = externalSync,
        ).safeExecute()
        val shipbobReceivingOrders = listResult.getOrThrowFulfillmentError(gson)

        return FulfillmentInboundShipmentListPage(
            inboundShipments = shipbobReceivingOrders.map { ShipbobInboundShipmentResponseMapper.toInboundShipment(it) },
            page = page,
            pageSize = listResult.positiveIntHeaderOrNull(PAGE_SIZE_HEADER) ?: pageSize,
            totalPages = listResult.intHeaderOrNull(TOTAL_PAGES_HEADER),
            totalCount = listResult.intHeaderOrNull(TOTAL_COUNT_HEADER),
        )
    }

    private fun fetchReceivingOrderBoxes(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): List<ShipbobReceivingBox> {
        return shipbobServiceApi.getReceivingOrderBoxes(
            authorization = shipbobAuthorizationResolver.forBrand(brandToken),
            receivingOrderId = vendorId,
        ).safeExecuteOrThrowFulfillmentError(gson)
    }
}

private fun RetrofitResult<*, String>.failureDetail(): String =
    "(HTTP ${response?.code()}): ${failure?.take(MAX_REJECTION_BODY_LENGTH)}"

private fun List<String>?.toCommaSeparatedQuery(): String? =
    this?.takeIf { it.isNotEmpty() }?.joinToString(",")

private fun RetrofitResult<*, *>.intHeaderOrNull(name: String): Int? =
    response?.headers()?.get(name)?.toIntOrNull()

private fun RetrofitResult<*, *>.positiveIntHeaderOrNull(name: String): Int? =
    intHeaderOrNull(name)?.takeIf { it > 0 }
