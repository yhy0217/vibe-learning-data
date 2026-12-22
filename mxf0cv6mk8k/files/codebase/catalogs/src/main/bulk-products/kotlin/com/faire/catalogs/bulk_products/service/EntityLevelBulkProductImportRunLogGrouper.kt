package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.SavedRowNotesAttacher
import com.faire.common.nullIfBlank
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.Product.LifecycleState

internal object EntityLevelBulkProductImportRunLogGrouper {
    fun getGroupedBulkProductImportRunLogs(
        entityLevelBulkProductImportRunLogIterator: Iterator<List<EntityLevelBulkProductImportRunLog>>,
        keepErrorsPerProduct: Boolean = false,
    ): List<GroupedBulkProductImportRunLog> {
        return groupEntityLevelBulkProductImportRunLogs(
            entityLevelBulkProductImportRunLogIterator,
            keepErrorsPerProduct,
        ).map { entityLog ->
            convertGroupedLogDataToGroupedBulkProductImportRunLog(entityLog)
        }
    }

    private fun groupEntityLevelBulkProductImportRunLogs(
        entityLevelBulkProductImportRunLogIterator: Iterator<List<EntityLevelBulkProductImportRunLog>>,
        keepErrorsPerProduct: Boolean,
    ): List<GroupedLogData> {
        val orderedRunLogs = mutableListOf<GroupedLogData>()
        // map from key -> index in orderedRunLogs corresponding to last group added for the key
        // There might be more than one groupData for a key because using the key alone we cannot determine whether
        // there are other lines in between.
        val groupedRunLogs = mutableMapOf<GroupedLogMapKey, Int>()

        val entityLogs = SavedRowNotesAttacher.attachNotesToSavedRows(
            entityLevelBulkProductImportRunLogIterator.asSequence().flatten().toList(),
        )

        for (log in entityLogs) {
            val logKey = keyOf(log, keepErrorsPerProduct)
            val previousGroupIndex = groupedRunLogs[logKey]
            val previousGroup = previousGroupIndex?.let { orderedRunLogs[it] }
            // Check if statuses match previous logs and are consecutive
            // Our row number must either match or be off by one otherwise there is a row in the middle
            if (previousGroup != null && isSameGroup(previousGroup, log)) {
                // If we have matching statuses but don't have matching names we need to check if the logs are errors
                if (!keepErrorsPerProduct && shouldGroupErrorLogs(previousGroup, log)) {
                    previousGroup.productName = ""
                    previousGroup.productToken = ""
                    previousGroup.productLifecycleState = null
                }

                // This means all of the values are the same, so the last row number in the group
                previousGroup.rowNumberEnd = log.rowNumber!!
                previousGroup.issues.addAll(log.issues)
            } else {
                orderedRunLogs.add(runLogToSingleGroupedLog(log))
                groupedRunLogs[logKey] = orderedRunLogs.size - 1
            }
        }

        return orderedRunLogs.toList()
    }

    private fun shouldGroupErrorLogs(previousGroup: GroupedLogData, log: EntityLevelBulkProductImportRunLog): Boolean {
        val previousGroupProductName = previousGroup.productName.nullIfBlank()
        val previousGroupProductToken = previousGroup.productToken.nullIfBlank()
        return previousGroup.status == ERROR_INVALID_ROW &&
            (previousGroupProductName != log.productName || previousGroupProductToken != log.productToken)
    }

    private fun runLogToSingleGroupedLog(log: EntityLevelBulkProductImportRunLog): GroupedLogData {
        return GroupedLogData(
            rowNumberStart = log.rowNumber!!,
            rowNumberEnd = log.rowNumber!!,
            productToken = log.productToken ?: "",
            productName = log.productName ?: "",
            status = log.status,
            action = log.action,
            statusMessage = log.statusMessage,
            englishStatusMessage = log.englishStatusMessage,
            issues = log.issues.toMutableSet(),
            productLifecycleState = log.productLifecycleState,
            draftOrigin = log.draftOrigin,
        )
    }

    private fun convertGroupedLogDataToGroupedBulkProductImportRunLog(
        groupedLog: GroupedLogData,
    ): GroupedBulkProductImportRunLog {
        return GroupedBulkProductImportRunLog(
            rowNumberStart = groupedLog.rowNumberStart,
            rowNumberEnd = groupedLog.rowNumberEnd,
            productToken = groupedLog.productToken,
            productName = groupedLog.productName,
            status = groupedLog.status,
            action = groupedLog.action,
            statusMessage = groupedLog.statusMessage,
            englishStatusMessage = groupedLog.englishStatusMessage,
            issues = groupedLog.issues.toList(),
            productLifecycleState = groupedLog.productLifecycleState,
            draftOrigin = groupedLog.draftOrigin,
        )
    }

    private fun keyOf(log: EntityLevelBulkProductImportRunLog, keepErrorsPerProduct: Boolean): GroupedLogMapKey {
        return if (log.status == ERROR_INVALID_ROW && !keepErrorsPerProduct) {
            GroupedLogMapKey(
                status = log.status!!,
                action = log.action,
                statusMessage = log.statusMessage,
                productToken = null,
                productName = null,
                draftOrigin = log.draftOrigin,
            )
        } else {
            GroupedLogMapKey(
                status = log.status!!,
                action = log.action,
                statusMessage = log.statusMessage,
                productToken = log.productToken,
                productName = log.productName,
                draftOrigin = log.draftOrigin,
            )
        }
    }

    private fun isSameGroup(groupedLog: GroupedLogData, log: EntityLevelBulkProductImportRunLog): Boolean {
        return (groupedLog.rowNumberEnd == log.rowNumber || groupedLog.rowNumberEnd == log.rowNumber!! - 1)
            && groupedLog.status == log.status
            && groupedLog.action == log.action
            && groupedLog.draftOrigin == log.draftOrigin
    }

    private class GroupedLogData(
        var rowNumberStart: Int,
        var rowNumberEnd: Int,
        var productToken: String,
        var productName: String,
        var status: BulkProductImportRunLog.ImportStatus?,
        var action: BulkProductImportRunLog.EntityAction?,
        var statusMessage: String?,
        var englishStatusMessage: String?,
        val issues: MutableSet<BulkProductImportIssue>,
        var productLifecycleState: LifecycleState?,
        var draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    )

    private data class GroupedLogMapKey(
        val status: BulkProductImportRunLog.ImportStatus,
        val action: BulkProductImportRunLog.EntityAction?,
        var productToken: String?,
        var productName: String?,
        val statusMessage: String?,
        val draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    )
}
