package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shop_integration.faire.product.DbFaireProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates Faire-side product option state into the global option mirror ([DbFaireProductOption]) and
 * reconciles per-region prices ([DbFaireBrandProductOptionPrice]) for every brand product option.
 *
 * This is distinct from [FaireBrandProductOptionEventConsumer], which writes the brand-scoped option mirror and
 * maintains the Shopify variant match index. Both subscribe to [ProductOptionEvent] but own different tables and
 * different downstream concerns; the two consumers are intentionally split. [DbFaireProductOption] is only
 * to be used by the retailer Shopify-app.
 *
 * Marked [Priority.CRITICAL] because the Shopify app depends on this mirror staying current — the SLO lives
 * in an automated monitor that selects on this annotation.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
@EndpointPriority(Priority.CRITICAL)
internal class ProductOptionEventConsumer @Inject internal constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbFaireProductOption, ProductOptionEvent, PRODUCT_OPTION>() {

    override fun updateEntities(events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>) {
        super.updateEntities(events)

        transactor.callPrimary { session ->
            FaireBrandProductOptionPriceSynchronizer.syncPrices(session, events.values)
        }
    }
}
