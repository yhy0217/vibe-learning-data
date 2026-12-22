package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.safeExecute
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledRequest
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledResponse
import com.faire.retailers.pos.internal.RetailersPosInternalClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CSV_IMPORT)

/**
 * Resolves whether a brand's inventory is managed by an external POS (Shopify inventory sync) so the
 * bulk product importer can avoid overwriting POS-owned inventory (FD-346082).
 *
 * Delegates to shop-integration's `GetBrandInventorySyncEnabled`, which is true when the brand has an
 * active Shopify link with inventory sync turned on.
 */
@Singleton
internal class BrandInventorySyncStatusChecker @Inject constructor(
    private val retailersPosInternalClient: RetailersPosInternalClient,
) {
    /**
     * Returns true when the brand has Shopify inventory sync enabled.
     *
     * Defaults to `false` (not POS-managed) when shop-integration cannot be reached: a transient
     * shop-integration outage should not block the importer for the vast majority of brands that do
     * not use inventory sync, and failing this way is no worse than the pre-FD-346082 behavior where
     * bulk imports always wrote inventory.
     */
    fun isInventoryManagedByPos(brandToken: Token<BRAND>): Boolean {
        return retailersPosInternalClient.GetBrandInventorySyncEnabled().safeExecute(
            request = GetBrandInventorySyncEnabledRequest(brandToken = brandToken.id),
            defaultResponse = { _, throwable ->
                logger.warn(
                    "Could not reach shop-integration GetBrandInventorySyncEnabled for $brandToken; " +
                        "treating inventory as not POS-managed: ${throwable.message}",
                )
                GetBrandInventorySyncEnabledResponse(inventorySyncEnabled = false)
            },
        ).inventorySyncEnabled == true
    }
}
