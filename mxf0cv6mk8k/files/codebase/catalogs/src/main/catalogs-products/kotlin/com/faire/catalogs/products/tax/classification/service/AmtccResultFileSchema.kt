package com.faire.catalogs.products.tax.classification.service

internal object AmtccResultFileSchema {
    object ProductOptions {
        const val PRODUCT_OPTION_TOKEN = "product_option_token"
        const val RECOMMENDED_AVATAX_CODE = "recommended_avatax_code"
        const val RECOMMENDED_AVATAX_CODE_DESCRIPTION = "recommended_avatax_code_desc"

        val REQUIRED_COLUMNS: Set<String> = setOf(
            PRODUCT_OPTION_TOKEN,
            RECOMMENDED_AVATAX_CODE,
        )
    }
}
