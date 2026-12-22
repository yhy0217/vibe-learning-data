package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.TokenType
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object ShippingDtfInvoiceCostEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbDtfInvoiceTrackingCodeCost::class,
        DbDtfInvoiceTrackingCodeCostChargeDetails::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        DTF_INVOICE_TRACKING_CODE_COST to DbDtfInvoiceTrackingCodeCost::class,
    )

    override fun configureOther() {
        install(PublishableEntityModule<DbDtfInvoiceTrackingCodeCost>())
    }
}
