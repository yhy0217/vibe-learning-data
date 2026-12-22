package com.faire.search_suggestions.producers.typeahead

import jakarta.inject.Qualifier

/**
 * Qualifies the typeahead `requestId` input on the producer graph so the framework can
 * distinguish it from other `String` graph inputs (e.g. `query`).
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FUNCTION)
internal annotation class TypeaheadRequestId
