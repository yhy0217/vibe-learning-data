package com.faire.search_suggestions.producers.typeahead

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FUNCTION)
internal annotation class NeedsBrandMetadata
