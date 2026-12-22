package com.faire.misk.extractors

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.FeatureBinding
import misk.web.PathPattern
import misk.web.extractors.StringConverter
import okio.BufferedSource
import kotlin.reflect.KParameter
import kotlin.reflect.full.findAnnotation

internal class RawRequestBodyExtractor(
    private val parameter: KParameter,
) : FeatureBinding {
    override fun beforeCall(subject: FeatureBinding.Subject) {
        val requestBody = subject.httpCall.takeRequestBody()!!
        subject.setParameter(
            parameter,
            if (parameter.type.classifier == String::class) {
                requestBody.readString(Charsets.UTF_8)
            } else {
                requestBody
            },
        )
    }

    @Singleton
    internal class Factory @Inject constructor() : FeatureBinding.Factory {
        override fun create(
            action: Action,
            pathPattern: PathPattern,
            claimer: FeatureBinding.Claimer,
            stringConverterFactories: List<StringConverter.Factory>,
        ): FeatureBinding? {
            val parameter = action.parameters.firstOrNull { it.findAnnotation<RawRequestBody>() != null } ?: return null
            check(
                parameter.type.classifier == String::class ||
                    parameter.type.classifier == BufferedSource::class,
            ) {
                "@RawRequestBody must annotate type String or BufferedSource"
            }
            claimer.claimParameter(parameter)
            claimer.claimRequestBody()
            return RawRequestBodyExtractor(parameter)
        }
    }
}
