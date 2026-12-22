package com.faire.core.event

import app.cash.backfila.client.Description
import com.faire.api.requireRequest
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.Transactor
import com.faire.persistence.entity_backfill.AbstractConfigurableEntityBackfillParameters
import com.faire.persistence.entity_backfill.ConfigurableEntityBackfill
import jakarta.inject.Inject
import kotlin.reflect.full.isSubclassOf

internal class PublishableEntityBackfillParameters(
    @Description(
        "The fully qualified name of the entity on the source service (e.g. `com.faire.persistence.DbTestEntity`)",
    )
    override val entityClass: String,
    @Description("A SQL string filtering down the entity set (e.g. `name=Jeff`)")
    override val entityFilter: String? = null,
    @Description(
        "A more SQL-like field to filter entity set. Currently only supports AND of simple clauses " +
            "(e.g. `name=Jeff AND age=30`)",
    )
    override val sqlFilter: String? = null,
    @Description(
        "Recipient service name (e.g., `ads-server-web`). " +
            "Use `ALL_SERVICES_UNSAFE` to publish to all services (WARNING: can overwhelm downstream consumers).",
    )
    val targetServiceName: String,
    @Description(PublishableEntityBackfillConstants.EXCLUDED_CONSUMER_NAMES_DESCRIPTION)
    val excludedConsumerNames: String? = null,
) : AbstractConfigurableEntityBackfillParameters(
    entityClass,
    entityFilter,
    sqlFilter,
) {
    companion object {
        /**
         * Use this value for [targetServiceName] to publish events to all services. This will send
         * events to the global event stream rather than targeting a specific service via RPC.
         *
         * WARNING: Publishing to all services can overwhelm downstream consumers if the table is large.
         * Consider using a specific service name instead, or ensure you have appropriate batch sizes
         * and sleep intervals configured.
         */
        const val ALL_SERVICES_UNSAFE = PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
    }
}

/**
 * Constants for [PublishableEntityBackfill] and related backfills.
 */
object PublishableEntityBackfillConstants {
    /**
     * Use this value for `targetServiceName` to publish events to all services. This will send
     * events to the global event stream rather than targeting a specific service via RPC.
     *
     * WARNING: Publishing to all services can overwhelm downstream consumers if the table is large.
     * Consider using a specific service name instead, or ensure you have appropriate batch sizes
     * and sleep intervals configured.
     */
    const val ALL_SERVICES_UNSAFE = "ALL_SERVICES_UNSAFE"

    internal const val EXCLUDED_CONSUMER_NAMES_DESCRIPTION =
        "Comma-separated consumer names on the target service to skip (simple class name or FQN). " +
            "Cannot be used with ALL_SERVICES_UNSAFE."
}

@TagProductArea(ProductArea.EVENTS)
/**
 * This is for any service which needs to backfill any [PublishableEntity] class to other services(s).
 * It won't run regularly, but it should be kept so that it can be used as needed.
 * Make sure to filter out soft-deleted entities as they aren't maintained and often have invalid data.
 *
 * You must run this _on_ the source service and specify the target service as the parameter.
 * Use [ALL_SERVICES_UNSAFE] to publish to all services (WARNING: can overwhelm downstream consumers).
 *
 * Dry-run is not supported because it would not provide useful validation. Run the backfill in
 * wet-run mode with a small batch size to verify behavior before running at scale.
 */
@NeverNotify
internal class PublishableEntityBackfill @Inject constructor(
    private val transactor: Transactor,
    private val multiTransactorUtil: MultiTransactorUtil,
    private val wireAdapter: WireAdapter,
    private val publishableEntityEventSubmitter: PublishableEntityEventSubmitter,
) : ConfigurableEntityBackfill<PublishableEntityBackfillParameters>(transactor) {
    override fun transactor(config: BaseBackfillConfig<PublishableEntityBackfillParameters>): Transactor =
        PublishableEntityBackfillTransactorResolver.resolve(multiTransactorUtil, transactor, entityClass(config))

    override fun validate(config: BaseBackfillConfig<PublishableEntityBackfillParameters>): CreateBackfillConfig {
        val clazz = entityClass(config).kotlin
        requireRequest(clazz.isSubclassOf(PublishableEntity::class)) { "${clazz.simpleName} is not a PublishableEntity" }
        PublishableEntityBackfillTransactorResolver.requireMapped(transactor(config), entityClass(config))
        requireRequest(config.parameters.targetServiceName.isNotBlank()) {
            "targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services."
        }
        requireRequest(!config.dryRun) {
            "Dry-run is not supported for PublishableEntityBackfill. Run in wet-run mode with a small batch size " +
                "to verify behavior before running at scale."
        }
        BackfillExcludedConsumerNamesParser.parseForTarget(
            raw = config.parameters.excludedConsumerNames,
            targetServiceName = config.parameters.targetServiceName,
        )

        return super.validate(config)
    }

    override fun runBatch(keys: List<Id<DbEntity>>, config: BackfillConfig<PublishableEntityBackfillParameters>) {
        val events = transactor(config).callReplicaReadOnly { session ->
            session.createCriteria(entityClass(config))
                .addIn("id", keys)
                .list()
                .asSequence()
                .map { (it as PublishableEntity<Event>).getEvent(wireAdapter) }
                .toList()
        }

        val targetService = config.parameters.targetServiceName.takeUnless { it == ALL_SERVICES_UNSAFE }
        val excludedConsumerNames = BackfillExcludedConsumerNamesParser.parseForTarget(
            raw = config.parameters.excludedConsumerNames,
            targetServiceName = config.parameters.targetServiceName,
        )
        publishableEntityEventSubmitter.publishEventsToService(
            serviceName = targetService,
            events = events,
            excludedConsumerNames = excludedConsumerNames,
        )
    }
}
