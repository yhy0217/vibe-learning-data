package com.faire.core.event

import com.google.inject.TypeLiteral
import com.squareup.moshi.Types
import java.lang.reflect.ParameterizedType

internal fun TypeLiteral<out EventConsumer<*>>.eventClass(): Class<out Event> {
    val typedClass = getSupertype(EventConsumer::class.java).type as ParameterizedType
    @Suppress("UNCHECKED_CAST")
    return Types.getRawType(typedClass.actualTypeArguments.single()) as Class<out Event>
}
