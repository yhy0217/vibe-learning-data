package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.RegexQueryInterceptor
import jakarta.inject.Named

private val SELECT_ANY_TABLE_QUERY_REGEX = Regex(
    "SELECT\\s+.+\\bFROM\\b\\s+",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)

internal object SelectAnyTableRegexQueryInterceptorModule : KAbstractModule() {
    override fun configure() {
        install(RegexQueryInterceptor.Module(Named("selectComponent"), SELECT_ANY_TABLE_QUERY_REGEX))
    }
}
