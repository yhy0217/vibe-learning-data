package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

/**
 * Every field of one Shopify product that can mark it or its variants as preorders or carry their preorder dates,
 * read by both classification and date resolution.
 */
internal data class ProductPreorderSignalFields(
    val title: String?,
    val descriptionHtml: String?,
    val tags: Set<String>,
    val templateSuffix: String?,
    val variants: List<VariantPreorderSignalFields>,
)

/**
 * Fields of one Shopify variant that can mark it as a preorder or carry its preorder dates.
 * [preorderSellingPlans] are the undeleted preorder plans of the variant's undeleted selling plan groups.
 */
internal data class VariantPreorderSignalFields(
    val posProductOptionId: Id<DbPosProductOption>,
    val optionValues: List<String>,
    val preorderSellingPlans: List<PreorderSellingPlan>,
)
