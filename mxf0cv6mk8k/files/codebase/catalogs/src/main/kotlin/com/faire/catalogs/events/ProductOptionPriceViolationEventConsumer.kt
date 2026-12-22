package com.faire.catalogs.events

import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.common.TokenType
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.ProductOptionPriceViolationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionPriceViolationEventConsumer @Inject constructor(
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
) : BatchReplicatedExposedEntityEventConsumer<
    DbCatalogProductOptionPriceViolation,
    ProductOptionPriceViolationEvent,
    TokenType.PRODUCT_OPTION_PRICE_VIOLATION,
    >() {
    override fun afterCommit(events: List<ProductOptionPriceViolationEvent>) {
        val groupedByProduct = events.groupBy { it.productToken }
        transactor.callPrimary { session ->
            for ((productToken, _) in groupedByProduct) {
                val dbProduct = ProductQueries.findByToken(session, productToken)
                productSaleAndOrderabilityRecomputer.recompute(
                    session = session,
                    dbProduct = dbProduct,
                    shouldNotifyBackInStock = false,
                )
            }
        }
    }
}
