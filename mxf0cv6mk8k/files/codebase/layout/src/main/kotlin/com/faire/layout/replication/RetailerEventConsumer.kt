package com.faire.layout.replication

import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailerTable
import com.faire.layout.sessions.LayoutRetailerMinimumOverrideCache
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.settings.audience.AudienceProfileLookupCache
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RETAILER_EVENT_CONSUMPTION_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerEventConsumer @Inject constructor(
    private val insiderEligibilityServiceDataLoader: CoreInsiderEligibilityService.DataLoader,
    private val retailerMinimumOverrideCache: LayoutRetailerMinimumOverrideCache,
    private val audienceProfileLookupCache: AudienceProfileLookupCache,
    private val brandMinimums: BrandMinimums,
) :
    BatchReplicatedEntityEventConsumer<DbRetailer, RetailerEvent, Token<RETAILER>>() {
    override fun toEntityKey(event: RetailerEvent): Token<RETAILER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER>>,
    ): Map<Token<RETAILER>, DbRetailer> {
        return entityKeys
            .chunked(RETAILER_EVENT_CONSUMPTION_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerTable) { retailers ->
                    addIn(retailers.token, chunk)
                }
                    .setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }
            .associateBy { dbEntity -> dbEntity.token }
    }

    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbRetailer>,
        events: Collection<RetailerEvent>,
    ) {
        val affectedRetailers = dbEntities.mapNotNullToSet { if (it.ownerChanged) it.token else null }
        if (affectedRetailers.isEmpty()) return

        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            brandMinimums.invalidateAccountBrandCustomersCache(affectedRetailers)
        }
    }

    override fun updateEntities(events: Map<Token<RETAILER>, RetailerEvent>) {
        super.updateEntities(events)
        insiderEligibilityServiceDataLoader.invalidateCaches(events.keys)
        retailerMinimumOverrideCache.invalidate(events.keys)
        audienceProfileLookupCache.invalidate(events.keys.mapToSet { it.id })
    }
}
