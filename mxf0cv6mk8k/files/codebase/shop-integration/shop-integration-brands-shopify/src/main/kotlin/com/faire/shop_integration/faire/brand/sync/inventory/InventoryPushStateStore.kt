package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosInventoryPushStateQueries
import com.faire.shop_integration.syncpos.common.persistence.PosInventoryPushStateService
import com.faire.shop_integration.syncpos.common.persistence.PosInventoryPushStateService.PushedOptionInventory
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val EXTERNAL_ID_CHUNK_SIZE = 500

internal interface InventoryPushStateStore {
    /**
     * The source update time of each POS product option: the newest inventory_counts.updated_at across all of its
     * locations, or its track_inventory change time if that is later.
     */
    fun findSourceUpdatedAt(
        posLinkId: Id<DbPosLink>,
        posProductOptionExternalIds: Collection<String>,
    ): Map<String, DateTime>

    fun findLastPushes(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, PushedOptionInventory>

    fun recordPushes(pushedByProductOptionToken: Map<Token<PRODUCT_OPTION>, PushedOptionInventory>)
}

@Singleton
internal class RealInventoryPushStateStore @Inject constructor(
    private val transactor: Transactor,
    private val posInventoryPushStateService: PosInventoryPushStateService,
) : InventoryPushStateStore {
    override fun findSourceUpdatedAt(
        posLinkId: Id<DbPosLink>,
        posProductOptionExternalIds: Collection<String>,
    ): Map<String, DateTime> {
        return transactor.callPrimaryReadOnly { session ->
            posProductOptionExternalIds.chunked(EXTERNAL_ID_CHUNK_SIZE).flatMap { externalIdChunk ->
                val maxInventoryCountUpdatedAt = InventoryCountQueries.getMaxUpdatedAtByPosProductOptionExternalIds(
                    session = session,
                    posLinkId = posLinkId,
                    posProductOptionExternalIds = externalIdChunk,
                )
                val trackInventoryUpdatedAt = PosProductOptionQueries.findByExternalIds(
                    session = session,
                    posLinkId = posLinkId,
                    externalIds = externalIdChunk,
                ).mapNotNull { (externalId, dbPosProductOption) ->
                    dbPosProductOption.track_inventory_updated_at?.let { externalId to it }
                }.toMap()
                externalIdChunk.mapNotNull { externalId ->
                    listOfNotNull(maxInventoryCountUpdatedAt[externalId], trackInventoryUpdatedAt[externalId])
                        .maxOrNull()
                        ?.let { externalId to it }
                }
            }.toMap()
        }
    }

    override fun findLastPushes(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, PushedOptionInventory> {
        return transactor.callPrimaryReadOnly { session ->
            PosInventoryPushStateQueries.findByProductOptionTokens(session, productOptionTokens).associate { marker ->
                marker.productOptionToken to PushedOptionInventory(
                    sourceUpdatedAt = marker.lastPushedSourceUpdatedAt,
                    quantity = marker.lastPushedQuantity,
                )
            }
        }
    }

    override fun recordPushes(pushedByProductOptionToken: Map<Token<PRODUCT_OPTION>, PushedOptionInventory>) {
        transactor.callPrimary { session ->
            posInventoryPushStateService.recordPushes(session, pushedByProductOptionToken)
        }
    }
}
