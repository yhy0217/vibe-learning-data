package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Url
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)
private const val COLUMN_DELIMITER = ","
private const val HEADER_FIRST_COLUMN = "token"

internal data class EntityResolutionS3CsvBackfillParameters(
    @Description("S3 link to the CSV file, for example s3://bucket/path/file.csv")
    val s3FileLink: String,
)

internal sealed interface EntityResolutionCsvParseResult<out T> {
    data class Parsed<T>(val row: T) : EntityResolutionCsvParseResult<T>
    data class Rejected(val reason: Enum<*>) : EntityResolutionCsvParseResult<Nothing>
}

internal abstract class EntityResolutionS3CsvBackfill<T, P : Any>(
    private val transactor: Transactor,
    private val parseColumns: (List<String>) -> EntityResolutionCsvParseResult<T>,
) : S3DatasourceBackfill<String, EntityResolutionS3CsvBackfillParameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun validate(config: PrepareBackfillConfig<EntityResolutionS3CsvBackfillParameters>) {
        val s3Url = s3Url(config)
        require(s3Url.bucketName.isNotBlank() && s3Url.objectKey.isNotBlank()) {
            "s3FileLink must look like s3://bucket/path/file.csv"
        }
    }

    override fun getBucket(config: PrepareBackfillConfig<EntityResolutionS3CsvBackfillParameters>): String =
        s3Url(config).bucketName

    override fun getPrefix(config: PrepareBackfillConfig<EntityResolutionS3CsvBackfillParameters>): String =
        s3Url(config).objectKey

    final override fun runOne(record: String, config: BackfillConfig<EntityResolutionS3CsvBackfillParameters>) {
        if (record.isBlank()) return
        val columns = record.split(COLUMN_DELIMITER).map { it.trim() }
        if (columns.first() == HEADER_FIRST_COLUMN) return

        when (val parseResult = parseColumns(columns)) {
            is EntityResolutionCsvParseResult.Rejected -> logger.warn(
                "${javaClass.simpleName}: skipping malformed line",
                mapOf("reason" to parseResult.reason.name, "line" to record),
            )
            is EntityResolutionCsvParseResult.Parsed -> load(parseResult.row, config.dryRun)
        }
    }

    private fun load(row: T, dryRun: Boolean) {
        if (dryRun) {
            transactor.callPrimaryReadOnly { session -> findParent(session, row) }
            return
        }
        transactor.callPrimary { session ->
            val parent = findParent(session, row) ?: return@callPrimary
            insert(session, row, parent)
        }
    }

    protected abstract fun findParent(session: ReadSession, row: T): P?

    protected abstract fun insert(session: WriteSession, row: T, parent: P)

    protected fun skip(message: String, details: Map<String, String>, warn: Boolean = false): P? {
        val fullMessage = "${javaClass.simpleName}: $message"
        if (warn) logger.warn(fullMessage, details) else logger.info(fullMessage, details)
        return null
    }

    private fun s3Url(config: PrepareBackfillConfig<EntityResolutionS3CsvBackfillParameters>): S3Url =
        S3Url.parse(config.parameters.s3FileLink.trim())
}
