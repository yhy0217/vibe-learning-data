package com.faire.catalogs.products.sale_state.backorders.events

import com.faire.catalogs.client.events.BackorderProductOptionsEvent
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
internal class BackorderProductOptionsEventConsumer @Inject constructor(
    private val productBackorderer: CatalogsProductBackorderer,
    private val transactor: Transactor,
    private val productChangeSourceContext: ProductChangeSourceContext,
) : BatchEventConsumer<BackorderProductOptionsEvent> {

    override fun consumeBatch(events: List<BackorderProductOptionsEvent>) {
        // Group by product and change source to update all products in a transaction and not cause excessive
        // parent updates.
        for ((key, groupedEvents) in events.groupBy { it.productToken to it.changeSource }) {
            val (_, changeSource) = key
            productChangeSourceContext.withChangeSource(changeSource) {
                transactor.callPrimary { session ->
                    for ((option, backorderedDate) in groupedEvents.asSequence().flatMap { it.options.entries }) {
                        productBackorderer.backorderOption(session, option, backorderedDate)
                    }
                }
            }
        }
    }
}
