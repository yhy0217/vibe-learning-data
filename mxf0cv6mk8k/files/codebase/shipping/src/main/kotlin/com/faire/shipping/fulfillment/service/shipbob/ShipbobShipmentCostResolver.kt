package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.faire.vendor.shipbob.models.ShipbobTransaction
import kotlin.math.abs
import kotlin.math.roundToLong

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

private const val SHIPPING_FEE = "Shipping"
private const val RESIDENTIAL_SURCHARGE = "Residential Surcharge"
private const val CHARGE = "Charge"
private const val REFUND = "Refund"
private val SURCHARGE_FEES = listOf(
    "Outsourced Fuel Surcharge",
    "WMS - Fuel Surcharge",
    RESIDENTIAL_SURCHARGE,
    "Delivery Area Surcharge",
    "Dimensions Non-Standard Non-Compliance Fee",
    "Signature Required Surcharge",
    "Peak Season Surcharge",
)

internal object ShipbobShipmentCostResolver {

    val transactionFees: List<String> = listOf(SHIPPING_FEE) + SURCHARGE_FEES
    val transactionTypes: List<String> = listOf(CHARGE, REFUND)

    sealed interface Resolution {
        data object Unbilled : Resolution

        data class Billed(val cost: ShipbobShipmentCost) : Resolution

        data class Unusable(val reason: String) : Resolution
    }

    fun resolve(
        shipmentId: Long,
        transactions: List<ShipbobTransaction>,
        hasMoreTransactions: Boolean = false,
    ): Resolution {
        val charges = unrefundedCharges(shipmentId, transactions)
        val shippingCharges = charges.filter { it.transactionFee == SHIPPING_FEE }
        // The billing API can return null or empty transactions when data isn't available yet
        // (Typically 5min–6hr after shipment creation) See: https://developer.shipbob.com/2025-07/guides/billing
        if (shippingCharges.isEmpty()) {
            return Resolution.Unbilled
        }
        if (shippingCharges.size > 1) {
            return Resolution.Unusable(
                "Multiple shipping transactions found for shipment $shipmentId, count: ${shippingCharges.size}",
            )
        }

        val shippingCharge = shippingCharges.single()
        val currencyCode = shippingCharge.currencyCode
            ?: return Resolution.Unusable("Transaction currency code is null for shipment $shipmentId")
        return Resolution.Billed(
            cost = ShipbobShipmentCost(
                amount = shippingCharge.amount,
                currencyCode = currencyCode,
                surcharges = charges
                    .filter { it.transactionFee in SURCHARGE_FEES }
                    .map { ShipbobShipmentSurcharge(amount = it.amount, currencyCode = it.currencyCode) },
                residentialSurchargeMissing = !hasMoreTransactions &&
                    transactions.none { it.transactionFee == RESIDENTIAL_SURCHARGE },
            ),
        )
    }

    private fun unrefundedCharges(shipmentId: Long, transactions: List<ShipbobTransaction>): List<ShipbobTransaction> {
        val unrefunded = transactions.filter { it.transactionType == CHARGE }.toMutableList()
        for (refund in transactions.filter { it.transactionType == REFUND }) {
            val refundedCharge = unrefunded.firstOrNull { it.isRefundedBy(refund) }
            if (refundedCharge != null) {
                unrefunded.remove(refundedCharge)
            } else {
                logger.warn(
                    "ShipBob refund matches no charge",
                    mapOf(
                        "shipmentId" to shipmentId.toString(),
                        "transactionId" to refund.transactionId,
                        "transactionFee" to refund.transactionFee.orEmpty(),
                        "amount" to refund.amount.toString(),
                        "currencyCode" to refund.currencyCode.orEmpty(),
                    ),
                )
            }
        }
        return unrefunded
    }

    private fun ShipbobTransaction.isRefundedBy(refund: ShipbobTransaction): Boolean {
        return transactionFee == refund.transactionFee &&
            currencyCode == refund.currencyCode &&
            amount.toCents() == abs(refund.amount).toCents()
    }

    private fun Double.toCents(): Long = (this * 100).roundToLong()
}
