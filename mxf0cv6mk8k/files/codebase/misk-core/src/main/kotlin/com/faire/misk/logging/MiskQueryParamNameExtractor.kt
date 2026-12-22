package com.faire.misk.logging

import com.faire.webserver.logging.QueryParamNameExtractor
import misk.web.QueryParam
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation

internal object MiskQueryParamNameExtractor : QueryParamNameExtractor {
    override fun extractQueryParamName(parameter: KParameter): String? {
        return parameter.findAnnotation<QueryParam>()?.value
    }
}
