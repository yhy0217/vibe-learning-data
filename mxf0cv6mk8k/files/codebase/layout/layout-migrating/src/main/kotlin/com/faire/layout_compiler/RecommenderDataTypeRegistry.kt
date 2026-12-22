package com.faire.layout_compiler

import com.faire.layout_compiler.UnknownRecommenderDataClassMetric.Labels.RECOMMENDER_CLASS_NAME
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import com.google.inject.multibindings.MapBinder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

/**
 * Registry that provides RecommenderData types for deserialization.
 * Uses an injected map of class metadata (no recommender instances) to look up data class types,
 * breaking the circular dependency through recommender instances -> layout compilers -> settings -> Gson.
 */
@Singleton
class RecommenderDataTypeRegistry @Inject internal constructor(
    private val dataClassMap: Map<String, @JvmSuppressWildcards KClass<@JvmSuppressWildcards RecommenderData>>,
) {
    fun getDataClass(recommenderClassName: String): KClass<out RecommenderData>? =
        dataClassMap[recommenderClassName]
}

/**
 * TypeAdapterFactory for RecommenderData interface.
 * Uses the RecommenderDataTypeRegistry to determine the concrete class based on recommenderClassName.
 *
 * Must be registered with Gson via bindGsonTypeAdapterFactory().
 */
@Singleton
class RecommenderDataTypeAdapterFactory @Inject internal constructor(
    private val registry: RecommenderDataTypeRegistry,
) : TypeAdapterFactory {
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        if (!RecommenderData::class.java.isAssignableFrom(type.rawType)) return null

        @Suppress("UNCHECKED_CAST")
        return RecommenderDataTypeAdapter(gson, registry, this) as TypeAdapter<T>
    }

    private class RecommenderDataTypeAdapter(
        private val gson: Gson,
        private val registry: RecommenderDataTypeRegistry,
        private val factory: RecommenderDataTypeAdapterFactory,
    ) : TypeAdapter<RecommenderData>() {
        private val delegateAdapterCache = ConcurrentHashMap<Class<*>, TypeAdapter<*>>()

        private fun getDelegateAdapter(clazz: Class<*>): TypeAdapter<RecommenderData> {
            @Suppress("UNCHECKED_CAST")
            return delegateAdapterCache.computeIfAbsent(clazz) {
                gson.getDelegateAdapter(factory, TypeToken.get(it))
            } as TypeAdapter<RecommenderData>
        }

        override fun read(reader: JsonReader): RecommenderData? {
            val jsonObject = getJsonObject(reader) ?: return null
            val recommenderClassName = jsonObject.get("layout_element_recommender_class_name")?.asString
                // For future non-LayoutElement RecommenderData types
                ?: jsonObject.get("recommender_class_name")?.asString

            if (recommenderClassName == null) {
                return RecommenderFailureIsolator.runOrNull(
                    recommenderClassName = null,
                    step = RecommenderStep.RECOMMENDER_DATA_DESERIALIZE,
                ) {
                    throw JsonParseException(
                        "Missing 'layout_element_recommender_class_name' or 'recommender_class_name' field. Keys: ${jsonObject.keySet()}",
                    )
                }
            }

            val dataClass = registry.getDataClass(recommenderClassName)
            if (dataClass == null) {
                // Unknown class is the most common deserialization miss (renamed/removed
                // recommenders leave orphan rows in Dynamo and stale entries in the Redis cache).
                // We intentionally do NOT throw + warn-log here: each occurrence runs
                // fillInStackTrace() and serializes a multi-KB log payload to the Datadog
                // appender, and on a hot cache-miss path that compounds across every list
                // element and every concurrent request — historically pushing
                // GsonSerializer.deserialize on this provider's cache to 30+ seconds and
                // exhausting the ParallelDeserializer pool. Counting it is sufficient.
                UnknownRecommenderDataClassMetric.increment(RECOMMENDER_CLASS_NAME withValue recommenderClassName)
                return null
            }

            return RecommenderFailureIsolator.runOrNull(recommenderClassName, RecommenderStep.RECOMMENDER_DATA_DESERIALIZE) {
                val deserializedData = getDelegateAdapter(dataClass.java).fromJsonTree(jsonObject)

                // Convert LayoutElementRecommenderData to the appropriate specialized type
                // (e.g., LayoutElementRecommenderDataWithProductTiles) based on layoutElement content
                if (deserializedData is LayoutElementRecommenderData) {
                    // Copy identifier/recommenderClassName to layoutElement before conversion,
                    // as they might be stored separately from the layoutElement fields
                    val layoutElementWithFields = deserializedData.layoutElement.copy(
                        identifier = deserializedData.layoutElementIdentifier
                            ?: deserializedData.layoutElement.identifier,
                        recommenderClassName = deserializedData.layoutElementRecommenderClassName
                            ?: deserializedData.layoutElement.recommenderClassName,
                    )
                    layoutElementWithFields.toLayoutElementRecommenderData()
                } else {
                    deserializedData
                }
            }
        }

        override fun write(writer: JsonWriter, value: RecommenderData?) {
            if (value == null) {
                writer.nullValue()
                return
            }

            getDelegateAdapter(value.javaClass).write(writer, value)
        }

        private fun getJsonObject(reader: JsonReader): JsonObject? {
            return RecommenderFailureIsolator.runOrNull(
                recommenderClassName = null,
                step = RecommenderStep.RECOMMENDER_DATA_DESERIALIZE,
            ) {
                val jsonElement = gson.getAdapter(JsonElement::class.java).read(reader)
                if (jsonElement == null || !jsonElement.isJsonObject) return@runOrNull null
                jsonElement.asJsonObject
            }
        }
    }
}

/**
 * Registers LayoutElementRecommender subclasses with the data class MapBinder.
 * All LayoutElementRecommender subclasses use LayoutElementRecommenderData for deserialization.
 */
internal fun MapBinder<String, KClass<@JvmSuppressWildcards RecommenderData>>.registerLayoutElementRecommenders(
    vararg recommenderClasses: KClass<out LayoutElementRecommender>,
) {
    for (klass in recommenderClasses) {
        addBinding(klass.simpleName!!).toInstance(LayoutElementRecommenderData::class as KClass<RecommenderData>)
    }
}
