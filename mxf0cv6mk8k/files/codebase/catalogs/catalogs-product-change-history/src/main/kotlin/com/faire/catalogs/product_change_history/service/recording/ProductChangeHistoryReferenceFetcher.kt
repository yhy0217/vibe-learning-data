package com.faire.catalogs.product_change_history.service.recording

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Fetches reference data needed to enrich product change history entries.
 *
 * Retrieves product option names from the database.
 */
internal interface ProductChangeHistoryReferenceFetcher {
    fun getProductOptionName(productOptionToken: Token<PRODUCT_OPTION>): String?
}
