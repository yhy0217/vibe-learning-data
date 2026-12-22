package com.faire.pdp.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID
import com.faire.proto.video.ProductVideo
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Dark reads, including Layout's PDP shadow read, return the same videos but record no assignment: the
 * request they mirror already records one.
 */
@Singleton
class StagedProductVideoExperiment @Inject internal constructor(
    private val settings: Settings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun stagedVideosToShow(
        retailerSessionData: RetailerSessionData,
        hasStagedVideos: (importBatchId: String) -> Boolean,
        loadStagedVideos: (importBatchId: String) -> List<ProductVideo>,
    ): List<ProductVideo> {
        val importBatchId = settings.get(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID)
        if (importBatchId.isEmpty()) return listOf()
        if (!hasStagedVideos(importBatchId)) return listOf()

        val isTreatment = if (actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true) {
            settings.get(retailerSessionData, PDP_STAGED_PRODUCT_VIDEO_XP_261113)
        } else {
            settings.getAndRecordAssignment(retailerSessionData, PDP_STAGED_PRODUCT_VIDEO_XP_261113)
        }
        if (!isTreatment) return listOf()

        return loadStagedVideos(importBatchId)
    }
}
