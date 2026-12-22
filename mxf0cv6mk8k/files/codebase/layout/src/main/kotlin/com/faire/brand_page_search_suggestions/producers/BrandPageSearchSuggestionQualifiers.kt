package com.faire.brand_page_search_suggestions.producers

import jakarta.inject.Qualifier
import kotlin.annotation.AnnotationRetention
import kotlin.annotation.AnnotationTarget
import kotlin.annotation.Retention
import kotlin.annotation.Target

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageRecentSearchSuggestionItems

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageTrendingSearchSuggestionItems

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageProductSuggestionItems

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageSearchSuggestionsCapitalizedProducts

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageSearchSuggestionsProducts

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(allowedTargets = [AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.FUNCTION])
internal annotation class BrandPageSearchSuggestionsBrand
