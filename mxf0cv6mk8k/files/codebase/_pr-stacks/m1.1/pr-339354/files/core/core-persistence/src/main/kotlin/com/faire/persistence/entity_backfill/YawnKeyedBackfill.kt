package com.faire.persistence.entity_backfill

import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject

/**
 * Abstraction to define a backfill using Yawn queries for an entity keyed on something other than [Id][com.faire.persistence.Id],
 * such as a brand token that is the entity's primary key. Implementations name the key column with
 * [primaryKeyName] and [primaryKeyHibernateName], and process each batch of keys in [runBatch].
 */
abstract class YawnKeyedBackfill<E : DbEntity, K : Any, P : Any>(
    private val useReplica: Boolean = false,
) : Backfill<E, K, P>() {
    @Inject
    private lateinit var transactor: Transactor

    final override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor, useReplica)

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<P>,
    ): TypedCriteria<E> {
        return criteria(session, config).asTypedCriteria()
    }

    abstract fun criteria(
        session: ReadSession,
        config: BackfillConfig<P>,
    ): EntityYawnQueryBuilder<E, *>

    abstract override fun primaryKeyName(): String

    abstract override fun primaryKeyHibernateName(): String
}
