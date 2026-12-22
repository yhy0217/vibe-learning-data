package com.faire.layout_compiler

import com.faire.core.gson.bindGsonTypeAdapterFactory
import com.faire.core.misk.inject.KAbstractModule
import kotlin.reflect.KClass

/**
 * Module that registers the [RecommenderDataTypeAdapterFactory] with Gson.
 * This enables proper serialization/deserialization of [RecommenderData] interface
 * by using the recommenderClassName field to determine the concrete type.
 */
object RecommenderDataGsonModule : KAbstractModule() {
    override fun configure() {
        // Initialize the MapBinder so the map exists even with no entries from other modules
        newMapBinder<String, KClass<@JvmSuppressWildcards RecommenderData>>()
        binder().bindGsonTypeAdapterFactory().to(RecommenderDataTypeAdapterFactory::class.java)
    }
}
