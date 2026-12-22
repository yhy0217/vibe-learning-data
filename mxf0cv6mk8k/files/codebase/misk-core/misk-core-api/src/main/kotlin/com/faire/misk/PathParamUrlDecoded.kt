package com.faire.misk

/**
 * Binds a URL-decoded path parameter to an action parameter.
 *
 * This annotation works similarly to [misk.web.PathParam] but automatically
 * URL-decodes the path parameter value before binding it to the action parameter.
 * This ensures consistent behavior with Jersey and handles cases where path
 * parameters contain encoded characters (e.g., spaces as %20).
 *
 * Example:
 * ```kotlin
 * @Get("/search/{searchTerm}")
 * fun search(@PathParamUrlDecoded("searchTerm") searchTerm: String): SearchResponse {
 *   // searchTerm will be URL-decoded, so "candy%20candle" becomes "candy candle"
 * }
 * ```
 *
 * @param value The name of the path parameter. If blank, uses the parameter name.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class PathParamUrlDecoded(val value: String = "")
