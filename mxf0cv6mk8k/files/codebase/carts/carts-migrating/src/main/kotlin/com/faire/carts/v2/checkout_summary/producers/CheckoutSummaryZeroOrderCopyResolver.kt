package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.DutiesAndTaxesEstimateCategory
import com.faire.carts.allHaveFreeDuties
import com.faire.carts.allHaveFreeShipping
import com.faire.carts.retailerTaxSummary
import com.faire.carts.toDutiesAndTaxesEstimateCategory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.isPositiveAmount
import com.faire.core.money.minus
import com.faire.localization.StringTranslator
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.TaxDetail
import com.faire.taxes.TaxNameProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ZeroOrderCopy(val text: String, val title: String? = null)

@Singleton
internal class CheckoutSummaryZeroOrderCopyResolver @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val taxNameProvider: TaxNameProvider,
) {
    fun resolve(
        calculatedOrder: CalculatedOrder,
        estimatedDutiesAndTaxesByBrand: Map<Token<BRAND>, List<TaxDetail>?>,
    ): ZeroOrderCopy? {
        val freeShipping = calculatedOrder.allHaveFreeShipping()
        val chargeableTotalAmount = calculatedOrder.retailerInstrumentTotal() - calculatedOrder.retailerShippingCost()

        val noImportTax: Boolean
        val noDutiesChargeable: Boolean
        // if could not estimate for a brand, must assume it's possible tax/duties could be charged
        if (estimatedDutiesAndTaxesByBrand.values.contains(null)) {
            noImportTax = false
            noDutiesChargeable = false
        } else {
            val estimatedDutiesAndTaxesCategories = estimatedDutiesAndTaxesByBrand.values
                .asSequence()
                .flatMap { it!! }
                .filter { it.amount?.isPositiveAmount() == true }
                .map { it.toDutiesAndTaxesEstimateCategory() }
            val dutiesExist = estimatedDutiesAndTaxesCategories.any { it == DutiesAndTaxesEstimateCategory.DUTY }
            noDutiesChargeable = calculatedOrder.allHaveFreeDuties() || !dutiesExist
            // TODO(sagar, kindeep): BROKERAGE is filtered out here - add proper GDTF brokerage handling later
            noImportTax = estimatedDutiesAndTaxesCategories.all { category ->
                category == DutiesAndTaxesEstimateCategory.DUTY ||
                    category == DutiesAndTaxesEstimateCategory.BROKERAGE ||
                    category == DutiesAndTaxesEstimateCategory.OTHER
            }
        }

        val totalTax = calculatedOrder.retailerTaxSummary(taxNameProvider).totalTax
        val zeroDollarOrder = (chargeableTotalAmount - totalTax).amountCents!! <= 0L
        val noTax = totalTax.amountCents!! == 0L && noImportTax

        return when {
            !zeroDollarOrder -> null
            freeShipping && noTax && noDutiesChargeable -> ZeroOrderCopy(
                text = stringTranslator.get("checkout.zero_order"),
                title = stringTranslator.get("checkout.zero_order_title"),
            )

            !freeShipping && noTax && noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_shipping"))

            freeShipping && !noTax && noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_taxes"))

            !freeShipping && !noTax && noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_shipping_taxes"))

            freeShipping && noTax && !noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_duties"))

            !freeShipping && noTax && !noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_shipping_duties"))

            freeShipping && !noTax && !noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_taxes_duties"))

            !freeShipping && !noTax && !noDutiesChargeable ->
                ZeroOrderCopy(stringTranslator.get("checkout.zero_order_shipping_taxes_duties"))

            else -> null
        }
    }
}
