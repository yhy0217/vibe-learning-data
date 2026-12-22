package com.faire.catalogs.events

import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProduct
import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.AdminDelistedProductEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@Singleton
internal class AdminDelistedProductEventConsumer @Inject constructor(
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
) :
    ReplicatedEntityEventConsumer<DbCatalogAdminDelistedProduct, AdminDelistedProductEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: AdminDelistedProductEvent,
    ): DbCatalogAdminDelistedProduct? {
        return AdminDelistedProductQueries.singleOrNullByProductTokenAndDelistedAt(
            session = session,
            productToken = event.productToken,
            delistedAt = event.delistedAt,
        )
    }

    override fun consume(event: AdminDelistedProductEvent) {
        super.consume(event)

        val productToken = event.productToken

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, productToken)
            if (dbProduct != null) {
                productSaleAndOrderabilityRecomputer.recompute(
                    session = session,
                    dbProduct = dbProduct,
                    shouldNotifyBackInStock = false,
                )
            }
        }
    }
}
