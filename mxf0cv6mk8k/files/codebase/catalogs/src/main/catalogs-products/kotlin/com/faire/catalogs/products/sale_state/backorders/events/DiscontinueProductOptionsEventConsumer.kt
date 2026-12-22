package com.faire.catalogs.products.sale_state.backorders.events

import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.sale_state.service.CatalogsProductBackorderer
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_BACKORDERS)
internal class DiscontinueProductOptionsEventConsumer @Inject constructor(
    private val productBackorderer: CatalogsProductBackorderer,
    private val transactor: Transactor,
    private val productChangeSourceContext: ProductChangeSourceContext,
) : BatchEventConsumer<DiscontinueProductOptionsEvent> {

    override fun consumeBatch(events: List<DiscontinueProductOptionsEvent>) {
        // Group by product to update all products in a transaction and not cause excessive parent updates.
        for ((key, groupedEvents) in events.groupBy { it.productToken to it.changeSource }) {
            val (_, changeSource) = key
            productChangeSourceContext.withChangeSource(changeSource) {
                transactor.callPrimary { session ->
                    for (optionToken in groupedEvents.asSequence().flatMap { it.options }) {
                        productBackorderer.discontinueOption(session, optionToken)
                    }
                }
            }
        }
    }
}
