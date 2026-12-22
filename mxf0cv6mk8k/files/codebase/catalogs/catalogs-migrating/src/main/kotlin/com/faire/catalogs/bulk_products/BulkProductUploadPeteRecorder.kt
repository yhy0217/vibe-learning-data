package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.images.PassPhotoPlan
import com.faire.catalogs.bulk_products.images.UnassignedPhotoReason
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RobotSessionData
import com.faire.events.EventRecorder
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.RecordClientEventRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CancellationException

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)
private const val MAX_UPLOAD_KEY_LENGTH = 255

/**
 * Keeps backend upload outcomes comparable across both uploader implementations and across experiment arms.
 * Callers decide when an outcome is final and eligible to record. Ordinary delivery failures do not fail
 * the upload, but cancellation and JVM errors propagate.
 */
@Singleton
class BulkProductUploadPeteRecorder @Inject internal constructor(
    private val eventRecorder: EventRecorder,
) {
    fun recordImportRunCreated(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linesheetType: LinesheetConfigType,
        importType: ImportType,
        photosBeforeRun: Boolean,
        llmXpEnabled: Boolean,
    ) {
        record(brandToken, runToken, "bulk_product_upload-import_run_created-success") {
            listOf(linesheetType.name, importType.name, photosBeforeRun.toString(), llmXpEnabled.toString())
        }
    }

    fun recordImportRunMappingSuccess(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linesheetType: LinesheetConfigType,
        photosCopiedCount: Int,
        photosFailedCount: Int,
        photosLeftOutCount: Int,
        llmXpEnabled: Boolean,
    ) {
        record(brandToken, runToken, "bulk_product_upload-import_run_mapping-success") {
            listOf(
                linesheetType.name,
                photosCopiedCount.toString(),
                photosFailedCount.toString(),
                photosLeftOutCount.toString(),
                llmXpEnabled.toString(),
            )
        }
    }

    fun recordImportRunMappingError(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linesheetType: LinesheetConfigType,
        reason: LinesheetMapperFailureMetric.Reason,
        llmXpEnabled: Boolean,
    ) {
        record(brandToken, runToken, "bulk_product_upload-import_run_mapping-error") {
            listOf(linesheetType.name, reason.name, llmXpEnabled.toString())
        }
    }

    fun recordImportRunCompleted(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linesheetType: LinesheetConfigType,
        importType: ImportType,
        mode: Mode,
        overview: BulkProductImportRunOverview,
        uploadedImageCount: Long,
        llmXpEnabled: Boolean,
    ) {
        record(brandToken, runToken, "bulk_product_upload-import_run_completed-success") {
            listOf(
                linesheetType.name,
                importType.name,
                mode.name,
                (overview.fileIsInvalid == true).toString(),
                (overview.productsCreatedCount ?: 0L).toString(),
                (overview.productsDraftCreatedCount ?: 0L).toString(),
                (overview.productsUpdatedCount ?: 0L).toString(),
                (overview.productsUnchangedCount ?: 0L).toString(),
                (overview.productsWithErrorsCount ?: 0L).toString(),
                (overview.productsDeletedCount ?: 0L).toString(),
                uploadedImageCount.toString(),
                llmXpEnabled.toString(),
            )
        }
    }

    /**
     * The batch operation lets the experiment readout join the plan and its misses to formula resolution even when
     * a run repeats the same pass mode. Delivery failures are handled per event.
     */
    fun recordPlannedPass(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        passMode: Mode,
        photoCount: Int,
        plan: PassPhotoPlan.Resolved,
    ) {
        recordPhotoPlan(
            brandToken = brandToken,
            runToken = runToken,
            batchOperationToken = batchOperationToken,
            passMode = passMode,
            photoCount = photoCount,
            assignedCount = plan.assignedPhotoCount,
            assignedByRule = plan.assignedByRule,
            unassignedCount = plan.unassigned.size,
            unassignedByReason = plan.unassigned.groupingBy { it.reason.name }.eachCount(),
        )
        for (photo in plan.unassigned) {
            recordUnmatchedPhoto(
                brandToken = brandToken,
                runToken = runToken,
                batchOperationToken = batchOperationToken,
                passMode = passMode,
                uploadKey = photo.key,
                reason = photo.reason,
                candidateCount = photo.candidateCount,
            )
        }
    }

    /** Use `MATCHER:TIER` keys in [assignedByRule] so the readout can separate confidence tiers for each matcher. */
    fun recordPhotoPlan(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        passMode: Mode,
        photoCount: Int,
        assignedCount: Int,
        assignedByRule: Map<String, Int>,
        unassignedCount: Int,
        unassignedByReason: Map<String, Int>,
    ) {
        record(brandToken, runToken, "bulk_product_upload-photo_plan-success") {
            listOf(
                passMode.name,
                photoCount.toString(),
                assignedCount.toString(),
                assignedByRule.toPeteCountPairs(),
                unassignedCount.toString(),
                unassignedByReason.toPeteCountPairs(),
                batchOperationToken.id,
            )
        }
    }

    fun recordUnmatchedPhoto(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        passMode: Mode,
        uploadKey: String,
        reason: UnassignedPhotoReason,
        candidateCount: Int,
    ) {
        // A delivery exception can contain the event payload, including the brand's file name.
        record(brandToken, runToken, "bulk_product_upload-unmatched_photo-error", logThrowable = false) {
            listOf(
                batchOperationToken.id,
                passMode.name,
                uploadKey.toPeteUploadKey(),
                reason.name,
                candidateCount.toString(),
            )
        }
    }

    fun recordImageLinks(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        linkCount: Int,
        downloadedCount: Int,
        failedCount: Int,
        failedByReason: Map<String, Int>,
        failedByHost: Map<String, Int>,
        llmXpEnabled: Boolean,
    ) {
        record(brandToken, runToken, "bulk_product_upload-image_links-success") {
            listOf(
                linkCount.toString(),
                downloadedCount.toString(),
                failedCount.toString(),
                failedByReason.toPeteCountPairs(),
                failedByHost.toPeteCountPairs(),
                llmXpEnabled.toString(),
            )
        }
    }

    fun recordImageFormulaCells(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        passMode: Mode,
        formulaCellCount: Int,
        resolvedCount: Int,
    ) {
        record(brandToken, runToken, "bulk_product_upload-image_formula_cells-success") {
            listOf(passMode.name, formulaCellCount.toString(), resolvedCount.toString(), batchOperationToken.id)
        }
    }

    private fun record(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        eventKey: String,
        logThrowable: Boolean = true,
        eventParameters: () -> List<String>,
    ) {
        val failure = try {
            val recorded = eventRecorder.recordPeteEvent(
                sessionData = RobotSessionData(),
                request = RecordClientEventRequest(
                    eventKey = eventKey,
                    // PETE interprets these by position; moving a token changes the meaning of the event.
                    parameterTokens = listOf(brandToken.id, runToken.id) + eventParameters(),
                ),
                clientInitiated = false,
            )
            if (recorded) return

            null
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Exception) {
            expected
        }
        logger.warn(
            message = "Failed to record bulk product upload PETE event",
            metadata = CustomLogDetails.metadata("importRunToken" to runToken.id, "eventKey" to eventKey) +
                (LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            throwable = failure.takeIf { logThrowable },
        )
    }
}

private fun Map<String, Int>.toPeteCountPairs(): String = entries.joinToString(",") { (key, count) -> "$key=$count" }

private fun String.toPeteUploadKey(): String {
    val filtered = filterNot { Character.isISOControl(it) }
    if (filtered.length <= MAX_UPLOAD_KEY_LENGTH) return filtered

    val splitsSurrogatePair = Character.isSurrogatePair(
        filtered[MAX_UPLOAD_KEY_LENGTH - 1],
        filtered[MAX_UPLOAD_KEY_LENGTH],
    )
    return filtered.take(if (splitsSurrogatePair) MAX_UPLOAD_KEY_LENGTH - 1 else MAX_UPLOAD_KEY_LENGTH)
}
