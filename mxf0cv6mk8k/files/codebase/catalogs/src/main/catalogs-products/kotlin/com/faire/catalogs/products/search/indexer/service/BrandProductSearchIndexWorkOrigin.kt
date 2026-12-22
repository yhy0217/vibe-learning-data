package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkOrigin

/** Why a brand product search-index refresh was recorded as post-transaction work. */
internal enum class BrandProductSearchIndexWorkOrigin(override val label: String) : PostTransactionWorkOrigin {
    /** The product row was inserted in the recording transaction. */
    PRODUCT_CREATE("product_create"),

    /** Any other write the search-index listener reports for the product. */
    PRODUCT_UPDATE("product_update"),

    /** A synchronous refresh did not index the write, so the refresher recorded it afterwards. */
    SYNC_FALLBACK("sync_fallback"),
}
