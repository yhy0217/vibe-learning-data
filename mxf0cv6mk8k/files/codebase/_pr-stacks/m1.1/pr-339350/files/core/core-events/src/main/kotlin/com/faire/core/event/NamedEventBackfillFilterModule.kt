package com.faire.core.event

import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Binder
import com.google.inject.multibindings.MapBinder
import kotlin.reflect.KClass

/**
 * Registers an empty Guice [MapBinder] for [NamedEventBackfillFilter] entries so services with no
 * registered filters can still inject the filter registry map.
 */
object NamedEventBackfillFilterModule : KAbstractModule() {
    override fun configure() {
        mapBinder(binder())
    }

    fun mapBinder(binder: Binder): MapBinder<String, NamedEventBackfillFilter<*, *, *>> {
        return MapBinder.newMapBinder(
            binder,
            typeLiteral<String>(),
            typeLiteral<NamedEventBackfillFilter<*, *, *>>(),
        )
    }

    fun bindFilter(
        binder: Binder,
        filterName: String,
        filterClass: KClass<out NamedEventBackfillFilter<*, *, *>>,
    ) {
        mapBinder(binder).addBinding(filterName).to(filterClass.java)
    }

    inline fun <reified F : NamedEventBackfillFilter<*, *, *>> bindFilter(
        binder: Binder,
        filterName: String,
    ) {
        bindFilter(binder, filterName, F::class)
    }
}
