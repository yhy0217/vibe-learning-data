package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyPreorderClassificationService @Inject constructor(
    private val signalFieldsBuilder: PreorderSignalFieldsBuilder,
    private val enabledPreorderSyncSettingFinder: EnabledPreorderSyncSettingFinder,
) {
    /**
     * Returns null, skipping classification, when preorder sync does not run for the brand; see
     * [EnabledPreorderSyncSettingFinder].
     *
     * Call in the session that already loaded [dbPosProduct]'s options and their variations. In a fresh session the
     * options' lazy one-to-one extensions cost about three extra queries per option.
     */
    fun classifyPosProductOptions(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosProduct: DbPosProduct,
    ): PreorderPosProductOptionClassification? {
        val dbPreorderSyncSetting = enabledPreorderSyncSettingFinder.findEnabledSetting(session, dbBrandLink) ?: return null
        return classifyPosProductOptions(
            keywordsBySignalSource = PreorderSignalSourceKeywordsLoader.load(session, dbPreorderSyncSetting.id),
            signalFields = signalFieldsBuilder.build(session, dbPosProduct),
            sellingPlanMatchHandling = dbPreorderSyncSetting.sellingPlanMatchHandling,
        )
    }

    /**
     * For callers that already loaded the keywords and signal fields to reuse them elsewhere. A brand with no answer
     * for [sellingPlanMatchHandling] is treated as [SellingPlanMatchHandling.CONVERT_TO_PREORDER].
     */
    fun classifyPosProductOptions(
        keywordsBySignalSource: Map<PreorderSignalSource, PreorderKeywords>,
        signalFields: ProductPreorderSignalFields,
        sellingPlanMatchHandling: SellingPlanMatchHandling?,
    ): PreorderPosProductOptionClassification {
        val classifications = ShopifyPreorderVariantClassifier.classify(
            PreorderClassificationInput(
                keywordsBySignalSource = keywordsBySignalSource,
                signalFields = signalFields,
            ),
        )
        PreorderClassificationMetricsRecorder.record(keywordsBySignalSource.keys, classifications)
        val preorderClassifications = classifications.filter { it.isPreorder }
        val reviewsSellingPlanOnlyMatches = sellingPlanMatchHandling == SellingPlanMatchHandling.FLAG_FOR_REVIEW
        return PreorderPosProductOptionClassification(
            preorderPosProductOptionIds = preorderClassifications.mapToSet { it.posProductOptionId },
            reviewOnlyPosProductOptionIds = preorderClassifications
                .filter { reviewsSellingPlanOnlyMatches && it.matchesOnlySellingPlan }
                .mapToSet { it.posProductOptionId },
        )
    }

    /**
     * Returns the brand's selected, undeleted signal sources, or an empty set when classification is off for the brand.
     */
    fun findSelectedSignalSources(session: ReadSession, dbBrandLink: DbBrandLink): Set<PreorderSignalSource> {
        val dbPreorderSyncSetting = enabledPreorderSyncSettingFinder.findEnabledSetting(session, dbBrandLink) ?: return setOf()
        return BrandLinkPreorderSignalSourceQueries.findBySettingId(session, dbPreorderSyncSetting.id).mapToSet { it.source }
    }
}
