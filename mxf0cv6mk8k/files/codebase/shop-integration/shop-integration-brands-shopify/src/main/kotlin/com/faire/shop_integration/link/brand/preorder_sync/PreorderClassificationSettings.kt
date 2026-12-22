package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.DbBrandLink

/**
 * The parts of a brand's preorder sync settings that change how its variants are classified: the sync mode, and
 * each selected signal source with its normalized keywords. `OTHER` is left out because it never matches.
 */
internal data class PreorderClassificationSettings(
    val preorderProductSyncMode: PreorderProductSyncMode,
    val compactKeywordsBySignalSource: Map<PreorderSignalSource, Set<String>>,
) {
    val classifiesPreorders: Boolean
        get() = preorderProductSyncMode == PreorderProductSyncMode.SYNC_AS_PREORDER

    val usesSellingPlans: Boolean
        get() = classifiesPreorders && PreorderSignalSource.PREORDER_APP in compactKeywordsBySignalSource

    companion object {
        /**
         * Whether a settings save changes how the brand's variants are classified while it syncs preorders as
         * preorders.
         */
        fun shouldRefreshPreorderClassifications(
            before: PreorderClassificationSettings?,
            after: PreorderClassificationSettings?,
        ): Boolean {
            return after?.classifiesPreorders == true && before != after
        }

        fun shouldPullAllSellingPlanGroups(
            before: PreorderClassificationSettings?,
            after: PreorderClassificationSettings?,
        ): Boolean {
            return after?.usesSellingPlans == true && before?.usesSellingPlans != true && before != after
        }

        fun read(session: ReadSession, brandLinkId: Id<DbBrandLink>): PreorderClassificationSettings? {
            val dbPreorderSyncSetting = BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, brandLinkId)
                ?: return null
            return PreorderClassificationSettings(
                preorderProductSyncMode = dbPreorderSyncSetting.preorderProductSyncMode,
                compactKeywordsBySignalSource = PreorderSignalSourceKeywordsLoader
                    .load(session, dbPreorderSyncSetting.id)
                    .filterKeys { it != PreorderSignalSource.OTHER }
                    .mapValues { (_, keywords) -> keywords.compactKeywords },
            )
        }
    }
}
