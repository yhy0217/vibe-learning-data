package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.retailers.internal_service.InternalUpdateInventoryLevelsRequest.InternalProductOptionInventory
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosInventoryPushStateService.PushedOptionInventory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Keeps the same Shopify inventory change from reaching catalogs twice. The webhook's per-option push and the
 * incremental sweep both pick up a change, so every push records each option's source update time in
 * pos_inventory_push_states, and a later push that would deliver nothing new is skipped. Everything here is gated by
 * ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030; with it off, every push goes straight through.
 */
@Singleton
internal class InventoryPushDeduplicator @Inject constructor(
    private val settings: Settings,
    private val pushStateStore: InventoryPushStateStore,
) {
    /**
     * Pushes [potentialPushes] with [push]. With the push marker on for [brandToken], records the source update time of
     * each pushed option and, with [skipAlreadyPushed], does not push an option again when its last recorded push is
     * newer than its source update time, or at the same time with the same quantity.
     */
    fun pushIfInventoryUpdated(
        brandToken: Token<BRAND>,
        posLinkId: Id<DbPosLink>,
        potentialPushes: List<PotentialInventoryPush>,
        skipAlreadyPushed: Boolean,
        push: (List<InternalProductOptionInventory>) -> Unit,
    ) {
        val inventoryUpdates = potentialPushes.map { it.inventoryUpdate }
        if (potentialPushes.isEmpty() || !isPushMarkerEnabled(brandToken)) {
            push(inventoryUpdates)
            return
        }

        val sourceUpdatedAtByExternalId = pushStateStore.findSourceUpdatedAt(
            posLinkId = posLinkId,
            posProductOptionExternalIds = potentialPushes.mapToSet { it.posProductOptionExternalId },
        )
        val pushedByProductOptionToken = potentialPushes.mapNotNull { potentialPush ->
            val productOptionToken = potentialPush.inventoryUpdate.productOptionToken?.toToken<PRODUCT_OPTION>()
                ?: return@mapNotNull null
            val sourceUpdatedAt = sourceUpdatedAtByExternalId[potentialPush.posProductOptionExternalId]
                ?: return@mapNotNull null
            productOptionToken to PushedOptionInventory(sourceUpdatedAt, potentialPush.inventoryUpdate.quantity)
        }.toMap()
        val alreadyPushedTokens = if (skipAlreadyPushed && pushedByProductOptionToken.isNotEmpty()) {
            findAlreadyPushed(pushedByProductOptionToken)
        } else {
            setOf()
        }

        push(inventoryUpdates.filter { it.productOptionToken?.toToken<PRODUCT_OPTION>() !in alreadyPushedTokens })

        val newlyPushedByProductOptionToken = pushedByProductOptionToken - alreadyPushedTokens
        if (newlyPushedByProductOptionToken.isNotEmpty()) {
            pushStateStore.recordPushes(newlyPushedByProductOptionToken)
        }
    }

    private fun isPushMarkerEnabled(brandToken: Token<BRAND>): Boolean {
        return settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030)
    }

    private fun findAlreadyPushed(
        pushedByProductOptionToken: Map<Token<PRODUCT_OPTION>, PushedOptionInventory>,
    ): Set<Token<PRODUCT_OPTION>> {
        val lastPushes = pushStateStore.findLastPushes(pushedByProductOptionToken.keys)
        return pushedByProductOptionToken.filter { (productOptionToken, pushed) ->
            val lastPush = lastPushes[productOptionToken] ?: return@filter false
            lastPush.sourceUpdatedAt > pushed.sourceUpdatedAt ||
                (lastPush.sourceUpdatedAt == pushed.sourceUpdatedAt && lastPush.quantity == pushed.quantity)
        }.keys
    }

    data class PotentialInventoryPush(
        val inventoryUpdate: InternalProductOptionInventory,
        val posProductOptionExternalId: String,
    )
}
