package com.faire.catalogs.products.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkOrigin

/** Why a back-in-stock notification was recorded as post-transaction work. */
internal enum class BackInStockNotificationWorkOrigin(override val label: String) : PostTransactionWorkOrigin {
    /** The product went back on sale. */
    PRODUCT("product_back_in_stock"),

    /** One of the product's options went back on sale. */
    PRODUCT_OPTION("product_option_back_in_stock"),
}
