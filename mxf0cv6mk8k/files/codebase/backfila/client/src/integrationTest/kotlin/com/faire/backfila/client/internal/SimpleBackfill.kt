package com.faire.backfila.client.internal

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTestEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.createCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BACKFILA)
@NeverNotify
@MovedFrom("com.faire.previous_package.SimpleBackfill")
internal class SimpleBackfill @Inject constructor() : Backfill<DbTestEntity, Id<DbTestEntity>, NoParameters>() {
    var getPartitionsFromReplica = false

    @Inject
    private lateinit var transactor: Transactor

    override fun partitionProvider(): PartitionProvider {
        return UnshardedPartitionProvider(transactor, useReplica = getPartitionsFromReplica)
    }

    override fun runBatch(keys: List<Id<DbTestEntity>>, config: BackfillConfig<NoParameters>) {
        transactor.callPrimary { session ->
            for (id in keys) {
                if (!config.dryRun) {
                    val entity = session.load(DbTestEntity::class.java, id)
                    entity.name = "Updated ${entity.name}"
                    session.update(entity)
                }
            }
        }
    }

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): TypedCriteria<DbTestEntity> =
        session.createCriteria<DbTestEntity>()
            .addEq("version", 1L)
}
