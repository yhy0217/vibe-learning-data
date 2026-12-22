package com.faire.layout.seo

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.io.FilenameUtils
import org.joda.time.DateTimeZone
import java.net.URL

/**
 * Mints pre-signed S3 PUT URLs that let the Nectiv third party upload AEO monitoring files into the
 * `temp-deleted-after-30-days` bucket, partitioned by UTC upload date under the `nectiv/` prefix.
 *
 * Each URL is bound (via SigV4 signature) to exactly one S3 object key —
 * `nectiv/<UTC YYYY-MM-DD>/<fileName>` — so S3 itself enforces the prefix and date-folder
 * restriction even if a caller tries to substitute another key when uploading.
 *
 * Authentication of Nectiv as the caller is handled upstream by the `@ExternalServiceSession`
 * filter on the WebAction; this service trusts that the caller has already been authenticated.
 */
@Singleton
@OpenForTesting
internal class NectivAeoMonitoringService @Inject constructor(
    private val s3Client: S3Client,
    private val clock: Clock,
) {
    fun getSignedUploadUrl(fileName: String): URL {
        val validatedFileName = validateFileName(fileName)
        val uploadDate = clock.currentDateTime().withZone(DateTimeZone.UTC).toLocalDate().toString()
        val objectKey = "$NECTIV_FOLDER/$uploadDate/$validatedFileName"
        return s3Client.getSignedUploadUrl(BUCKET_LOGICAL_NAME, objectKey)
    }

    private fun validateFileName(fileName: String): String {
        // Generic "Invalid file name" message — the endpoint is publicly reachable so we avoid
        // disclosing the exact validation rule that tripped.
        val nonBlankFileName = requireRequestNotNullOrBlank(fileName) { INVALID_FILE_NAME_MESSAGE }
        requireRequest(nonBlankFileName.length <= MAX_FILE_NAME_LENGTH) { INVALID_FILE_NAME_MESSAGE }
        requireRequest(nonBlankFileName.none { it.isPathSeparatorOrControl() }) { INVALID_FILE_NAME_MESSAGE }
        // Reject any whitespace — a leading space in particular would produce an S3 key like
        // `nectiv/<date>/ report.json` while a downstream reader looking up `report.json` would miss it.
        requireRequest(nonBlankFileName.none { it.isWhitespace() }) { INVALID_FILE_NAME_MESSAGE }
        requireRequest(!nonBlankFileName.contains(PARENT_PATH_SEGMENT)) { INVALID_FILE_NAME_MESSAGE }
        // Reject leading dot to prevent dotfiles like `.json` (extension only, no base name).
        requireRequest(!nonBlankFileName.startsWith('.')) { INVALID_FILE_NAME_MESSAGE }
        requireRequest(nonBlankFileName.endsWith(JSON_EXTENSION, ignoreCase = true)) { INVALID_FILE_NAME_MESSAGE }
        // Defense in depth: any path-traversal or normalization-sensitive sequence the earlier rules
        // missed will cause FilenameUtils.normalize to either return null or rewrite the input.
        requireRequest(FilenameUtils.normalize(nonBlankFileName) == nonBlankFileName) { INVALID_FILE_NAME_MESSAGE }
        return nonBlankFileName
    }

    /**
     * True if this `Char` would cause the supplied file name to escape the intended
     * `nectiv/<date>/<fileName>` S3 key — either by introducing a path component (`/`, `\`) or by
     * embedding a control character (NUL, newline, etc.) that S3, downstream URL parsers, or shell
     * tooling could mishandle. Combining both rules in one predicate lets the caller scan the file
     * name in a single `none { ... }` pass.
     */
    private fun Char.isPathSeparatorOrControl(): Boolean = this == '/' || this == '\\' || isISOControl()

    companion object {
        /**
         * Logical bucket name. [S3Client.bucketName] applies the `faire-us-east-1-<infrastructure>-`
         * prefix at runtime, yielding `faire-us-east-1-production-temp-deleted-after-30-days` in
         * production and `faire-us-east-1-staging-temp-deleted-after-30-days` in staging.
         */
        const val BUCKET_LOGICAL_NAME = "temp-deleted-after-30-days"

        const val NECTIV_FOLDER = "nectiv"

        private const val JSON_EXTENSION = ".json"
        private const val PARENT_PATH_SEGMENT = ".."
        private const val MAX_FILE_NAME_LENGTH = 200
        private const val INVALID_FILE_NAME_MESSAGE = "Invalid file name"
    }
}
