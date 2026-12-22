package com.faire.core.event

import app.cash.backfila.client.Description
import com.faire.api.requireRequest
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.common.Token
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.Transactor
import com.faire.persistence.entity_backfill.AbstractConfigurableEntityBackfillParameters
import com.faire.persistence.entity_backfill.ConfigurableExposedEntityBackfill
import jakarta.inject.Inject
import kotlin.reflect.full.isSubclassOf

internal class ExposedPublishableEntityBackfillParameters(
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
    @Description(
        "SQL column name of the token primary key when it is not `token` (e.g. `brand_token`). " +
            "Used only when computing native-SQL batch ranges. Leave empty when the column is named `token`.",
    )
    val primaryKeyColumnOverride: String? = null,
    @Description(PublishableEntityBackfillConstants.EXCLUDED_CONSUMER_NAMES_DESCRIPTION)
    val excludedConsumerNames: String? = null,
) : AbstractConfigurableEntityBackfillParameters(
    entityClass,
    entityFilter,
    sqlFilter,
)

private val SQL_COLUMN_NAME_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

@TagProductArea(ProductArea.EVENTS)
/**
 * This is a version of [PublishableEntityBackfill] that works for tables with token as the primary key.
 *
 * You must specify the target service as the parameter.
 * Use [ALL_SERVICES_UNSAFE] to publish to all services (WARNING: can overwhelm downstream consumers).
 *
 * If the token Hibernate property is mapped to a SQL column other than `token`, set
 * [ExposedPublishableEntityBackfillParameters.primaryKeyColumnOverride] to that column name so
 * native-SQL batch range computation uses the real column. Hibernate lookups still use `token`.
 *
 * Dry-run is not supported because it would not provide useful validation. Run the backfill in
 * wet-run mode with a small batch size to verify behavior before running at scale.
 */
@NeverNotify
internal class ExposedPublishableEntityBackfill @Inject internal constructor(
    private val transactor: Transactor,
    private val multiTransactorUtil: MultiTransactorUtil,
    private val wireAdapter: WireAdapter,
    private val publishableEntityEventSubmitter: PublishableEntityEventSubmitter,
) : ConfigurableExposedEntityBackfill<ExposedPublishableEntityBackfillParameters>(transactor) {
    override fun transactor(config: BaseBackfillConfig<ExposedPublishableEntityBackfillParameters>): Transactor =
        PublishableEntityBackfillTransactorResolver.resolve(multiTransactorUtil, transactor, entityClass(config))

    override fun primaryKeyHibernateName(): String = "token"

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyName(
        config: BaseBackfillConfig<ExposedPublishableEntityBackfillParameters>,
    ): String = config.parameters.primaryKeyColumnOverride?.takeIf { it.isNotBlank() } ?: primaryKeyName()

    override fun validate(config: BaseBackfillConfig<ExposedPublishableEntityBackfillParameters>): CreateBackfillConfig {
        val clazz = entityClass(config).kotlin
        requireRequest(clazz.isSubclassOf(DbExposedEntity::class)) { "${clazz.simpleName} is not a DbExposedEntity" }
        requireRequest(clazz.isSubclassOf(PublishableEntity::class)) { "${clazz.simpleName} is not a PublishableEntity" }
        PublishableEntityBackfillTransactorResolver.requireMapped(transactor(config), entityClass(config))
        requireRequest(config.parameters.targetServiceName.isNotBlank()) {
            "targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services."
        }
        requireRequest(!config.dryRun) {
            "Dry-run is not supported for ExposedPublishableEntityBackfill. Run in wet-run mode with a small batch " +
                "size to verify behavior before running at scale."
        }
        val columnOverride = config.parameters.primaryKeyColumnOverride
        if (!columnOverride.isNullOrBlank()) {
            requireRequest(SQL_COLUMN_NAME_REGEX.matches(columnOverride)) {
                "primaryKeyColumnOverride must be a SQL column identifier"
            }
        }
        BackfillExcludedConsumerNamesParser.parseForTarget(
            raw = config.parameters.excludedConsumerNames,
            targetServiceName = config.parameters.targetServiceName,
        )

        return super.validate(config)
    }

    override fun runBatch(keys: List<Token<*>>, config: BackfillConfig<ExposedPublishableEntityBackfillParameters>) {
        val events = transactor(config).callReplicaReadOnly { session ->
            session.createCriteria(super.entityClass(config))
                .addIn("token", keys)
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
