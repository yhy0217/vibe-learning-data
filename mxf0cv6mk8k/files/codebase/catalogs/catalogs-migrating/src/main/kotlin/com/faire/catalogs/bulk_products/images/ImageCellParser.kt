package com.faire.catalogs.bulk_products.images

import com.google.common.io.Files
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.nibor.autolink.LinkExtractor
import org.nibor.autolink.LinkSpan
import org.nibor.autolink.LinkType
import java.util.EnumSet

private const val TOKEN_SEPARATORS = ",;|\r\n\t"
private const val URL_ITEM_SEPARATORS = ",;|"
private const val MAX_TOKEN_LENGTH = 2048
private const val MAX_SEPARATORS = 1000
private const val QUOTES_AND_SPACES = " \"'\u201C\u201D\u2018\u2019"
private const val OPENING_BRACKETS = "([<"
private const val CLOSING_BRACKETS = ")]>"
private const val NO_PARTNER = -1

private val UNICODE_SPACE_REGEX = Regex("[\u00A0\u2007\u202F\u3000]")
private val URL_CHUNK_SEPARATOR_REGEX =
    Regex("""(?<![,;|\s])(?:[,;|]|\s)++(?=["'\u201C\u2018(\[<]?[A-Za-z][A-Za-z0-9+.-]*://)""")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "tif", "tiff", "bmp", "heic")
private val ID_LIKE_SEGMENT_REGEX = Regex("""^(?:\d{5,}|(?=[0-9a-f-]*\d)[0-9a-f-]{8,})$""", RegexOption.IGNORE_CASE)
private val SCHEMELESS_URL_REGEX = Regex("""^(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}(?::\d+)?/\S*$""")
private val URL_EXTRACTOR = LinkExtractor.builder().linkTypes(EnumSet.of(LinkType.URL)).build()

sealed interface ImageCellItem {
    data class Url(val url: HttpUrl) : ImageCellItem

    data class FileNameCandidate(val run: String, val pieces: List<String>) : ImageCellItem
}

class TooManyImageCellSeparatorsException(separatorCount: Int) :
    IllegalArgumentException("Image cell has $separatorCount separators, more than the limit of $MAX_SEPARATORS")

object ImageCellParser {
    /**
     * [uploadedFileNames] are the run's upload names in the matchers' form (lowercase, spaces as underscores), with and
     * without their extensions.
     * [keepNamesWithoutImageExtension] is for callers whose matcher also accepts a file name written without its
     * extension: it keeps every token that holds a letter or digit and isn't a placeholder or URL.
     */
    fun parse(
        cell: String,
        uploadedFileNames: Set<String> = setOf(),
        keepNamesWithoutImageExtension: Boolean = false,
    ): List<ImageCellItem> {
        val normalizedCell = UNICODE_SPACE_REGEX.replace(cell, " ")
        requireSeparatorCountWithinLimit(normalizedCell)
        return URL_CHUNK_SEPARATOR_REGEX.split(normalizedCell)
            .flatMap { parseChunk(it, uploadedFileNames, keepNamesWithoutImageExtension) }
            .distinct()
    }

    private fun requireSeparatorCountWithinLimit(cell: String) {
        val separatorCount = cell.count { it in URL_ITEM_SEPARATORS || it.isWhitespace() }
        if (separatorCount > MAX_SEPARATORS) {
            throw TooManyImageCellSeparatorsException(separatorCount)
        }
    }

    private fun parseChunk(
        chunk: String,
        uploadedFileNames: Set<String>,
        keepNamesWithoutImageExtension: Boolean,
    ): List<ImageCellItem> {
        val items = mutableListOf<ImageCellItem>()
        var textStart = 0
        URL_EXTRACTOR.extractLinks(chunk).forEach { link ->
            items += parseText(
                chunk.substring(textStart, link.beginIndex),
                uploadedFileNames,
                keepNamesWithoutImageExtension,
            )
            val urlEnd = urlEndIndex(chunk, link, uploadedFileNames)
            chunk.substring(link.beginIndex, urlEnd).toHttpUrlOrNull()?.let { items += ImageCellItem.Url(it) }
            textStart = urlEnd
        }
        items += parseText(chunk.substring(textStart), uploadedFileNames, keepNamesWithoutImageExtension)
        return items
    }

    private fun urlEndIndex(chunk: String, link: LinkSpan, uploadedFileNames: Set<String>): Int {
        val url = chunk.substring(link.beginIndex, link.endIndex)
        val embeddedItemSeparator = embeddedItemSeparatorIndex(url)
        return if (embeddedItemSeparator != null) {
            link.beginIndex + embeddedItemSeparator
        } else {
            rejoinedUrlEndIndex(chunk, link, url, uploadedFileNames)
        }
    }

    private fun rejoinedUrlEndIndex(chunk: String, link: LinkSpan, url: String, uploadedFileNames: Set<String>): Int {
        val tailEnd = chunk.indexOfAny(TOKEN_SEPARATORS.toCharArray(), startIndex = link.endIndex)
            .takeIf { it >= 0 } ?: chunk.length
        val tail = chunk.substring(link.endIndex, tailEnd).trimEnd { it in QUOTES_AND_SPACES || it in CLOSING_BRACKETS }
        return if (isUrlCutAtSpace(url, tail, uploadedFileNames)) link.endIndex + tail.length else link.endIndex
    }

    private fun embeddedItemSeparatorIndex(url: String): Int? {
        val pathEnd = url.indexOfAny(charArrayOf('?', '#')).takeIf { it >= 0 } ?: url.length
        var segmentStart = 0
        for (index in 0 until pathEnd) {
            val char = url[index]
            if (char in URL_ITEM_SEPARATORS &&
                hasImageExtension(url.substring(segmentStart, index)) &&
                isStandaloneItem(firstItem(url, index + 1))
            ) {
                return index
            }
            if (char == '/' || char in URL_ITEM_SEPARATORS) {
                segmentStart = index + 1
            }
        }
        return null
    }

    private fun firstItem(url: String, startIndex: Int): String {
        val itemStart = (startIndex until url.length).firstOrNull { url[it] !in URL_ITEM_SEPARATORS } ?: url.length
        val itemEnd = url.indexOfAny(URL_ITEM_SEPARATORS.toCharArray(), startIndex = itemStart)
            .takeIf { it >= 0 } ?: url.length
        return url.substring(itemStart, itemEnd)
    }

    private fun isStandaloneItem(token: String): Boolean {
        return SCHEMELESS_URL_REGEX.matches(token) || ('/' !in token && hasImageExtension(token))
    }

    private fun isUrlCutAtSpace(url: String, tail: String, uploadedFileNames: Set<String>): Boolean {
        val lastSegment = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty()
        return tail.startsWith(' ') &&
            '/' !in tail &&
            url.none { it == '?' || it == '#' } &&
            !namesUploadedFile(tail.trim(), uploadedFileNames) &&
            lastSegment.isNotEmpty() &&
            !ID_LIKE_SEGMENT_REGEX.matches(lastSegment) &&
            !hasImageExtension(lastSegment) &&
            hasImageExtension(tail)
    }

    /**
     * A tail that names an uploaded file, whole or by any of its space-separated pieces, is file names written after
     * the URL rather than the rest of its path. Names are compared the way the matchers compare them.
     */
    private fun namesUploadedFile(tail: String, uploadedFileNames: Set<String>): Boolean {
        return (listOf(tail) + tail.split(' ')).any { name ->
            val normalized = name.lowercase().replace(' ', '_')
            normalized.isNotEmpty() &&
                (normalized in uploadedFileNames || normalized.substringBeforeLast('.') in uploadedFileNames)
        }
    }

    internal fun hasImageExtension(name: String): Boolean {
        return Files.getFileExtension(name).lowercase() in IMAGE_EXTENSIONS
    }

    private fun parseText(
        text: String,
        uploadedFileNames: Set<String>,
        keepNamesWithoutImageExtension: Boolean,
    ): List<ImageCellItem> {
        return text.split(*TOKEN_SEPARATORS.toCharArray())
            .filter { it.length <= MAX_TOKEN_LENGTH }
            .mapNotNull { parseToken(trimWrapping(it), uploadedFileNames, keepNamesWithoutImageExtension) }
    }

    private fun trimWrapping(token: String): String {
        val partners = bracketPartnerIndices(token)
        var start = 0
        var end = token.length
        while (start < end) {
            val first = token[start]
            val last = token[end - 1]
            when {
                first in QUOTES_AND_SPACES || isUnmatchedBracket(first, partners[start]) -> start++
                last in QUOTES_AND_SPACES || isUnmatchedBracket(last, partners[end - 1]) -> end--
                first in OPENING_BRACKETS && partners[start] == end - 1 -> {
                    start++
                    end--
                }
                else -> break
            }
        }
        return token.substring(start, end)
    }

    private fun isUnmatchedBracket(char: Char, partner: Int): Boolean {
        return (char in OPENING_BRACKETS || char in CLOSING_BRACKETS) && partner == NO_PARTNER
    }

    private fun bracketPartnerIndices(token: String): IntArray {
        val partners = IntArray(token.length) { NO_PARTNER }
        val openIndicesByType = List(OPENING_BRACKETS.length) { ArrayDeque<Int>() }
        for ((index, char) in token.withIndex()) {
            val openingType = OPENING_BRACKETS.indexOf(char)
            val closingType = CLOSING_BRACKETS.indexOf(char)
            if (openingType >= 0) {
                openIndicesByType[openingType].addLast(index)
            } else if (closingType >= 0) {
                val openIndex = openIndicesByType[closingType].removeLastOrNull()
                if (openIndex != null) {
                    partners[openIndex] = index
                    partners[index] = openIndex
                }
            }
        }
        return partners
    }

    private fun parseToken(
        token: String,
        uploadedFileNames: Set<String>,
        keepNamesWithoutImageExtension: Boolean,
    ): ImageCellItem? {
        return when {
            ImageCellPlaceholders.isPlaceholder(token) { it in uploadedFileNames } -> null
            SCHEMELESS_URL_REGEX.matches(token) -> "https://$token".toHttpUrlOrNull()?.let { ImageCellItem.Url(it) }
            hasImageExtension(token) ||
                token in uploadedFileNames ||
                (keepNamesWithoutImageExtension && token.any { it.isLetterOrDigit() }) ->
                ImageCellItem.FileNameCandidate(run = token, pieces = token.split(' ').filter { it.isNotEmpty() })
            else -> null
        }
    }
}
