package com.faire.carts

import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.taxes.RetailerTaxAmountSummary
import com.faire.taxes.RetailerTaxAmountSummaryCalculator
import com.faire.taxes.TaxNameProvider
import com.faire.taxes.mergeRetailerTaxSummaries

fun CalculatedOrder.retailerTaxSummary(taxNameProvider: TaxNameProvider): RetailerTaxAmountSummary {
    return brandOrdersGroups.map { it.value.retailerTaxSummary(taxNameProvider) }
        .mergeRetailerTaxSummaries(retailerCurrency)
}

fun CalculatedBrandOrdersGroup.retailerTaxSummary(taxNameProvider: TaxNameProvider): RetailerTaxAmountSummary {
    return brandOrders
        .map { RetailerTaxAmountSummaryCalculator.calculate(it.retailerCurrency, it.taxItems, taxNameProvider) }
        .mergeRetailerTaxSummaries(retailerCurrency)
}

fun CalculatedOrder.allHaveFreeDuties(): Boolean {
    return brandOrdersGroups.values.all { it.freeDutiesReason != null }
}
