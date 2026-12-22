package com.faire.misk.web.exception

/**
 * Throw this to return an empty 204 response to the client.
 * Misk doesn't have any other way to return this.
 *
 * This should rarely be used, prefer to return an empty proto response object.
 */
class EmptyResponseException : Exception()
