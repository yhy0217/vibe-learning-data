package com.faire.shipping.fulfillment.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.shipping.persistence.queries.InventoryLocationQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Gathers contextual location information for inventory writes */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentMultiLocationContextResolver @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun resolve(
        brandToken: Token<BRAND>,
        fulfillmentStrategies: Collection<ProductOptionFulfillmentStrategy?>,
    ): FulfillmentMultiLocationContext {
        if (FULFILLED_BY_FAIRE_MULTI_LOCATION !in fulfillmentStrategies) {
            return FulfillmentMultiLocationContext(
                brandToken = brandToken,
                faireInventoryLocationToken = null,
            )
        }

        // We assume a brand has exactly one FAIRE location.
        // This logic will need to be updated if we expand to multiple FAIRE locations per brand.
        val faireLocationToken = transactor.callReplicaReadOnly { session ->
            InventoryLocationQueries.getInventoryLocationsForBrand(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).single().token
        }

        return FulfillmentMultiLocationContext(
            brandToken = brandToken,
            faireInventoryLocationToken = faireLocationToken,
        )
    }
}

internal data class FulfillmentMultiLocationContext(
    val brandToken: Token<BRAND>,
    val faireInventoryLocationToken: Token<INVENTORY_LOCATION>?,
)
