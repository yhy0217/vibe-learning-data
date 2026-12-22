package com.faire.catalogs.prepack.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.prepack.metrics.PublishPrepacksS3BackfillMetric
import com.faire.catalogs.prepack.metrics.PublishPrepacksS3BackfillMetric.Result
import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.service.ServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREPACKS)

private const val CONTAINS_DELETED_OPTIONS_REASON = "CONTAINS_DELETED_OPTIONS"

@MovedFrom("com.faire.catalogs.prepack.CatalogsPublishPrepacksS3Backfill")
@Singleton
@TagProductArea(ProductArea.PREPACKS)
@NotifyAfter("2026-11-16")
internal class CatalogsPublishPrepacksS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val prepackManager: PrepackManager,
) : S3FileLinesBackfill() {
    override val staticPrefix = FILE_NAME

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        PublishPrepacksS3BackfillMetric.record(publish(record.trim(), config.dryRun), config.dryRun)
    }

    private fun publish(line: String, dryRun: Boolean): Result {
        if (line.isEmpty()) return Result.BLANK_LINE
        if (!line.isValidTokenOf(PREPACK)) {
            logger.warn("Skipping line that is not a prepack token", CustomLogDetails.metadata("line" to line))
            return Result.INVALID_TOKEN
        }
        val token = line.toToken<PREPACK>()

        val request = when (val loaded = transactor.callPrimaryReadOnly { session -> load(session, token) }) {
            is LoadResult.Skip -> return loaded.result
            is LoadResult.Publish -> loaded.request
        }

        val published = try {
            if (dryRun) {
                prepackManager.validatePrepackInternal(request)
                null
            } else {
                prepackManager.bulkUpdatePrepacks(listOf(request)).single()
            }
        } catch (e: ServiceException) {
            warnValidationFailed(token, reasonFor(e))
            return Result.VALIDATION_FAILED
        }

        return when {
            published == null -> {
                logger.info("Dry run: would publish prepack", metadataFor(token))
                Result.PUBLISHED
            }
            published.state != PUBLISHED -> {
                logger.warn(
                    "Prepack was moved out of PUBLISHED while recomputing sale state",
                    metadataFor(token) + CustomLogDetails.metadata("state" to published.state.toString()),
                )
                Result.AUTO_DRAFTED
            }
            else -> Result.PUBLISHED
        }
    }

    private fun load(session: ReadSession, token: Token<PREPACK>): LoadResult {
        val dbPrepack = ProductCollectionQueries.findByTokenOrNull(session, token)
        return when {
            dbPrepack == null -> {
                logger.warn("Skipping prepack that was not found", metadataFor(token))
                LoadResult.Skip(Result.NOT_FOUND)
            }
            dbPrepack.state == PUBLISHED -> LoadResult.Skip(Result.ALREADY_PUBLISHED)
            dbPrepack.state == DELETED -> {
                logger.warn("Skipping deleted prepack", metadataFor(token))
                LoadResult.Skip(Result.SKIPPED_DELETED)
            }
            dbPrepack.items.any { !it.isActive() } -> {
                warnValidationFailed(token, CONTAINS_DELETED_OPTIONS_REASON)
                LoadResult.Skip(Result.VALIDATION_FAILED)
            }
            else -> LoadResult.Publish(toPublishRequest(session, dbPrepack))
        }
    }

    private fun toPublishRequest(session: ReadSession, dbPrepack: DbCatalogProductCollection): ProductCollection {
        return ProductCollection(
            token = dbPrepack.token.id,
            type = ProductCollection.Type.PREPACK,
            brandToken = dbPrepack.brandToken.id,
            state = PUBLISHED,
            items = dbPrepack.items
                .sortedWith(compareBy(nullsLast()) { it.ordering })
                .map { item ->
                    ProductCollectionItem(
                        token = item.token.id,
                        productToken = item.productOption.productToken.id,
                        productOptionToken = item.productOptionToken!!.id,
                        quantity = item.quantity,
                    )
                },
        )
    }

    private fun reasonFor(e: ServiceException): String {
        return (e as? PrepackProductCollectionValidationException)?.type?.name ?: e.javaClass.simpleName
    }

    private fun warnValidationFailed(token: Token<PREPACK>, reason: String) {
        logger.warn(
            "Skipping prepack that failed validation",
            metadataFor(token) + CustomLogDetails.metadata("reason" to reason),
        )
    }

    private fun metadataFor(token: Token<PREPACK>): Map<String, Any> {
        return mapOf(LogMetadataKeys.PREPACK_TOKEN to token.id)
    }

    private sealed interface LoadResult {
        data class Skip(val result: Result) : LoadResult

        data class Publish(val request: ProductCollection) : LoadResult
    }

    companion object {
        const val FILE_NAME = "publish_prepacks_backfill.csv"
    }
}
