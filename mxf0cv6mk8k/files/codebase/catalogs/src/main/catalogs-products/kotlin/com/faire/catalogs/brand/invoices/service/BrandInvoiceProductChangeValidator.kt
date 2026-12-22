@file:TagProductArea(ProductArea.PREORDERS)

package com.faire.catalogs.brand.invoices.service

import com.faire.api.ApiException
import com.faire.api.ForbiddenException
import com.faire.catalogs.brand.invoices.BrandInvoiceProductSettings.ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric.Labels.LEVEL
import com.faire.catalogs.brand.invoices.metrics.BrandInvoiceBlockedDeletionMetric.Level
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.BrandInvoiceQueries
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.catalogs.settings.PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates changes to products that might not be allowed because of their appearance in BrandInvoices.
 */
@Singleton
internal class BrandInvoiceProductChangeValidator @Inject constructor(
    private val settings: Settings,
) {
    fun checkForPreorderChangesWhenProductInBrandInvoiceWithoutOrder(
        session: ReadSession,
        validatedProductData: ValidatedProductData,
        dbProduct: DbCatalogProduct,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ) {
        if (settings.get(dbProduct.brandToken, DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610)) return
        // when PPOL is enabled, we shouldn't check at the Product-level, but instead across preorder ProductOptions.
        // otherwise, modifying a preorder option could throw this error on ANY unconfirmed invoice with this product,
        // since the check is done by Product token instead of ProductOption token.
        if (!updateMask.contains(BrandProductUpdate::options)) return
        disallowPreorderChangesWhenProductOptionsInPendingBrandInvoice(
            session = session,
            dbProduct = dbProduct,
            productOptionUpdates = validatedProductData.validatedOptions,
        )
    }

    private fun disallowPreorderChangesWhenProductOptionsInPendingBrandInvoice(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        productOptionUpdates: List<ValidatedProductOptionData>,
    ) {
        val dbProductOptionsByToken = dbProduct.getNonDeletedOptions().associateBy { it.token }

        // updated product options that change preorder details from current db values
        val optionsWithChangedPreorderInfo = productOptionUpdates
            .asSequence()
            .filter { it.option.token != null && dbProductOptionsByToken[it.option.token?.toToken()] != null }
            .filter { updateOption ->
                val dbOption = dbProductOptionsByToken.getValue(updateOption.option.token!!.toToken())
                val updateMask = updateOption.updateMask
                // can only evaluate this condition if all 3 fields are set. If they're not all provided,
                // we'll re-validate after the merge which will catch any failures.
                if (!(
                        updateMask.contains(BrandProductOptionUpdate::orderabilityType) &&
                            updateMask.contains(BrandProductOptionUpdate::expectedShipDate) &&
                            updateMask.contains(BrandProductOptionUpdate::expectedShipWindowDays)
                        )
                ) {
                    false
                } else {
                    (updateOption.option.orderabilityType != dbOption.orderability.orderabilityType)
                    (
                        dbOption.orderability.isPreorder() &&
                            updateOption.option.getExpectedShippingWindow() !=
                            dbOption.orderability.getExpectedShipWindow()
                        )
                }
            }
            .toList()
        if (optionsWithChangedPreorderInfo.isEmpty()) return

        val invoiceTokens = BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(
            session = session,
            productOptionTokens = optionsWithChangedPreorderInfo.map { it.option.token!!.toToken() },
            // take 3, show "and more" if 4 exist.
            maxResults = MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS + 1,
        )
        if (invoiceTokens.isEmpty()) return

        throw updatePreorderDetailsForProductBadRequest(invoiceTokens)
    }

    fun checkProductOptionNotInPendingBrandInvoice(
        session: WriteSession,
        dbProductOption: DbCatalogProductOption,
    ) {
        if (settings.get(dbProductOption.brandToken, ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817)) return
        val dbInvoices = BrandInvoiceQueries.getPendingBrandInvoicesContainingProductOptions(
            session = session,
            productOptionTokens = listOf(dbProductOption.token),
            maxResults = MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS + 1,
        )
        if (dbInvoices.isEmpty()) return
        throwBlockedDeletionBadRequest(dbInvoices, Level.PRODUCT_OPTION)
    }

    fun checkProductIsNotInBrandInvoiceWithoutOrder(session: ReadSession, dbProduct: DbCatalogProduct) {
        if (settings.get(dbProduct.brandToken, ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817)) return
        val invoiceTokens = BrandInvoiceQueries.getPendingBrandInvoicesContainingProduct(
            session = session,
            productToken = dbProduct.token,
            maxResults = MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS + 1,
        )
        if (invoiceTokens.isEmpty()) return
        throwBlockedDeletionBadRequest(invoiceTokens, Level.PRODUCT)
    }

    private fun throwBlockedDeletionBadRequest(
        invoiceTokens: List<Token<BRAND_INVOICE>>,
        level: Level,
    ): Nothing {
        BrandInvoiceBlockedDeletionMetric.increment(LEVEL withValue level)
        throw invoiceDeletionBadRequest(invoiceTokens)
    }

    private fun invoiceDeletionBadRequest(invoiceTokens: List<Token<BRAND_INVOICE>>): ProductDeletionException {
        val tokensToDisplay = invoiceTokens.asSequence()
            .take(MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS)
            .joinToString(
                separator = ", ",
                transform = { "#${it.forCustomer()}" },
            )
        return if (invoiceTokens.size > MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS) {
            ProductDeletionException(
                type = ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY,
                localizedMessage = ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY
                    .localizedMessageWithFormatArgs(tokensToDisplay),
            )
        } else {
            ProductDeletionException(
                type = ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES,
                localizedMessage = ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES
                    .localizedMessageWithFormatArgs(tokensToDisplay),
            )
        }
    }

    private fun updatePreorderDetailsForProductBadRequest(
        invoiceTokens: List<Token<BRAND_INVOICE>>,
    ): ForbiddenException {
        return ApiException.forbidden(
            "Product preorder details cannot be changed due to unconfirmed "
                + (if (invoiceTokens.size > 1) "invoices " else "invoice ")
                + invoiceTokens.asSequence()
                    .take(MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS)
                    .joinToString(", ") { "#${it.forCustomer()}" }
                + if (invoiceTokens.size > MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS) {
                    " and more."
                } else {
                    "."
                },
        )
    }

    companion object {
        const val MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS = 3
        const val MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS = 3
    }
}
