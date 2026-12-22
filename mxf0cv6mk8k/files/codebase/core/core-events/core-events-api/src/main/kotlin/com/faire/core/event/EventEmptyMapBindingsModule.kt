package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import com.google.inject.multibindings.Multibinder
import kotlin.reflect.KClass

/** Creates empty bindings so consumers and publishers are not required to be bound to use events modules. */
object EventEmptyMapBindingsModule : KAbstractModule() {
    override fun configure() {
        install(AllEventConsumersModule)

        MapBinder.newMapBinder(
            binder(),
            object : TypeLiteral<Class<out Event>>() {},
            object : TypeLiteral<StreamName>() {},
        )
        MapBinder.newMapBinder(
            binder(),
            object : TypeLiteral<StreamName>() {},
            object : TypeLiteral<Class<out Event>>() {},
        )

        BaseEventConsumerModule.mapBinderForEventConfigs(binder())

        BaseEventConsumerModule.mapBinderForStreamName<SingleEventConsumer<*>>(binder())
        BaseEventConsumerModule.mapBinderForStreamName<BatchEventConsumer<*>>(binder())

        Multibinder.newSetBinder(binder(), String::class.java, ForPerConsumerQueues::class.java)

        MapBinder.newMapBinder(
            binder(),
            object : TypeLiteral<KClass<out MigratingEvent>>() {},
            object : TypeLiteral<MultiSourceEventSourceProvider>() {},
        ).permitDuplicates()
    }
}
