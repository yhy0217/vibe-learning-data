package com.faire.core.event

import app.cash.backfila.client.Description
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.common.Token
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.squareup.wire.Message
import jakarta.inject.Inject
import kotlin.reflect.full.isSubclassOf

/**
 * Backfila parameters for [TokenNamedPublishableEntityBackfill].
 */
data class TokenNamedPublishableEntityBackfillParameters(
    @Description("Registered NamedEventBackfillFilter name (e.g. `BRAND_NON_DELETED_PRODUCTS`)")
    val filterName: String,
    @Description("JSON-encoded Wire proto parameters for the named filter")
    val filterParamsJson: String,
    @Description(
        "Recipient service name (e.g., `shipping-worker`). " +
            "Use `ALL_SERVICES_UNSAFE` to publish to all services (WARNING: can overwhelm downstream consumers).",
    )
    val targetServiceName: String,
    @Description("Optional comma-separated consumer names on the target service to skip during event backfill")
    val excludedConsumerNames: String? = null,
) {
    fun parsedExcludedConsumerNames(): Set<String> {
        return excludedConsumerNames
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: setOf()
    }
}

/**
 * Token-keyed [PublishableEntity] backfill driven by a source-service-registered [NamedEventBackfillFilter].
 *
 * Uses replica reads via `UnshardedPartitionProvider(transactor, useReplica = true)`, derives primary key metadata
 * dynamically from the filter's entity class, validates and decodes JSON-encoded Wire proto parameters via
 * [NamedEventBackfillFilterParamsDecoder], and forwards optional `excludedConsumerNames` through
 * [PublishableEntityEventSubmitter].
 *
 * Dry-run is not supported because it would not provide useful validation.
 */
@TagProductArea(ProductArea.EVENTS)
@NeverNotify
class TokenNamedPublishableEntityBackfill @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val publishableEntityEventSubmitter: PublishableEntityEventSubmitter,
    private val filtersByName: Map<String, @JvmSuppressWildcards NamedEventBackfillFilter<*, *, *>>,
    private val filterParamsDecoder: NamedEventBackfillFilterParamsDecoder,
) : YawnKeyedBackfill<DbEntity, Token<*>, TokenNamedPublishableEntityBackfillParameters>(useReplica = true) {

    override fun entityClass(
        config: BaseBackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): Class<DbEntity> {
        return resolveFilter(config).entityClass.java as Class<DbEntity>
    }

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyName(
        config: BaseBackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): String = resolveFilter(config).primaryKey.columnName

    override fun primaryKeyHibernateName(): String = "token"

    override fun primaryKeyHibernateName(
        config: BaseBackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): String = resolveFilter(config).primaryKey.hibernateName

    override fun validate(
        config: BaseBackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): CreateBackfillConfig {
        val filter = resolveFilter(config)
        requireRequest(filter.entityClass.isSubclassOf(PublishableEntity::class)) {
            "${filter.entityClass.simpleName} is not a PublishableEntity"
        }
        requireRequest(config.parameters.targetServiceName.isNotBlank()) {
            "targetServiceName is required. Specify a service name or use ALL_SERVICES_UNSAFE to publish to all services."
        }
        requireRequest(!config.dryRun) {
            "Dry-run is not supported for TokenNamedPublishableEntityBackfill. Run in wet-run mode with a small " +
                "batch size to verify behavior before running at scale."
        }
        val targetService = config.parameters.targetServiceName.takeUnless { it == ALL_SERVICES_UNSAFE }
        requireRequest(targetService != null || config.parameters.parsedExcludedConsumerNames().isEmpty()) {
            "excludedConsumerNames is only supported when targeting a specific service"
        }
        decodeFilterParams(filter, config.parameters.filterParamsJson)

        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): EntityYawnQueryBuilder<DbEntity, *> {
        val filter = resolveFilter(config)
        return buildFilterCriteria(filter, session, config.parameters.filterParamsJson)
    }

    override fun runBatch(
        keys: List<Token<*>>,
        config: BackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ) {
        if (keys.isEmpty()) return

        val filter = resolveFilter(config)
        val events = transactor.callReplicaReadOnly { session ->
            loadEntities(filter, session, keys)
                .asSequence()
                .map { (it as PublishableEntity<Event>).getEvent(wireAdapter) }
                .toList()
        }

        val targetService = config.parameters.targetServiceName.takeUnless { it == ALL_SERVICES_UNSAFE }
        publishableEntityEventSubmitter.publishEventsToService(
            serviceName = targetService,
            events = events,
            excludedConsumerNames = config.parameters.parsedExcludedConsumerNames(),
        )
    }

    private fun resolveFilter(
        config: BaseBackfillConfig<TokenNamedPublishableEntityBackfillParameters>,
    ): NamedEventBackfillFilter<*, *, *> {
        val filterName = config.parameters.filterName
        requireRequest(filterName.isNotBlank()) { "filterName is required." }
        return requireRequestNotNull(filtersByName[filterName]) {
            "Unknown named event backfill filter: $filterName"
        }
    }

    private fun <M : Message<M, *>> decodeFilterParams(
        filter: NamedEventBackfillFilter<*, *, M>,
        filterParamsJson: String,
    ): M = filterParamsDecoder.decodeAndValidate(filter, filterParamsJson)

    private fun <E : DbEntity, M : Message<M, *>> buildFilterCriteria(
        filter: NamedEventBackfillFilter<E, *, M>,
        session: ReadSession,
        filterParamsJson: String,
    ): EntityYawnQueryBuilder<DbEntity, *> {
        val decodedParams = filterParamsDecoder.decodeAndValidate(filter, filterParamsJson)
        return filter.buildCriteria(session, decodedParams) as EntityYawnQueryBuilder<DbEntity, *>
    }

    private fun <E : DbEntity, Pkey : Any> loadEntities(
        filter: NamedEventBackfillFilter<E, Pkey, *>,
        session: ReadSession,
        keys: List<Token<*>>,
    ): List<E> {
        return filter.loadBatch(session, keys as List<Pkey>)
    }
}
