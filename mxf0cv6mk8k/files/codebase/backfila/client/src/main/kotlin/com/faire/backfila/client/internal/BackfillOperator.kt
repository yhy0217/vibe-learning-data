package com.faire.backfila.client.internal

import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.protos.clientservice.GetNextBatchRangeRequest
import app.cash.backfila.protos.clientservice.GetNextBatchRangeResponse
import app.cash.backfila.protos.clientservice.GetNextBatchRangeResponse.Batch
import app.cash.backfila.protos.clientservice.KeyRange
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import app.cash.backfila.protos.clientservice.RunBatchRequest
import app.cash.backfila.protos.clientservice.RunBatchResponse
import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.backfila.client.BackfilaConfigKey
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BackfillConstants.SETTINGS_MEMENTO_BACKFILL_PARAMETER_KEY
import com.faire.backfila.client.BackfillConstants.SETTINGS_MEMENTO_BACKFILL_PARAMETER_VALUE
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.ForBackfila
import com.faire.backfila.client.PrimaryKeyCursorMapper
import com.faire.backfila.client.RunningInBackfillIndicator
import com.faire.backfila.client.metrics.BackfillRunMetric
import com.faire.backfila.client.metrics.BackfillRunMetric.Labels
import com.faire.backfila.client.throttle.BackfillBatchCheckIn
import com.faire.common.mapToSet
import com.faire.core.env.ConfigVars
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.trace
import com.faire.persistence.DbEntity
import com.faire.persistence.TypedCriteria
import com.google.common.base.Stopwatch
import io.opentracing.Tracer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.hibernate.criterion.Projections
import org.hibernate.criterion.Restrictions.ge
import org.hibernate.criterion.Restrictions.gt
import org.hibernate.criterion.Restrictions.le
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.reflect.jvm.jvmName

private val logger = Logger.getLogger(ProductArea.BACKFILA)

@TagProductArea(ProductArea.BACKFILA)
@Suppress("TmpClassMustHaveNotifyAfterOrNeverNotifyAnnotation")
internal class BackfillOperator<E : DbEntity, Pkey : Any, Param : Any> internal constructor(
    private val tracer: Tracer,
    private val configVars: ConfigVars,
    private val batchCheckIn: BackfillBatchCheckIn,
    override val backfill: Backfill<E, Pkey, Param>,
    primaryKeyCursorMapper: PrimaryKeyCursorMapper,
    @ForBackfila private val executor: ExecutorService,
    private val parametersOperator: BackfilaParametersOperator<Param>,
) : app.cash.backfila.client.spi.BackfillOperator {
    private val primaryKeyAdapter by lazy {
        primaryKeyCursorMapper.adapter(backfill.pkeyClass.java)
    }

    override fun name(): String = backfill.javaClass.toString()

    private fun getAndValidateBackfillConfig(
        request: PrepareBackfillRequest,
    ): BaseBackfillConfig<Param> {
        val expectedParameters = backfill.parameters()
        val requiredParameters = expectedParameters.filter { it.required }.mapToSet { it.name }
        requireRequest(request.parameters.keys.containsAll(requiredParameters)) {
            "Missing required parameters: ${requiredParameters - request.parameters.keys}"
        }

        return BaseBackfillConfig(
            parametersOperator.constructBackfillConfig(request).parameters,
            parametersMap = request.parameters,
            dryRun = request.dry_run,
            range = request.range,
        )
    }

    private fun validateRange(range: KeyRange?) {
        if (range == null) {
            return
        }

        if (range.start != null) {
            primaryKeyAdapter.fromByteString(range.start).onFailure { ex ->
                throw ApiException.badRequest("Start of requested range is invalid: ${ex.message}")
            }
        }

        if (range.end != null) {
            primaryKeyAdapter.fromByteString(range.end).onFailure { ex ->
                throw ApiException.badRequest("End of requested range is invalid: ${ex.message}")
            }
        }
    }

    override fun prepareBackfill(request: PrepareBackfillRequest): PrepareBackfillResponse {
        validateRange(request.range)

        val baseBackfillConfig = getAndValidateBackfillConfig(request)
        val createBackfillConfig = backfill.validate(baseBackfillConfig)

        val partitions = try {
            RunningInBackfillIndicator.setInBackfill(backfill.javaClass.name)
            backfill.partitionProvider(baseBackfillConfig)
                .createForBackfill(backfill, primaryKeyAdapter, request, baseBackfillConfig)
        } finally {
            RunningInBackfillIndicator.clearInBackfill()
        }

        val mementoParameters = mutableMapOf<String, ByteString>()

        // Experiment with adding settings memento when preparing backfills and access them later during 'runBatch' calls
        // Once we verify this works, we'll be using the actual memento available in the action scope
        if (configVars.getBoolean(BackfilaConfigKey.PUT_SETTINGS_MEMENTO_IN_BACKFILL_PARAMETERS)) {
            mementoParameters[SETTINGS_MEMENTO_BACKFILL_PARAMETER_KEY] =
                SETTINGS_MEMENTO_BACKFILL_PARAMETER_VALUE.encodeUtf8()
            logger.info("Inserting settings memento to backfill parameters")
        }

        return PrepareBackfillResponse.Builder()
            .partitions(partitions)
            .parameters(createBackfillConfig.parameters + mementoParameters)
            .build()
    }

    override fun getNextBatchRange(
        request: GetNextBatchRangeRequest,
    ): GetNextBatchRangeResponse {
        require(request.compute_count_limit > 0) { "batch limit must be > 0" }
        if (request.backfill_range.start == null) {
            // This partition never had any data, stop it immediately.
            return GetNextBatchRangeResponse.Builder()
                .batches(listOf())
                .build()
        }

        val stopwatch = Stopwatch.createStarted()
        val batchGenerator = BatchGenerator(request)

        val batches = ArrayList<Batch>()
        while (batches.size < request.compute_count_limit) {
            val batch = try {
                RunningInBackfillIndicator.setInBackfill(backfill.javaClass.name)
                batchGenerator.next() ?: break // No more batches can be computed.
            } finally {
                RunningInBackfillIndicator.clearInBackfill()
            }

            batches.add(batch)

            if (request.compute_time_limit_ms != null
                && stopwatch.elapsed(TimeUnit.MILLISECONDS) > request.compute_time_limit_ms
            ) {
                break
            }
        }

        return GetNextBatchRangeResponse.Builder()
            .batches(batches)
            .build()
    }

    private inner class BatchGenerator constructor(request: GetNextBatchRangeRequest) {
        private val partitionName = request.partition_name
        private val batchSize = request.batch_size
        private val scanSize = request.scan_size
        private val backfillRange = request.backfill_range
        private val config = BackfillConfig(
            parametersOperator.constructBackfillConfig(request).parameters,
            request.parameters,
            request.dry_run,
            request.backfill_id,
        )
        private val partitionProvider = backfill.partitionProvider(config)
        private val boundingRangeStrategy = partitionProvider.boundingRangeStrategy<E, Pkey, Param>()
        private val precomputing = request.precomputing == true

        // Initialized from the request and gets updated as batches are returned.
        private var previousEndKey: Pkey? = request.previous_end_key?.let {
            primaryKeyAdapter.fromByteString(it).getOrThrow()
        }

        private var boundingMax: Pkey? = null

        private fun addBoundingMin(criteria: TypedCriteria<E>) {
            if (previousEndKey != null) {
                criteria.add(gt(backfill.primaryKeyHibernateName(), previousEndKey))
            } else {
                val startPkey = primaryKeyAdapter.fromByteString(backfillRange.start).getOrThrow()
                criteria.add(ge(backfill.primaryKeyHibernateName(), startPkey))
            }
        }

        operator fun next(): Batch? {
            // Scan a big chunk of records to have a reasonable bound for the next query.
            // We find all matching batches in each scan bound to avoid repeating this work.
            if (boundingMax == null) {
                val stopwatch = Stopwatch.createStarted()
                boundingMax = boundingRangeStrategy
                    .computeBoundingRangeMax(
                        backfill,
                        partitionName,
                        previousEndKey,
                        primaryKeyAdapter.fromByteString(backfillRange.start).getOrThrow(),
                        primaryKeyAdapter.fromByteString(backfillRange.end).getOrThrow(),
                        scanSize,
                        primaryKeyAdapter,
                        config,
                    )
                if (boundingMax == null) {
                    logger.info("Bounding range returned no records, done computing batches")
                    return null
                }
                logger.debug {
                    "Computed scan bound for next batch: [$previousEndKey, $boundingMax]. " +
                        "Took $stopwatch"
                }
            }

            class TxResult(val end: Pkey, val batch: Batch)

            val pkeyProperty = backfill.primaryKeyHibernateName()
            val txResult = partitionProvider.transaction(partitionName) { session ->
                val batchEndPkey: Pkey?
                if (precomputing) {
                    // No need to find correct-sized batches, just quickly compute a count.
                    batchEndPkey = null
                } else {
                    // Now that we have a bound, this query can find criteria-matching batches without
                    // becoming a long running query.
                    // Hibernate doesn't support subqueries in FROM, but we can use a limit+offset
                    // to figure out the last id in the batch.
                    // We can't use raw SQL as above because we're working with a backfill-provided Criteria.
                    batchEndPkey = backfill.backfillCriteria(session, config)
                        .offset((batchSize - 1).toInt())
                        .maxResults(1)
                        .orderAsc(pkeyProperty)
                        .add(le(pkeyProperty, boundingMax))
                        .apply {
                            addBoundingMin(this)
                        }
                        .distinctProjectionProperty<Pkey>(pkeyProperty)
                        .uniqueResult()
                }

                val matchingCount: Long?
                val end: Pkey
                if (batchEndPkey == null) {
                    // Less than batchSize matches, so return the end of the scan size and count the matches.
                    matchingCount = backfill.backfillCriteria(session, config)
                        .add(le(pkeyProperty, boundingMax))
                        .apply {
                            addBoundingMin(this)
                        }
                        .countDistinct(pkeyProperty)
                    end = boundingMax!!
                } else {
                    // We got an id, so there's exactly batchSize results.
                    matchingCount = batchSize
                    end = batchEndPkey
                }

                // Get start pkey and scanned record count for this batch.
                val result = session.createCriteria(backfill.entityClass(config))
                    .add(le(pkeyProperty, end))
                    .apply {
                        addBoundingMin(this)
                    }
                    .setProjection<Array<Any?>>(
                        Projections.projectionList()
                            .add(Projections.min(pkeyProperty))
                            .add(Projections.rowCount()),
                    )
                    .uniqueResult()!!
                val start = result[0] as Pkey
                val scannedCount = result[1] as Long

                TxResult(
                    end,
                    Batch.Builder()
                        .batch_range(
                            KeyRange.Builder()
                                .start(primaryKeyAdapter.toByteString(start))
                                .end(primaryKeyAdapter.toByteString(end))
                                .build(),
                        )
                        .scanned_record_count(scannedCount)
                        .matching_record_count(matchingCount ?: 0)
                        .build(),
                )
            }
            if (txResult.end == boundingMax) {
                // Reached the end of this bounding range, null it out so a new one is computed when more
                // batches are requested.
                boundingMax = null
            }
            previousEndKey = txResult.end
            return txResult.batch
        }
    }

    override fun runBatch(request: RunBatchRequest): RunBatchResponse {
        return tracer.trace("backfill.backfillCriteria", backfill.javaClass.name) {
            val config = BackfillConfig(
                parametersOperator.constructBackfillConfig(request).parameters,
                request.parameters,
                request.dry_run,
                request.backfill_id,
            )

            val backoff = batchCheckIn.backoffFor(backfill::class.jvmName, config.backfillId, config.dryRun)

            val pkeys = backfill.partitionProvider(config).transaction(request.partition_name) { session ->
                val min = primaryKeyAdapter.fromByteString(request.batch_range.start).getOrThrow()
                val max = primaryKeyAdapter.fromByteString(request.batch_range.end).getOrThrow()
                val pkeyProperty = backfill.primaryKeyHibernateName()

                try {
                    RunningInBackfillIndicator.setInBackfill(backfill.javaClass.name)
                    backfill.backfillCriteria(session, config)
                        .add(ge(pkeyProperty, min))
                        .add(le(pkeyProperty, max))
                        .orderAsc(pkeyProperty)
                        .distinctProjectionProperty<Pkey>(pkeyProperty)
                        .list()
                } finally {
                    RunningInBackfillIndicator.clearInBackfill()
                }
            }

            BackfillRunMetric.record(
                pkeys.size,
                Labels.BACKFILL_ID withValue config.backfillId,
                Labels.RESOURCE_NAME withValue backfill.javaClass.name,
                Labels.RUN withValue if (config.dryRun) BackfillRunMetric.Run.DRY_RUN else BackfillRunMetric.Run.WET_RUN,
            )

            // Run on a fresh thread to avoid passing any thread local context.
            // Backfills should not depend on any implementation detail from how the backfila setup was performed.
            try {
                executor.submit {
                    RunningInBackfillIndicator.setInBackfill(backfill.javaClass.name)
                    try {
                        backfill.runBatch(pkeys, config)
                    } finally {
                        RunningInBackfillIndicator.clearInBackfill()
                    }
                }.get()
            } catch (ee: ExecutionException) {
                throw ee.cause ?: ee
            }

            return@trace RunBatchResponse.Builder()
                .backoff_ms(backoff?.toMillis())
                .build()
        }
    }
}
