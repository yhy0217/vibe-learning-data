package com.faire.misk.extractors

import com.faire.misk.PathParamUrlDecoded
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.FeatureBinding
import misk.web.FeatureBinding.Claimer
import misk.web.FeatureBinding.Subject
import misk.web.PathPattern
import misk.web.extractors.StringConverter
import java.net.URLDecoder
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation

/** Binds parameters annotated [PathParamUrlDecoded] to URL-decoded path segments. */
internal class PathParamUrlDecodedFeatureBinding private constructor(
    private val parameters: List<ParameterBinding>,
) : FeatureBinding {
    override fun beforeCall(subject: Subject) {
        for (element in parameters) {
            element.bind(subject)
        }
    }

    @Singleton
    internal class Factory @Inject constructor() : FeatureBinding.Factory {
        override fun create(
            action: Action,
            pathPattern: PathPattern,
            claimer: Claimer,
            stringConverterFactories: List<StringConverter.Factory>,
        ): FeatureBinding? {
            val bindings = action.parameters.mapNotNull { it.toParameterBinding(pathPattern) }
            if (bindings.isEmpty()) return null

            // Check for duplicate parameter names
            val parameterNames = bindings.map { it.parameterName }
            val duplicateNames = parameterNames.groupBy { it }
                .filter { it.value.size > 1 }
                .keys

            require(duplicateNames.isEmpty()) {
                "Duplicate @PathParamUrlDecoded parameter names found: ${duplicateNames.joinToString()}. " +
                    "Each @PathParamUrlDecoded parameter must have a unique name. " +
                    "Fix by either using different names in the annotations or using the parameter name as fallback."
            }

            for (binding in bindings) {
                claimer.claimParameter(binding.parameter)
            }

            return PathParamUrlDecodedFeatureBinding(bindings)
        }
    }
}

private fun KParameter.toParameterBinding(pathPattern: PathPattern): ParameterBinding? {
    val annotation = findAnnotation<PathParamUrlDecoded>() ?: return null
    val name = annotation.value.ifBlank { name }

    val patternIndex = pathPattern.variableNames.indexOf(name)
    if (patternIndex == -1) return null

    // For now, we only support String parameters
    check(type.classifier == String::class) {
        "@PathParamUrlDecoded must annotate type String, but was $type"
    }

    return ParameterBinding(patternIndex, this, name)
}

private class ParameterBinding(
    val patternIndex: Int,
    val parameter: KParameter,
    val parameterName: String?,
) {
    fun bind(subject: Subject) {
        val pathParam = subject.pathMatcher.group(patternIndex + 1)
        // URL decode the path parameter before converting
        val decodedPathParam = URLDecoder.decode(pathParam, "UTF-8")
        // For now, we only support String parameters
        subject.setParameter(parameter, decodedPathParam)
    }
}
