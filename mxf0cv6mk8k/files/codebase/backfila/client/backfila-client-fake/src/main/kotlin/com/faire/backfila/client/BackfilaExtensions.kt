package com.faire.backfila.client

import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.spi.parametersToBytes
import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.BackfillRun
import okio.ByteString
import kotlin.reflect.KClass

fun <T : app.cash.backfila.client.Backfill> Backfila.runBackfilaBackfill(
    kClass: KClass<T>,
    dryRun: Boolean,
    minId: Long?,
    maxId: Long?,
    pageSize: Int?,
    parameters: Map<String, ByteString>,
): BackfillRun<T> {
    val run = if (dryRun) {
        createDryRun(kClass, parameters, minId?.toString(), maxId?.toString())
    } else {
        createWetRun(kClass, parameters, minId?.toString(), maxId?.toString())
    }

    run.batchSize = pageSize?.toLong() ?: 100
    run.execute()

    return run
}

inline fun <reified T : app.cash.backfila.client.Backfill> Backfila.runBackfill(
    dryRun: Boolean = false,
    minId: Long? = null,
    maxId: Long? = null,
    pageSize: Int? = null,
    parameters: Map<String, ByteString> = mapOf(),
): BackfillRun<T> = runBackfilaBackfill(
    kClass = T::class,
    dryRun = dryRun,
    minId = minId,
    maxId = maxId,
    pageSize = pageSize,
    parameters = parameters,
)

inline fun <reified T : Backfill<*, *, P>, P : Any> Backfila.runBackfill(
    params: P,
    dryRun: Boolean = false,
    minId: Long? = null,
    maxId: Long? = null,
    pageSize: Int? = null,
): BackfillRun<T> = runBackfilaBackfill(
    kClass = T::class,
    dryRun = dryRun,
    minId = minId,
    maxId = maxId,
    pageSize = pageSize,
    parameters = parametersToBytes(params),
)

inline fun <reified T : S3DatasourceBackfill<*, P>, P : Any> Backfila.runBackfill(
    params: P,
    dryRun: Boolean = false,
    pageSize: Int? = null,
): BackfillRun<T> = runBackfilaBackfill(
    kClass = T::class,
    dryRun = dryRun,
    minId = null,
    maxId = null,
    pageSize = pageSize,
    parameters = parametersToBytes(params),
)

inline fun <reified T : app.cash.backfila.client.Backfill> Backfila.findLatestRun(): BackfillRun<T>? {
    return try {
        findLatestRun(T::class)
    } catch (e: IllegalStateException) {
        return null
    }
}
