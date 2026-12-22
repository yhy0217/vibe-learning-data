package com.faire.layout_compiler

import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes layout element refresh events from non-primary regions and writes them to the database.
 * Only runs in the primary region (AwsRegion.primaryRegion).
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementRefreshEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : BatchEventConsumer<LayoutElementRefreshEvent> {
    override fun consumeBatch(events: List<LayoutElementRefreshEvent>) {
        transactor.callPrimary { session ->
            for (event in events) {
                DbLayoutElementRefreshV2.updateOrCreate(
                    session = session,
                    identifier = event.identifier,
                    displayPage = event.displayPage,
                    lastRefresh = event.lastRefresh,
                    region = event.region,
                )
            }
        }
    }
}
