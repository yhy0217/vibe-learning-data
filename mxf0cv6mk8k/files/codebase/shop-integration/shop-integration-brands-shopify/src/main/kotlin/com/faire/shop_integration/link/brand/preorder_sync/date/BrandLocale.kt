package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.address.Country
import com.faire.proto.languages.Language

/** The brand's country and the language its Shopify shop runs in. Either may be unknown. */
internal data class BrandLocale(
    val country: Country?,
    val shopLanguage: Language?,
) {
    companion object {
        val UNKNOWN = BrandLocale(country = null, shopLanguage = null)
    }
}
