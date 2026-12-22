package com.faire.layout.content_modules.providers

/**
 * Thrown by [ContentModuleProvider] when assembling a [com.faire.layout.content.Module] or
 * [com.faire.layout.content.Article] requires a row attribute that is missing from the underlying
 * DynamoDB row.
 */
internal class IncompleteContentModuleException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
