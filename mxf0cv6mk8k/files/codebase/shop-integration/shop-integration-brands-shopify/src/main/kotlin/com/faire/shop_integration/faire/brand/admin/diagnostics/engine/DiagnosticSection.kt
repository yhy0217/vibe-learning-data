package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import kotlin.reflect.KClass

internal class DiagnosticSection<T : Any>(
    val name: String,
    val type: KClass<T>,
) {
    override fun toString(): String = name

    companion object {
        inline fun <reified T : Any> of(name: String): DiagnosticSection<T> = DiagnosticSection(name, T::class)
    }
}
