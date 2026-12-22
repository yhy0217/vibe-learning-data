package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.okhttp.getFileName
import com.faire.webserver.ExtraMediaTypes
import okhttp3.MultipartReader
import okio.BufferedSource

private const val CONTENT_DISPOSITION_HEADER = "Content-Disposition"
private const val CONTENT_TYPE_HEADER = "Content-Type"
private const val SPREADSHEET_FIELD_NAME = "file"

private val FIELD_NAME_REGEX = """name="([^"]+)"""".toRegex()

internal class UploadedPart(
    val fieldName: String,
    /**
     * The name exactly as the client sent it. okhttp's reader decodes part headers as UTF-8, so unlike the monolith,
     * where Jersey hands the name over as ISO-8859-1, callers must not re-decode it: that would turn `café.jpg` into
     * `caf�.jpg` and break the match with the template cell and the client's per-file lookup.
     */
    val fileName: String?,
    val contentType: String?,
    val bytes: ByteArray,
)

internal object BulkProductsMultipartParts {
    /**
     * Reads up to one part past [maxParts] so the caller can reject an oversized request. With [maxBytesPerPart], each
     * part keeps at most that many bytes and the rest of it is skipped unread, so a caller that rejects anything over a
     * size limit can pass the limit plus one byte instead of holding a huge part in memory.
     */
    fun read(
        multipartReader: MultipartReader,
        fieldName: String,
        maxParts: Int,
        maxBytesPerPart: Long? = null,
    ): List<UploadedPart> = read(multipartReader, setOf(fieldName), maxParts, maxBytesPerPart)

    fun read(
        multipartReader: MultipartReader,
        fieldNames: Set<String>,
        maxParts: Int,
        maxBytesPerPart: Long? = null,
    ): List<UploadedPart> {
        val parts = mutableListOf<UploadedPart>()
        while (parts.size <= maxParts) {
            val part = multipartReader.nextPart() ?: break
            part.use { openPart ->
                val partFieldName = openPart.headers[CONTENT_DISPOSITION_HEADER]
                    ?.let { disposition -> FIELD_NAME_REGEX.find(disposition)?.groupValues?.get(1) }
                if (partFieldName != null && partFieldName in fieldNames) {
                    parts.add(
                        UploadedPart(
                            fieldName = partFieldName,
                            fileName = openPart.getFileName(),
                            contentType = openPart.headers[CONTENT_TYPE_HEADER],
                            bytes = maxBytesPerPart?.let { maxBytes -> openPart.body.readAtMost(maxBytes) }
                                ?: openPart.body.readByteArray(),
                        ),
                    )
                }
            }
        }
        return parts
    }

    fun readSpreadsheet(multipartReader: MultipartReader): UploadedPart {
        val spreadsheet = read(multipartReader, SPREADSHEET_FIELD_NAME, maxParts = 1).firstOrNull()
        requireRequestNotNull(spreadsheet) { MISSING_SPREADSHEET_MESSAGE }
        requireRequest(spreadsheet.contentType == ExtraMediaTypes.APPLICATION_SPREADSHEET) {
            INVALID_SPREADSHEET_TYPE_MESSAGE
        }
        return spreadsheet
    }

    private fun BufferedSource.readAtMost(byteCount: Long): ByteArray {
        request(byteCount)
        return readByteArray(minOf(byteCount, buffer.size))
    }

    const val INVALID_SPREADSHEET_TYPE_MESSAGE = "Invalid file type: only .xlsx files are accepted"
    const val MISSING_SPREADSHEET_MESSAGE = "Missing required file stream"
}
