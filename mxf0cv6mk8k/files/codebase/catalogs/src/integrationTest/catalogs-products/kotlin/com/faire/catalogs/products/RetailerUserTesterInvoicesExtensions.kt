package com.faire.catalogs.products

import com.faire.brand.invoices.updateBrandInvoice
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.common.toToken
import com.faire.proto.data.BrandInvoice
import com.faire.proto.draftorders.ConfirmDraftOrderResponse
import com.faire.proto.draftorders.DraftOrder
import com.faire.proto.draftorders.RejectBrandInvoiceResponse

internal fun RetailerUserTester.confirmDraftOrder(
    token: String,
    createOrder: Boolean = true,
): ConfirmDraftOrderResponse {
    serviceEventFixture.updateBrandInvoice(token.toToken(), BrandInvoice.State.ACCEPTED, createOrder)
    return ConfirmDraftOrderResponse(
        draft = DraftOrder(
            brandInvoiceToken = token,
            status = DraftOrder.Status.CONFIRMED,
        ),
    )
}

internal fun RetailerUserTester.rejectDraftOrder(
    brandInvoiceToken: String,
): RejectBrandInvoiceResponse {
    serviceEventFixture.updateBrandInvoice(brandInvoiceToken.toToken(), BrandInvoice.State.DECLINED)
    return RejectBrandInvoiceResponse(true)
}
