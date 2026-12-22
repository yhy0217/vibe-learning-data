package com.faire.shipping.dtf_invoices.service

internal sealed class DtfInvoiceChargeCategory(val label: String) {
    data object Duty : DtfInvoiceChargeCategory(label = "DUTY")

    data object Tax : DtfInvoiceChargeCategory(label = "TAX")

    data object Unknown : DtfInvoiceChargeCategory(label = "UNKNOWN")

    sealed class Fee(label: String) : DtfInvoiceChargeCategory(label = label) {
        data object Standard : Fee(label = "FEE")

        data object Disbursement : Fee(label = "DISBURSEMENT_FEE")
    }
}

internal class DtfInvoiceChargeCategoryMapping<K>(private val categoriesByKey: Map<K, DtfInvoiceChargeCategory>) {
    fun categoryOf(key: K): DtfInvoiceChargeCategory = categoriesByKey[key] ?: DtfInvoiceChargeCategory.Unknown
}

internal data class DtfInvoiceChargeComponent(
    val name: String,
    val code: String?,
    val mappingKey: String,
    val amountMinor: Long,
    val category: DtfInvoiceChargeCategory,
)

internal val DtfInvoiceChargeComponent.isUnclassified: Boolean
    get() = category == DtfInvoiceChargeCategory.Unknown && amountMinor != 0L

internal data class DtfInvoiceChargeDuty(
    val code: String?,
    val name: String,
    val amountMinor: Long,
)

internal data class DtfInvoiceChargeTax(
    val code: String?,
    val name: String,
    val amountMinor: Long,
)

internal data class DtfInvoiceChargeFee(
    val code: String?,
    val name: String,
    val amountMinor: Long,
    val category: DtfInvoiceChargeCategory.Fee,
)

internal data class DtfInvoiceRowChargeComponents(
    val rowNumber: Int,
    val components: List<DtfInvoiceChargeComponent>,
    val malformedComponents: List<String> = listOf(),
)
