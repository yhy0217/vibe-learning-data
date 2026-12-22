package com.faire.shipping.fulfillment.service.shipbob

import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadInventoryItem
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadProduct
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadTracking
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPayload
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPayloadTracking
import com.faire.vendor.shipbob.models.ShipbobTransaction

/**
 * Creates a test ShipbobOrderShippedPayload with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobOrderShippedPayload(
    id: Int? = 12345,
    orderNumber: String? = "ORD-TEST-12345",
    status: String? = "Processing",
    referenceId: String? = "REF-TEST-12345",
    createdDate: String? = "2024-04-08T10:25:53.9009945+00:00",
    purchaseDate: String? = "2024-04-08T10:25:53.9009945+00:00",
    shippingMethod: String? = "Standard",
    type: String? = "DTC",
    channel: Nothing? = null,
    financials: Nothing? = null,
    giftMessage: String? = null,
    products: Nothing? = null,
    recipient: Nothing? = null,
    retailerProgramData: Nothing? = null,
    shipments: List<ShipbobOrderShippedPayloadShipment>? = null,
    shippingTerms: Nothing? = null,
    tags: Nothing? = null,
): ShipbobOrderShippedPayload {
    return ShipbobOrderShippedPayload(
        id = id,
        orderNumber = orderNumber,
        status = status,
        referenceId = referenceId,
        createdDate = createdDate,
        purchaseDate = purchaseDate,
        shippingMethod = shippingMethod,
        type = type,
        channel = channel,
        financials = financials,
        giftMessage = giftMessage,
        products = products,
        recipient = recipient,
        retailerProgramData = retailerProgramData,
        shipments = shipments,
        shippingTerms = shippingTerms,
        tags = tags,
    )
}

/**
 * Creates a test ShipbobOrderShippedPayloadInventoryItem with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobOrderShippedPayloadInventoryItem(
    id: Int? = 1,
    name: String? = "Test Inventory Item",
    quantity: Int? = 1,
    quantityCommitted: Int? = null,
    lot: String? = null,
    expirationDate: String? = null,
    isDangerousGoods: Boolean? = null,
    serialNumbers: List<String>? = null,
): ShipbobOrderShippedPayloadInventoryItem {
    return ShipbobOrderShippedPayloadInventoryItem(
        id = id,
        name = name,
        quantity = quantity,
        quantityCommitted = quantityCommitted,
        lot = lot,
        expirationDate = expirationDate,
        isDangerousGoods = isDangerousGoods,
        serialNumbers = serialNumbers,
    )
}

/**
 * Creates a test ShipbobOrderShippedPayloadProduct with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobOrderShippedPayloadProduct(
    id: Int? = 1,
    name: String? = "Test Product",
    referenceId: String? = "po_test123",
    sku: String? = "TEST-SKU-001",
    inventoryItems: List<ShipbobOrderShippedPayloadInventoryItem>? = listOf(
        createShipbobOrderShippedPayloadInventoryItem(),
    ),
): ShipbobOrderShippedPayloadProduct {
    return ShipbobOrderShippedPayloadProduct(
        id = id,
        name = name,
        referenceId = referenceId,
        sku = sku,
        inventoryItems = inventoryItems,
    )
}

/**
 * Creates a test ShipbobOrderShippedPayloadTracking with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobOrderShippedPayloadTracking(
    carrier: String? = "USPS",
    trackingNumber: String? = "9400100000000000000000",
    trackingUrl: String? = null,
    bol: String? = null,
    carrierService: String? = null,
    proNumber: String? = null,
    scac: String? = null,
    shippingDate: String? = null,
): ShipbobOrderShippedPayloadTracking {
    return ShipbobOrderShippedPayloadTracking(
        carrier = carrier,
        trackingNumber = trackingNumber,
        trackingUrl = trackingUrl,
        bol = bol,
        carrierService = carrierService,
        proNumber = proNumber,
        scac = scac,
        shippingDate = shippingDate,
    )
}

/**
 * Creates a test ShipbobOrderShippedPayloadShipment with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobOrderShippedPayloadShipment(
    id: Int? = 1,
    orderId: Int? = 12345,
    referenceId: String? = "fsh_test123",
    status: String? = "Processing",
    tracking: ShipbobOrderShippedPayloadTracking? = createShipbobOrderShippedPayloadTracking(),
    invoiceAmount: Double? = 10.0,
    invoiceCurrencyCode: String? = "USD",
    createdDate: String? = null,
    actualFulfillmentDate: String? = null,
    deliveryDate: String? = null,
    estimatedFulfillmentDate: String? = null,
    estimatedFulfillmentDateStatus: String? = null,
    lastTrackingUpdateAt: String? = null,
    lastUpdateAt: String? = null,
    giftMessage: String? = null,
    insuranceValue: Double? = null,
    isTrackingUploaded: Boolean? = null,
    location: Nothing? = null,
    measurements: Nothing? = null,
    packageMaterialType: String? = null,
    parentCartons: Nothing? = null,
    products: List<ShipbobOrderShippedPayloadProduct>? = listOf(
        createShipbobOrderShippedPayloadProduct(),
    ),
    recipient: Nothing? = null,
    requireSignature: Boolean? = null,
    shipOption: String? = null,
    statusDetails: Nothing? = null,
): ShipbobOrderShippedPayloadShipment {
    return ShipbobOrderShippedPayloadShipment(
        id = id,
        orderId = orderId,
        referenceId = referenceId,
        status = status,
        tracking = tracking,
        invoiceAmount = invoiceAmount,
        invoiceCurrencyCode = invoiceCurrencyCode,
        createdDate = createdDate,
        actualFulfillmentDate = actualFulfillmentDate,
        deliveryDate = deliveryDate,
        estimatedFulfillmentDate = estimatedFulfillmentDate,
        estimatedFulfillmentDateStatus = estimatedFulfillmentDateStatus,
        lastTrackingUpdateAt = lastTrackingUpdateAt,
        lastUpdateAt = lastUpdateAt,
        giftMessage = giftMessage,
        insuranceValue = insuranceValue,
        isTrackingUploaded = isTrackingUploaded,
        location = location,
        measurements = measurements,
        packageMaterialType = packageMaterialType,
        parentCartons = parentCartons,
        products = products,
        recipient = recipient,
        requireSignature = requireSignature,
        shipOption = shipOption,
        statusDetails = statusDetails,
    )
}

/**
 * Creates a test ShipbobShipmentPayload with sensible defaults.
 * Override any fields as needed for specific test scenarios.
 */
internal fun createShipbobShipmentPayload(
    id: Int? = 101198202,
    orderId: Int? = 67890,
    status: String? = "Delivered",
    referenceId: String? = "REF-TEST-67890",
    createdDate: String? = "2024-04-08T05:50:26.9451275+00:00",
    estimatedFulfillmentDateStatus: String? = "Unavailable",
    insuranceValue: Double? = 0.0,
    invoiceAmount: Double? = 0.0,
    invoiceCurrencyCode: String? = "USD",
    isTrackingUploaded: Boolean? = false,
    packageMaterialType: String? = "Box",
    requireSignature: Boolean? = false,
    shipOption: String? = "Ground",
    actualFulfillmentDate: String? = null,
    deliveryDate: String? = null,
    estimatedFulfillmentDate: String? = null,
    lastTrackingUpdateAt: String? = null,
    lastUpdateAt: String? = null,
    giftMessage: String? = null,
    location: Nothing? = null,
    measurements: Nothing? = null,
    parentCartons: Nothing? = null,
    products: Nothing? = null,
    recipient: Nothing? = null,
    statusDetails: Nothing? = null,
    tracking: ShipbobShipmentPayloadTracking? = null,
): ShipbobShipmentPayload {
    return ShipbobShipmentPayload(
        id = id,
        orderId = orderId,
        status = status,
        referenceId = referenceId,
        createdDate = createdDate,
        estimatedFulfillmentDateStatus = estimatedFulfillmentDateStatus,
        insuranceValue = insuranceValue,
        invoiceAmount = invoiceAmount,
        invoiceCurrencyCode = invoiceCurrencyCode,
        isTrackingUploaded = isTrackingUploaded,
        packageMaterialType = packageMaterialType,
        requireSignature = requireSignature,
        shipOption = shipOption,
        actualFulfillmentDate = actualFulfillmentDate,
        deliveryDate = deliveryDate,
        estimatedFulfillmentDate = estimatedFulfillmentDate,
        lastTrackingUpdateAt = lastTrackingUpdateAt,
        lastUpdateAt = lastUpdateAt,
        giftMessage = giftMessage,
        location = location,
        measurements = measurements,
        parentCartons = parentCartons,
        products = products,
        recipient = recipient,
        statusDetails = statusDetails,
        tracking = tracking,
    )
}

/**
 * Creates a mock ShipbobTransaction to be returned from the fake shipbob api.
 * This is intended for use with searchTransactions to provide shipping cost data.
 */
internal fun createShipbobShippingTransaction(
    shipmentId: Int,
    amount: Double = 10.0,
    currencyCode: String = "USD",
    transactionId: String = "txn_$shipmentId",
    transactionFee: String = "Shipping",
): ShipbobTransaction {
    return ShipbobTransaction(
        transactionId = transactionId,
        amount = amount,
        currencyCode = currencyCode,
        referenceId = shipmentId.toString(),
        referenceType = "Shipment",
        transactionFee = transactionFee,
        transactionType = "Charge",
        chargeDate = null,
        invoiceDate = null,
        invoiceId = null,
        invoiceType = null,
        invoicedStatus = null,
        fulfillmentCenter = null,
        additionalDetails = null,
        taxes = null,
    )
}
