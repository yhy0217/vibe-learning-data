package com.faire.layout_compiler.page_template

import com.faire.layout_compiler.ComponentRecommender
import com.faire.proto.data.Component
import com.faire.proto.data.WebClientSize
import kotlin.reflect.KClass

class SourceComponentMap private constructor(
    private val data: Map<RecommenderSource.Source, List<IndexedValue<Component>>>,
) {

    operator fun get(source: RecommenderSource.Source): List<Component> = data[source]?.map { it.value } ?: listOf()

    fun hasRegisteredSources(): Boolean = data.isNotEmpty()

    fun allComponents(): List<Component> = data.values.flatten().map { it.value }

    fun consumer(): SourceConsumer = SourceConsumer(data)

    /** This map without the components [Component.viewports] gates to other viewports. */
    fun forViewport(viewport: WebClientSize): SourceComponentMap = SourceComponentMap(
        data.mapValues { (_, components) ->
            components.filter { it.value.viewports.isEmpty() || viewport in it.value.viewports }
        },
    )

    companion object {
        fun empty(): SourceComponentMap = SourceComponentMap(mapOf())

        fun create(
            producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
            sources: List<RecommenderSource.Source>,
        ): SourceComponentMap {
            val data = sources.associateWith { source ->
                source.recommenders.flatMap { recommenderClass ->
                    producerOutput[recommenderClass] ?: listOf()
                }.withIndex().toList()
            }
            return SourceComponentMap(data)
        }
    }
}

class SourceConsumer internal constructor(
    private val sourceComponents: Map<RecommenderSource.Source, List<IndexedValue<Component>>>,
) {
    private val cursors = mutableMapOf<RecommenderSource.Source, Int>()

    fun consume(source: RecommenderSource.Source, count: Int): List<ConsumedComponent> {
        if (count <= 0) return listOf()
        val components = sourceComponents[source] ?: return listOf()
        val cursor = cursors.getOrElse(source) { 0 }
        val end = minOf(cursor + count, components.size)
        cursors[source] = end
        return components.subList(cursor, end).map { (offset, component) ->
            ConsumedComponent(slot = SourceSlot(source = source, offset = offset), component = component)
        }
    }
}

data class SourceSlot(
    val source: RecommenderSource.Source,
    val offset: Int,
)

data class ConsumedComponent(
    val slot: SourceSlot,
    val component: Component,
)
