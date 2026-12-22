package com.faire.core.event

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.env.Env
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import kotlin.reflect.full.isSubclassOf

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * A version of [PublishableEntityBackfill] that reads entity identifiers from an S3 CSV file.
 *
 * You must specify the target service as the parameter.
 * Use [ALL_SERVICES_UNSAFE] to publish to all services (WARNING: can overwhelm downstream consumers).
 *
 * Dry-run is not supported because it would not provide useful validation. Run the backfill in
 * wet-run mode with a small batch size to verify behavior before running at scale.
 */
@Singleton
@NeverNotify
@TagProductArea(ProductArea.EVENTS)
internal class S3SourcedPublishableEntityBackfill @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val env: Env,
    private val publishableEntityEventSubmitter: PublishableEntityEventSubmitter,
) : S3DatasourceBackfill<String, S3PublishableEntityBackfillParameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<S3PublishableEntityBackfillParameters>): String {
        return S3Buckets.getBucket(
            env = env,
            suffix = config.parameters.bucketSuffix,
            region = config.parameters.bucketRegion,
        )
    }

    override fun getPrefix(config: PrepareBackfillConfig<S3PublishableEntityBackfillParameters>): String {
        return config.parameters.identifiersCsv
    }

    override fun validate(config: PrepareBackfillConfig<S3PublishableEntityBackfillParameters>) {
        requireRequest(config.parameters.targetServiceName.isNotBlank()) {
            "targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services."
        }
        requireRequest(!config.dryRun) {
            "Dry-run is not supported for S3SourcedPublishableEntityBackfill. Run in wet-run mode with a small " +
                "batch size to verify behavior before running at scale."
        }

        val entityClass = entityClass(config.parameters)
        val identifierType = computeIdentifierType(entityClass, config.parameters.identifierPath)
        identifierConverter(identifierType)
        BackfillExcludedConsumerNamesParser.parseForTarget(
            raw = config.parameters.excludedConsumerNames,
            targetServiceName = config.parameters.targetServiceName,
        )
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<S3PublishableEntityBackfillParameters>) {
        if (records.isEmpty()) {
            logger.info("No records to process for publishing product backfill")
            return
        }

        val entityClass = entityClass(config.parameters)

        val targetServiceName = config.parameters.targetServiceName.takeUnless { it == ALL_SERVICES_UNSAFE }
        val excludedConsumerNames = BackfillExcludedConsumerNamesParser.parseForTarget(
            raw = config.parameters.excludedConsumerNames,
            targetServiceName = config.parameters.targetServiceName,
        )
        val identifierPath = config.parameters.identifierPath

        val identifierType = computeIdentifierType(entityClass, identifierPath)
        val convertIdentifier = identifierConverter(identifierType)

        val identifiers = records.asSequence()
            .map { convertIdentifier(it) }
            .chunked(50)

        for (chunk in identifiers) {
            logger.info("Processing chunk of identifiers: $chunk")
            val events = transactor.callFor(config) { session ->
                @Suppress("BanLegacyTypedCriteriaQueries") // Can not use type-safety here.
                session.createCriteria(entityClass)
                    .addIn(identifierPath, chunk)
                    .list()
                    .asSequence()
                    .map { (it as PublishableEntity<Event>).getEvent(wireAdapter) }
                    .toList()
            }

            publishableEntityEventSubmitter.publishEventsToService(
                serviceName = targetServiceName,
                events = events,
                excludedConsumerNames = excludedConsumerNames,
            )
        }
    }

    private fun computeIdentifierType(
        entityClass: Class<*>,
        identifierPath: String,
    ): Class<*> {
        val pathParts = identifierPath.split(".")
        return pathParts.fold(entityClass) { clazz, part ->
            clazz.declaredFields.singleOrNull {
                it.name == part || it.getAnnotation(Column::class.java)?.name == part
            }?.type
                ?: throw badRequest("Identifier path $identifierPath not found in entity class ${entityClass.name}")
        }
    }

    /**
     * Returns a function that converts a raw S3 record into the value used to query [identifierType].
     *
     * Throws immediately for unsupported identifier types, so calling this from [validate] with no
     * records rejects unsupported types at backfill creation, before [runBatch] ever runs.
     */
    private fun identifierConverter(identifierType: Class<*>): (String) -> Any {
        return when (identifierType) {
            String::class.java -> { identifier -> identifier }
            Token::class.java -> { identifier -> identifier.toToken<Any>() }
            Long::class.java -> { identifier -> identifier.toLong() }
            Int::class.java -> { identifier -> identifier.toInt() }
            Id::class.java -> { identifier -> Id.of<DbEntity>(identifier) }
            Enum::class.java -> { identifier ->
                identifierType.enumConstants.singleOrNull { it.name == identifier }
                    ?: throw badRequest("Enum $identifier not found in ${identifierType.name}")
            }
            else -> throw badRequest("Unsupported identifier type $identifierType")
        }
    }

    private fun entityClass(parameters: S3PublishableEntityBackfillParameters): Class<DbEntity> {
        val entityClassParam = parameters.entityClass
        val clazz = try {
            Class.forName(entityClassParam)
        } catch (e: ClassNotFoundException) {
            throw badRequest("$entityClassParam not found")
        }
        requireRequest(clazz.kotlin.isSubclassOf(DbEntity::class)) { "${clazz.simpleName} is not a DbEntity" }
        requireRequest(clazz.kotlin.isSubclassOf(PublishableEntity::class)) {
            "${clazz.simpleName} is not a PublishableEntity"
        }

        @Suppress("UNCHECKED_CAST")
        return clazz as Class<DbEntity>
    }
}

data class S3PublishableEntityBackfillParameters(
    @Description(
        "The fully qualified name of the entity on the source service (e.g. `com.faire.persistence.DbTestEntity`)",
    )
    val entityClass: String,
    @Description("s3 bucket name (default: `temp-deleted-after-30-days`)")
    val bucketSuffix: String = "temp-deleted-after-30-days",
    @Description("s3 bucket region (default: `us-east-1`)")
    val bucketRegion: String = "us-east-1",
    @Description("Path to an S3 csv file with identifiers, separated by newlines, i.e. tokens")
    val identifiersCsv: String,
    @Description("Identifier property name on the provided DbEntity (default: token)")
    val identifierPath: String = "token",
    @Description(
        "Recipient service name (e.g., `ads-server-worker`). " +
            "Use `ALL_SERVICES_UNSAFE` to publish to all services (WARNING: can overwhelm downstream consumers).",
    )
    val targetServiceName: String,
    @Description(
        "Whether to use the replica database for reading entities. " +
            "For crdb-based databases, use `false`. (default: true)",
    )
    val useReplica: Boolean = true,
    @Description(PublishableEntityBackfillConstants.EXCLUDED_CONSUMER_NAMES_DESCRIPTION)
    val excludedConsumerNames: String? = null,
)

private fun <R> Transactor.callFor(
    config: BackfillConfig<S3PublishableEntityBackfillParameters>,
    block: KReadOnlySessionCall<R>,
): R {
    return if (config.parameters.useReplica) {
        callReplicaReadOnly(block)
    } else {
        callPrimaryReadOnly(block = block)
    }
}
