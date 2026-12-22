package com.faire.browse.algotorial

import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbNavigationTreeNodeAlgotorialTrigger
import com.faire.layout.persistence.DbNavigationTreeNodeAlgotorialTriggerTable
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.AlgotorialTrigger
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import com.faire.browse.algotorial.NavigationTreeNodeAlgotorialTriggerCache.Companion.NavigationTreeNodeAlgotorialTriggerCacheKey as CacheKey

private const val DB_FETCH_PAGE_LIMIT = 100

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
@Singleton
internal class LayoutNavigationTreeAlgotorialTriggerCache @Inject internal constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : NavigationTreeNodeAlgotorialTriggerCache {
    // Use a map of Sets because the same key (path identifier) can link to multiple algotorial triggers,
    // but the combination of path identifier and algotorial triggers should be unique
    private val cachedNavigationTreeNodeAlgotorialTriggers:
        LoadingCache<CacheKey, Map<String, Set<AlgotorialTrigger.AlgotorialTriggerKey>>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofHours(4),
            cacheName = "NavigationTreeNodeAlgotorialTriggers",
            valueTypeLiteral = object : TypeLiteral<Map<String, Set<AlgotorialTrigger.AlgotorialTriggerKey>>>() {},
            batchLoadFunction = { mapOf(CacheKey to loadNavigationTreeNodeAlgotorialTriggers()) },
            maximumSize = 1,
            configOverride = CaffeineConfigOverride(refreshAfter = Duration.ofHours(3)),
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BROWSE_INFRASTRUCTURE,
        )

    override fun getAllNavigationTreeNodeAlgotorialTriggers(): Map<String, Set<AlgotorialTrigger.AlgotorialTriggerKey>> {
        return cachedNavigationTreeNodeAlgotorialTriggers.get(CacheKey) ?: return mapOf()
    }

    override fun getNavigationTreeNodeAlgotorialTriggersforPathIdentifer(
        pathIdentifier: String,
    ): Set<AlgotorialTrigger.AlgotorialTriggerKey> {
        return cachedNavigationTreeNodeAlgotorialTriggers.get(CacheKey)?.get(pathIdentifier) ?: return setOf()
    }

    fun invalidateAll() {
        cachedNavigationTreeNodeAlgotorialTriggers.invalidateAll()
    }

    private fun loadNavigationTreeNodeAlgotorialTriggers(): Map<String, Set<AlgotorialTrigger.AlgotorialTriggerKey>> {
        val pathIdentifierToTriggers = mutableMapOf<String, MutableSet<AlgotorialTrigger.AlgotorialTriggerKey>>()

        transactor.callReplicaReadOnly { session ->
            val dbBackendNavigationTreeNodeAlgotorialTriggers = listAllNavigationTreeNodeAlgotorialTriggers(session)
            for (dbNavigationTreeNodeAlgotorialTrigger in dbBackendNavigationTreeNodeAlgotorialTriggers) {
                pathIdentifierToTriggers.getOrPut(dbNavigationTreeNodeAlgotorialTrigger.navigationTreeNode.pathIdentifier) {
                    mutableSetOf()
                }.add(dbNavigationTreeNodeAlgotorialTrigger.algotorialTrigger)
            }
        }

        return pathIdentifierToTriggers
    }

    private fun listAllNavigationTreeNodeAlgotorialTriggers(
        session: ReadSession,
    ): List<DbNavigationTreeNodeAlgotorialTrigger> {
        var lastId: Id<DbNavigationTreeNodeAlgotorialTrigger>? = null
        val results = mutableListOf<DbNavigationTreeNodeAlgotorialTrigger>()

        do {
            val page = session
                .createYawnCriteria(DbNavigationTreeNodeAlgotorialTriggerTable) { row ->
                    if (lastId != null) {
                        addGt(row.id, lastId!!)
                    }
                }
                .maxResults(DB_FETCH_PAGE_LIMIT)
                .orderAsc { id }
                .list()

            if (page.isNotEmpty()) {
                results.addAll(page)
                lastId = page.last().id
            }
        } while (page.size == DB_FETCH_PAGE_LIMIT)

        return results
    }
}
