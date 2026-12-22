package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

/**
 * Everything [ShopifyPreorderVariantClassifier] needs to classify one Shopify product's variants.
 *
 * [keywordsBySignalSource] holds only the signal sources the brand enabled, each with its keywords normalized once
 * per brand.
 */
internal data class PreorderClassificationInput(
    val keywordsBySignalSource: Map<PreorderSignalSource, PreorderKeywords>,
    val signalFields: ProductPreorderSignalFields,
)

/**
 * The classification of one variant: every signal source that matched it. The variant is a preorder when at least
 * one source matched.
 */
internal data class VariantPreorderClassification(
    val posProductOptionId: Id<DbPosProductOption>,
    val matchedSignalSources: Set<PreorderSignalSource>,
) {
    val isPreorder: Boolean
        get() = matchedSignalSources.isNotEmpty()

    /** Whether the variant's only match is a preorder selling plan. */
    val matchesOnlySellingPlan: Boolean
        get() = matchedSignalSources == setOf(PreorderSignalSource.PREORDER_APP)
}

/**
 * The preorder variants of one Shopify product. [reviewOnlyPosProductOptionIds] is the subset flagged for review:
 * variants whose only match is a preorder selling plan, for a brand that answered
 * [SellingPlanMatchHandling.FLAG_FOR_REVIEW]. They stay preorders so that their classified options are recorded.
 * Existing Faire options are not pushed preorder fields for them; newly created ones get the fields but start as
 * drafts.
 */
internal data class PreorderPosProductOptionClassification(
    val preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    val reviewOnlyPosProductOptionIds: Set<Id<DbPosProductOption>>,
)
