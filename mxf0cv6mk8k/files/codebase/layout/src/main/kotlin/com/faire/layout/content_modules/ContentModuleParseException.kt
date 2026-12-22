package com.faire.layout.content_modules

internal class ContentModuleParseException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)
