package com.faire.catalogs.inventory.events

import com.faire.catalogs.inventory.api.InventoryProductOptionStateRecomputer
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeProductOptionStateAvailableInventoryChangeEventConsumer @Inject constructor(
    private val inventoryProductOptionStateRecomputer: InventoryProductOptionStateRecomputer,
) : BatchEventConsumer<AvailableInventoryChangeEvent> {

    override fun consumeBatch(events: List<AvailableInventoryChangeEvent>) {
        val groupedEvents = groupEventsByProductAndTakeMostRecentVersion(events)
        for (eventsChunk in groupedEvents) {
            consumeProductsEventsBatchOrDelay(eventsChunk)
        }
    }

    private fun consumeProductsEventsBatchOrDelay(events: Collection<AvailableInventoryChangeEvent>) {
        if (events.isEmpty()) return

        val productToken = events.first().productToken
        val optionTokens = events.mapToSet { it.productOptionToken }

        inventoryProductOptionStateRecomputer.recomputeStateForOptions(productToken, optionTokens)
    }

    private fun groupEventsByProductAndTakeMostRecentVersion(
        events: Collection<AvailableInventoryChangeEvent>,
    ): Sequence<Collection<AvailableInventoryChangeEvent>> {
        val groupedByProduct = events.groupBy { it.productToken }
        return groupedByProduct.values.asSequence()
            .map { productEvents ->
                productEvents.groupBy { it.productOptionToken }
                    .mapValues { (_, events) -> events.maxBy { it.version } }
                    .values
            }
    }
}
