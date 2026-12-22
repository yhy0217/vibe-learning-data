package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.address.Country
import com.faire.localization.fromIsoTwoLetter
import com.faire.proto.languages.Language
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale

internal object ShopifyBrandLocaleResolver {
    /**
     * [brandCountryCode] is an ISO 3166 alpha-2 or alpha-3 code. [shopLocale] is the Shopify shop's primary locale,
     * which can carry a region (`fr-CA`); only its language counts.
     */
    fun resolve(brandCountryCode: String?, shopLocale: String?): BrandLocale {
        return BrandLocale(
            country = Country.fromIsoCode(brandCountryCode),
            shopLanguage = shopLocale?.substringBefore('-')?.let { Language.fromIsoTwoLetter(it) },
        )
    }
}
