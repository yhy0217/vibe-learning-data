package com.faire.shipping.ecl

import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.session.SessionDataProvider
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.ecl.EntityChangeLogOperation
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.SHIPPING_ENTITY_CHANGE_LOG
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private const val MAX_VALUE_LENGTH = 4096

@Singleton
internal class ShippingEntityChangeLogKinesisRecorder @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
) : EntityChangeLogKinesisRecorder, BatchedKinesisFirehoseRecorder<ShippingEntityChangeLog>(
    DeliveryStreamName.withProduction(SHIPPING_ENTITY_CHANGE_LOG),
) {
    override fun postKinesisRecord(
        id: String,
        entityId: Id<out DbEntity>,
        entityKey: String?,
        entityVersion: Long?,
        tableName: String,
        columnName: String,
        operation: EntityChangeLogOperation,
        oldValue: String?,
        newValue: String?,
        changedAt: Instant,
        mdcOp: String?,
    ) {
        val sessionData = sessionDataProvider.get()
        addRecord(
            ShippingEntityChangeLog(
                id = id,
                tableName = tableName,
                columnName = columnName,
                operation = operation,
                oldValue = oldValue,
                newValue = newValue,
                entityId = entityId,
                entityKey = entityKey,
                entityVersion = entityVersion,
                changedAt = changedAt,
                mdcOp = mdcOp,
                userId = sessionData?.userId,
                userSessionId = sessionData?.userSessionId?.id,
                visitId = sessionData?.visitId,
                sessionToken = sessionData?.userSessionToken?.id,
            ),
        )
    }
}

internal class ShippingEntityChangeLog(
    /** A unique id for the record. */
    val id: String,
    val tableName: String,
    /** The value of [columnName] is actually the name of field in the code, NOT the database column name */
    val columnName: String,
    val operation: EntityChangeLogOperation,
    oldValue: String?,
    newValue: String?,
    val entityId: Id<out DbEntity>,
    val entityKey: String?,
    val entityVersion: Long?,
    val changedAt: Instant,
    val mdcOp: String?,
    val userId: Id<*>?,
    val userSessionId: Long?,
    val visitId: String?,
    val sessionToken: String?,
) : KinesisRecord {
    val oldValue: String? = oldValue?.take(MAX_VALUE_LENGTH)
    val newValue: String? = newValue?.take(MAX_VALUE_LENGTH)
}
