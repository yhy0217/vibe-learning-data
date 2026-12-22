package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowFallback
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadlineRule

/**
 * Everything the date resolver reads for one product. [productOptions] holds only product options classified as
 * preorders, each carrying every preorder signal field. [brandPreorderKeywords] are the brand's keywords from every
 * keyword source; they count as ship date keywords. [brandLocale] is the brand's country and its shop's language, which
 * decide how numeric dates such as 03/04/2027 are read. [orderDeadlineRule] gives the order deadline of any ship window
 * whose text has none.
 */
internal data class PreorderDateResolverInput(
    val productOptions: List<ProductOptionDateSourceFields>,
    val brandPreorderKeywords: PreorderKeywords,
    val brandLocale: BrandLocale,
    val missingShipWindowFallback: PreorderMissingShipWindowFallback,
    val orderDeadlineRule: PreorderOrderDeadlineRule,
)
