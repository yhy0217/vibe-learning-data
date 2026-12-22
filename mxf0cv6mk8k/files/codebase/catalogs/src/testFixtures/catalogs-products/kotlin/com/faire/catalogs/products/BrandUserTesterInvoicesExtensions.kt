package com.faire.catalogs.products

import com.faire.brand.invoices.createBrandInvoice
import com.faire.brand.invoices.createOrUpdateBrandInvoiceItem
import com.faire.brand.invoices.updateBrandInvoice
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.proto.data.BrandInvoice
import com.faire.proto.data.BrandInvoiceItem
import com.faire.proto.data.CartItem
import com.faire.proto.data.CreateBrandInvoiceRequest
import com.faire.proto.data.ProductOption
import com.faire.proto.data.Retailer
import com.faire.proto.draftorders.CreateInvoiceCustomerResponse
import com.faire.proto.draftorders.DraftOrder
import com.faire.proto.draftorders.InvoiceCustomer

internal fun BrandUserTester.createDraftOrder(
    retailerToken: String,
    productOptionQuantities: Map<ProductOption, Long>,
): DraftOrder {
    val event = serviceEventFixture.createBrandInvoice(
        brandToken = brandToken.toToken(),
        retailerToken = retailerToken.toToken(),
    )
    val brandInvoice = updateBrandInvoice(
        invoiceToken = event.token.id,
        invoiceItems = productOptionQuantities.map { (option, quantity) ->
            CartItem(
                brandToken = option.brandToken,
                priceCents = option.wholesalePriceCents,
                productToken = option.productToken,
                productOptionToken = option.token,
                quantity = quantity,
            )
        },
    )
    return DraftOrder(
        brandInvoiceToken = brandInvoice.token,
    )
}

internal fun BrandUserTester.createInvoiceCustomer(
    retailerName: String = "Tom's Florals",
): CreateInvoiceCustomerResponse {
    val retailer = createFakeRetailer(retailerName)
    return CreateInvoiceCustomerResponse(
        customer = InvoiceCustomer(
            retailerToken = retailer.token,
            storeName = retailerName,
            brandToken = brandToken,
            status = InvoiceCustomer.Status.NEW,
        ),
    )
}

internal fun BrandUserTester.finishSyncingTradeShowInvoice(
    brandInvoice: BrandInvoice,
): BrandInvoice {
    val event = serviceEventFixture.updateBrandInvoice(brandInvoice.token!!.toToken(), BrandInvoice.State.ACCEPTED)
    return brandInvoice.copy(
        state = event.state,
        orderToken = event.orderToken?.id,
    )
}

internal fun BrandUserTester.createTradeShowInvoice(retailer: Retailer): BrandInvoice {
    return createBrandInvoice(
        CreateBrandInvoiceRequest(
            retailerToken = retailer.token,
        ),
    )
}

internal fun BrandUserTester.createTradeShowGuestRetailer(name: String, email: String): Retailer {
    return createFakeRetailer(name, email)
}

internal fun BrandUserTester.sendDraftOrder(token: String): DraftOrder {
    serviceEventFixture.updateBrandInvoice(token.toToken(), BrandInvoice.State.SENT)
    return DraftOrder(
        brandInvoiceToken = token,
        status = DraftOrder.Status.CONFIRMED,
    )
}

internal fun BrandUserTester.sendDraftOrder(draftOrder: DraftOrder): DraftOrder {
    return sendDraftOrder(draftOrder.brandInvoiceToken!!)
}

internal fun BrandUserTester.updateBrandInvoice(
    brandInvoice: BrandInvoice,
    productOption: ProductOption,
    quantity: Long,
): BrandInvoice {
    return updateBrandInvoice(
        invoiceToken = brandInvoice.token!!,
        invoiceItems = listOf(
            CartItem(
                brandToken = productOption.brandToken,
                priceCents = productOption.wholesalePriceCents,
                productToken = productOption.productToken,
                productOptionToken = productOption.token,
                quantity = quantity,
            ),
        ),
    )
}

private fun BrandUserTester.updateBrandInvoice(
    invoiceToken: String,
    invoiceItems: List<CartItem>,
): BrandInvoice {
    return BrandInvoice(
        token = invoiceToken,
        items = invoiceItems.map { invoiceItem ->
            val event = serviceEventFixture.createOrUpdateBrandInvoiceItem(
                brandInvoiceToken = invoiceToken.toToken(),
                cartItem = invoiceItem,
            )
            BrandInvoiceItem(
                token = event.token.id,
                brandInvoiceToken = invoiceToken,
                productOptionToken = event.productOptionToken.id,
                quantity = event.quantity,
            )
        },
    )
}
