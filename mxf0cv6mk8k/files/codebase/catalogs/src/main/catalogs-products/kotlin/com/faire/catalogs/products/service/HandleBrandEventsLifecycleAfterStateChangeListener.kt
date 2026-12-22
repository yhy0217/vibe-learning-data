package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.core.cache.WireAdapter
import com.faire.core.event.EventPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.google.gson.Gson
import com.google.gson.JsonIOException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_ONBOARDING)

@TagProductArea(ProductArea.BRAND_ONBOARDING)
@Singleton
internal class HandleBrandEventsLifecycleAfterStateChangeListener @Inject internal constructor(
    private val eventPublisher: EventPublisher,
    private val wireAdapter: WireAdapter,
    private val gson: Gson,
) : ProductLifecycleStateServiceAfterChangeListener {
    override fun afterStateChange(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        newState: Product.LifecycleState,
        actionUserContext: ProductLifecycleStateChangeEvent.ActionUserContext,
    ) {
        val productEventJson = try {
            gson.toJson(dbProduct.getEvent(wireAdapter))
        } catch (e: JsonIOException) {
            logger.warn(
                e,
                "Failed to serialize ProductEvent for lifecycle state change",
                mapOf(
                    "productToken" to dbProduct.token,
                    "brandToken" to dbProduct.brandToken,
                ),
            )
            null
        }

        val event = ProductLifecycleStateChangeEvent(
            brandToken = dbProduct.brandToken,
            productToken = dbProduct.token,
            isCustomProduct = dbProduct.isCustom,
            lifecycleState = newState,
            actionUserContext = actionUserContext,
            productEventJson = productEventJson,
        )

        eventPublisher.publish(event)
    }
}
