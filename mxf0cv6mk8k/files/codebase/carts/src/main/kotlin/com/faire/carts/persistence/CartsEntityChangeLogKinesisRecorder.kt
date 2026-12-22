package com.faire.carts.persistence

import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.session.SessionDataProvider
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.ecl.EntityChangeLogOperation
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.CARTS_ENTITY_CHANGE_LOG
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private const val MAX_VALUE_LENGTH = 4096

@Singleton
internal class CartsEntityChangeLogKinesisRecorder @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
) : EntityChangeLogKinesisRecorder, BatchedKinesisFirehoseRecorder<CartsEntityChangeLog>(
    DeliveryStreamName.withProduction(CARTS_ENTITY_CHANGE_LOG),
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
            CartsEntityChangeLog(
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
                userId = null, // Not supported in JWT
                userSessionId = null, // Not supported in JWT
                userToken = sessionData?.userToken?.id,
                visitId = sessionData?.visitId,
                sesionToken = sessionData?.userSessionToken?.id,
            ),
        )
    }
}

internal class CartsEntityChangeLog(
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
    @Deprecated("Use userToken")
    val userId: Id<*>?,
    @Deprecated("Use userToken or sessionToken")
    val userSessionId: Long?,
    val userToken: String?,
    val visitId: String?,
    val sesionToken: String?,
    // Backend's ECL also has `val apiPartnerId: Id<DbApiPartner>?,` which we don't need or support right now
) : KinesisRecord {
    private val oldValue: String?
    private val newValue: String?

    init {
        this.oldValue = oldValue?.take(MAX_VALUE_LENGTH)
        this.newValue = newValue?.take(MAX_VALUE_LENGTH)
    }
}
