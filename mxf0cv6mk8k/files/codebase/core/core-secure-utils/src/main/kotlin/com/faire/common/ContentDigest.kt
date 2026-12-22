package com.faire.common

import java.security.MessageDigest
import java.util.Base64

/**
 * Produces non-cryptographic content fingerprints (ETags, cache keys, dedup identifiers, etc.).
 *
 * This is NOT for security-sensitive hashing (passwords, signatures). Use [SecureHasher] or HMAC
 * utilities for those.
 *
 * ## Usage
 *
 * For **transient outputs** (ETags, cache keys, dedup checks) that should always use the latest
 * recommended algorithm:
 * ```
 * val fingerprint = ContentDigest.hex(input, DigestVersion.LATEST)
 * ```
 *
 * For **persisted or externally shared outputs** (DB columns, URLs sent in emails, API responses
 * used as identifiers), pin to a specific [DigestVersion] to prevent algorithm upgrades from
 * silently changing stored values:
 * ```
 * val id = ContentDigest.hex(input, DigestVersion.SHA_256)
 * ```
 */
object ContentDigest {

    fun hex(input: String, version: DigestVersion): String =
        hex(input.toByteArray(Charsets.UTF_8), version)

    fun hex(input: ByteArray, version: DigestVersion): String =
        digest(input, version).joinToString("") { "%02x".format(it) }

    fun base64(input: String, version: DigestVersion): String =
        base64(input.toByteArray(Charsets.UTF_8), version)

    fun base64(input: ByteArray, version: DigestVersion): String =
        Base64.getEncoder().encodeToString(digest(input, version))

    private fun digest(input: ByteArray, version: DigestVersion): ByteArray =
        MessageDigest.getInstance(version.algorithm).digest(input)
}

enum class DigestVersion(internal val algorithm: String) {
    @Deprecated(
        "MD5 has known collision vulnerabilities. Migrate to SHA_256." +
            " Only use for backward compatibility during data migration.",
    )
    MD5("MD5"),

    SHA_256("SHA-256"),
    ;

    companion object {
        /**
         * May change without notice when algorithm upgrades are needed.
         *
         * Only use for transient outputs (ETags, cache keys).
         * Pin to a specific version for persisted data.
         */
        val LATEST = SHA_256
    }
}
