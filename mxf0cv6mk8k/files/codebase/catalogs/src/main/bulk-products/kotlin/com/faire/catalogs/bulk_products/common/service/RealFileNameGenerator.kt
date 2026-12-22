package com.faire.catalogs.bulk_products.common.service

import com.faire.common.SecureRandomString
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Generates a file name with a random suffix.
 */
@Singleton
class RealFileNameGenerator @Inject internal constructor() : FileNameGenerator {
    override fun withRandomSuffix(prefix: String, suffix: String): String {
        val randomChars = SecureRandomString.random(20)
        return "$prefix-$randomChars$suffix"
    }
}
