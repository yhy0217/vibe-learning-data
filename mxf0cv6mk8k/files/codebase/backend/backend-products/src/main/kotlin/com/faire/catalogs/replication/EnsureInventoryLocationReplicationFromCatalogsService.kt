package com.faire.catalogs.replication

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.eventStreamName
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import com.faire.common.proto.Token as TokenProto
import com.faire.core.http.safeExecute as safeExecuteGrpc

private val logger = Logger.getLogger(ProductArea.INVENTORY)

private val INVENTORY_LOCATION_EVENT_STREAM_NAME = eventStreamName(InventoryLocationEvent::class.java).streamName

/**
 * Fetches the inventory locations of brands that have no BRAND-managed location in the monolith yet, and consumes
 * their events synchronously. Failures are logged rather than thrown.
 */
@Singleton
internal class EnsureInventoryLocationReplicationFromCatalogsService @Inject internal constructor(
    private val transactor: Transactor,
    private val catalogsRPCClient: CatalogsRPCServiceClient,
    private val inventoryLocationEventConsumer: BatchReplicatedExposedEntityEventConsumer<
        DbBackendInventoryLocation,
        InventoryLocationEvent,
        INVENTORY_LOCATION,
        >,
    private val gson: Gson,
    caffeineProvider: CaffeineProvider,
) {
    private val brandsWithLocationCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(10),
        cacheName = "${EnsureInventoryLocationReplicationFromCatalogsService::class.simpleName}_brandsWithLocationCache",
        keyTypeLiteral = typeLiteral<Token<BRAND>>(),
        valueTypeLiteral = typeLiteral<Boolean>(),
        maximumSize = 100_000L,
        batchLoadFunction = { brandTokens ->
            val brandsWithLocation = transactor.callReplicaReadOnly { session ->
                InventoryLocationQueries.findBrandTokensWithLocationManagedBy(
                    session = session,
                    brandTokens = brandTokens,
                    managedBy = InventoryLocationManagedBy.BRAND,
                )
            }
            brandTokens.associateWith { it in brandsWithLocation }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.INVENTORY,
    )

    fun checkAndAttemptInventoryLocationReplication(brandTokens: Set<Token<BRAND>>) {
        if (brandTokens.isEmpty()) {
            return
        }

        try {
            replicateMissingLocations(brandTokens)
        } catch (e: Exception) {
            logger.warn(e, "Failed to replicate inventory locations from catalogs for brands $brandTokens")
        }
    }

    private fun replicateMissingLocations(brandTokens: Set<Token<BRAND>>) {
        val missingBrandTokens = brandsWithLocationCache.getAll(brandTokens).filterValues { !it }.keys
        if (missingBrandTokens.isEmpty()) {
            return
        }

        val events = fetchFromCatalogs(missingBrandTokens)
        if (events.isEmpty()) {
            return
        }

        inventoryLocationEventConsumer.consumeBatch(events)
        brandsWithLocationCache.putAll(
            events.filter { it.managedBy == InventoryLocationManagedBy.BRAND }.associate { it.brandToken to true },
        )
    }

    private fun fetchFromCatalogs(brandTokens: Set<Token<BRAND>>): List<InventoryLocationEvent> {
        val request = FetchEntitiesRequest(
            entitiesData = brandTokens.map { brandToken ->
                FetchEntitiesData(
                    token = brandToken.id,
                    fetchRelatedEntitiesType = listOf(TokenProto.Type.INVENTORY_LOCATION),
                )
            },
        )

        val response = catalogsRPCClient.InternalFetchEntityEventPayload().safeExecuteGrpc(request) { _, e ->
            logger.warn(e, "Error fetching inventory locations from catalogs")
            FetchEntitiesResponse()
        }

        return response.entities
            .asSequence()
            .filter { it.entityStreamName == INVENTORY_LOCATION_EVENT_STREAM_NAME }
            .map { gson.fromJson(it.entityJson, InventoryLocationEvent::class.java) }
            .distinctBy { it.token }
            .toList()
    }
}
