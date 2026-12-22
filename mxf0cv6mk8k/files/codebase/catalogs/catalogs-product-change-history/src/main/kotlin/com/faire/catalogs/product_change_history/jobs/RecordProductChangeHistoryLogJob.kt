package com.faire.catalogs.product_change_history.jobs

import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryRecorder
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryValidationException
import com.faire.catalogs.product_change_history.service.recording.RawProductChangeHistoryEntry
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.proto.data.ProductFieldChange
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_CHANGE_HISTORY)

internal data class RecordProductChangeHistoryLogJob(
    /**
     * The pre-generated token is used as an idempotence key.
     */
    val token: Token<PRODUCT_CHANGE_HISTORY_ENTRY>,
    val entityName: String,
    val entityId: Id<out DbEntity>,
    val columnName: String,
    val fieldType: ProductFieldChange.FieldType,
    val oldValue: Any?,
    val newValue: Any?,
    val changedAt: Long,
    val changeType: ProductFieldChange.ChangeOperation,
    val changeSource: ProductCreationSource?,
    val mdcOp: String?,
    val mdcRop: String?,
    val productToken: Token<PRODUCT>? = null,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RecordProductChangeHistoryLogJobHandler @Inject constructor(
    private val productChangeHistoryEntryRecorder: ProductChangeHistoryEntryRecorder,
) : JobHandler<RecordProductChangeHistoryLogJob> {

    override fun handle(job: RecordProductChangeHistoryLogJob): JobRun {
        val productToken = job.productToken
        if (productToken == null) {
            val message = "Product change history job has no product token"
            logger.warn(message, metadata = mapOf("entityName" to job.entityName, "entityId" to job.entityId.longValue()))

            return JobRun.skip(message)
        }

        try {
            productChangeHistoryEntryRecorder.recordEntry(
                RawProductChangeHistoryEntry(
                    token = job.token,
                    entityTableName = job.entityName,
                    entityId = job.entityId,
                    productToken = productToken,
                    productOptionToken = job.productOptionToken,
                    inventoryLocationToken = job.inventoryLocationToken,
                    fieldName = job.columnName,
                    fieldType = job.fieldType,
                    oldValue = job.oldValue,
                    newValue = job.newValue,
                    changedAt = job.changedAt,
                    changeOperation = job.changeType,
                    changeSource = job.changeSource,
                    mdcOp = job.mdcOp,
                    mdcRop = job.mdcRop,
                ),
            )
        } catch (e: ProductChangeHistoryEntryValidationException) {
            val message = "Product change history validation failed"
            logger.info(message, metadata = mapOf("errors" to e.errors))

            return JobRun.skip(message)
        }

        return JobRun.done()
    }
}
