package com.faire.catalogs.bulk_products.images

import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.toTokenOrNull
import java.text.Normalizer
import java.time.Duration

private const val FOLDER_PREFIX = "photo-uploads/"
private const val MAX_NAME_UTF8_BYTES = 255
private val PATH_TOKEN_REGEX = Regex("^[A-Za-z0-9_-]+$")
private val DOT_SEGMENTS = setOf(".", "..")
private const val APPLE_DOUBLE_PREFIX = "._"
private val BIDI_CONTROLS = setOf('\u061C', '\u200E', '\u200F') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/**
 * Rules shared by the upload path and the mapper's copy for photos a brand uploads before any import run exists.
 *
 * For platform files (Shopify, Etsy, WooCommerce, N41) the photos are stored once under
 * `<brandToken>/photo-uploads/<documentToken>/<name>`, in the bucket that holds run photos, and the mapper job later
 * copies them into every run it maps from that upload. Both sides must agree on which path values, names and counts
 * are allowed, otherwise a photo accepted on upload could be skipped or land on a different key at copy time, so the
 * rules live here once.
 */
object PhotoUploads {
    /** An upload stores at most this many photos in its folder. */
    const val MAX_PHOTOS_PER_FOLDER = 20_000

    /** An upload stores at most this many bytes in its folder (15 GiB). */
    const val MAX_BYTES_PER_FOLDER = 15L * 1024 * 1024 * 1024

    /** A mapped run copies from at most this many of its upload's document folders. */
    const val MAX_FOLDERS_PER_RUN = 20

    /** A run gets at most this many photos from all its folders together. */
    const val MAX_PHOTOS_PER_RUN = 20_000

    /** The copy into a run runs at most this many object copies at a time. */
    const val MAX_PARALLEL_COPIES = 8

    /** The copy into a run stops this long after it starts, so one large upload cannot hold the mapper job. */
    val COPY_TIME_BUDGET: Duration = Duration.ofMinutes(30)

    /**
     * The copy also stops this long after the mapper job started, whichever comes first. The mapper queue's execution
     * timeout is one hour, so mapping, copy and submit stay under it however long the mapping took.
     */
    val COPY_DEADLINE_AFTER_JOB_START: Duration = Duration.ofMinutes(50)

    /** The only types this path stores, matching what the treatment photo step accepts. */
    val ACCEPTED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")

    /**
     * The document token arrives as a raw path segment and becomes part of an S3 key, so only plain token characters
     * are allowed: an encoded or literal `/`, or a `.`, could otherwise point the key at another folder.
     */
    fun parseDocumentPathToken(rawPathToken: String): Token<DOCUMENT>? {
        if (!PATH_TOKEN_REGEX.matches(rawPathToken)) return null
        return rawPathToken.toTokenOrNull<DOCUMENT>()
    }

    /**
     * The run photo path takes its run token from the same raw path segment and also builds an S3 key from it, so it
     * is held to the same characters. Unlike a plain token conversion, which only logs a bad id and takes the type from
     * the prefix, a value that is not a well-formed run token is refused so the caller can reject it before any write.
     */
    fun parseRunPathToken(rawPathToken: String): Token<BULK_PRODUCT_IMPORT_RUN>? {
        if (!PATH_TOKEN_REGEX.matches(rawPathToken)) return null
        return rawPathToken.toTokenOrNull<BULK_PRODUCT_IMPORT_RUN>()
    }

    /**
     * The key under the brand's prefix that holds one upload's photos. It always ends with `/` so that listing one
     * folder never also returns a folder whose document id starts the same way.
     */
    fun folderSubKey(documentToken: Token<DOCUMENT>): String = "$FOLDER_PREFIX${documentToken.id}/"

    /**
     * Decides whether a photo name can be stored as an S3 key and later copied to the same key in a run.
     *
     * Gets the UTF-8 name the client sent, whichever copy of the uploader read the request. NFC makes the same name
     * typed on different systems land on one key. Separators, control and bidi characters and dot segments are rejected
     * because they could change the key's folder or hide what the brand sees; `._` names are macOS metadata files, not
     * photos. The four spaces that stand for a folder level in a folded name stay spaces.
     */
    fun checkName(utf8FileName: String): PhotoUploadNameCheck {
        val name = Normalizer.normalize(utf8FileName, Normalizer.Form.NFC).trim()
        val rejection = findRejection(name)
        return if (rejection == null) PhotoUploadNameCheck.Accepted(name) else PhotoUploadNameCheck.Rejected(rejection)
    }

    /**
     * Decides what one run copies, in a stable order: the folders in the order given, and each folder's names in the
     * order listed, so a retried copy picks the same photos.
     *
     * A name is kept only when [checkName] accepts it unchanged, so the key copied from is the key written to. A name
     * already kept from an earlier folder is skipped because both would land on the same run key. Names past
     * [MAX_PHOTOS_PER_FOLDER] in a folder or [MAX_PHOTOS_PER_RUN] in the run are counted in
     * [PhotoCopySelection.leftOutOverCaps] so the brand can be told some photos were not used.
     */
    fun selectPhotosToCopy(folders: List<PhotoUploadFolderListing>): PhotoCopySelection {
        val keptNames = mutableSetOf<String>()
        val photos = mutableListOf<Pair<Token<DOCUMENT>, String>>()
        var leftOutOverCaps = 0
        for (folder in folders) {
            var keptInFolder = 0
            for (name in folder.names) {
                if (!isCopyable(name) || name in keptNames) continue
                if (keptInFolder >= MAX_PHOTOS_PER_FOLDER || photos.size >= MAX_PHOTOS_PER_RUN) {
                    leftOutOverCaps++
                    continue
                }
                keptNames += name
                photos += folder.documentToken to name
                keptInFolder++
            }
        }
        return PhotoCopySelection(photos = photos, leftOutOverCaps = leftOutOverCaps)
    }

    private fun isCopyable(name: String): Boolean = checkName(name) == PhotoUploadNameCheck.Accepted(name)

    private fun findRejection(name: String): PhotoUploadNameRejection? = when {
        name.isEmpty() -> PhotoUploadNameRejection.EMPTY
        name in DOT_SEGMENTS -> PhotoUploadNameRejection.DOT_SEGMENT
        '/' in name -> PhotoUploadNameRejection.SLASH
        '\\' in name -> PhotoUploadNameRejection.BACKSLASH
        name.any(::isControlCharacter) -> PhotoUploadNameRejection.CONTROL_CHARACTER
        name.any(::isBidiControl) -> PhotoUploadNameRejection.BIDI_CONTROL
        name.startsWith(APPLE_DOUBLE_PREFIX) -> PhotoUploadNameRejection.APPLE_DOUBLE_FILE
        name.toByteArray(Charsets.UTF_8).size > MAX_NAME_UTF8_BYTES -> PhotoUploadNameRejection.TOO_LONG
        else -> null
    }

    private fun isControlCharacter(char: Char): Boolean = char in '\u0000'..'\u001F' || char in '\u007F'..'\u009F'

    private fun isBidiControl(char: Char): Boolean = char in BIDI_CONTROLS
}

sealed interface PhotoUploadNameCheck {
    /** [name] is the normalized form, the one to store and copy under. */
    data class Accepted(val name: String) : PhotoUploadNameCheck

    data class Rejected(val reason: PhotoUploadNameRejection) : PhotoUploadNameCheck
}

enum class PhotoUploadNameRejection {
    EMPTY,
    DOT_SEGMENT,
    SLASH,
    BACKSLASH,
    CONTROL_CHARACTER,
    BIDI_CONTROL,
    APPLE_DOUBLE_FILE,
    TOO_LONG,
}

/** One upload folder as the copy sees it: its document and the photo names listed in it. */
data class PhotoUploadFolderListing(
    val documentToken: Token<DOCUMENT>,
    val names: List<String>,
)

/** The photos to copy into a run, each with the folder it comes from, and how many were left out over the caps. */
data class PhotoCopySelection(
    val photos: List<Pair<Token<DOCUMENT>, String>>,
    val leftOutOverCaps: Int,
)

/** How an image store's save into an upload folder ended, so a retried upload can tell its own photo from another. */
enum class PhotoUploadSaveOutcome {
    SAVED,
    ALREADY_SAVED,
    NAME_TAKEN,
}

/** A photo stored in an upload folder, as an image store lists it. */
data class PhotoUploadObject(
    val name: String,
    val sizeBytes: Long,
)

/**
 * A folder's photo count and bytes while one upload request adds to it, starting from the folder's listing, so every
 * photo in the request is held to [PhotoUploads.MAX_PHOTOS_PER_FOLDER] and [PhotoUploads.MAX_BYTES_PER_FOLDER] without
 * listing the folder again. A name already in the folder is counted once, since saving it again stores nothing new.
 */
class PhotoUploadFolderUsage(listing: List<PhotoUploadObject>) {
    private val names = listing.mapTo(mutableSetOf()) { it.name }

    var photoCount: Int = listing.size
        private set

    var bytes: Long = listing.sumOf { it.sizeBytes }
        private set

    operator fun contains(name: String): Boolean = name in names

    fun fits(sizeBytes: Long): Boolean {
        return photoCount < PhotoUploads.MAX_PHOTOS_PER_FOLDER && bytes + sizeBytes <= PhotoUploads.MAX_BYTES_PER_FOLDER
    }

    fun add(name: String, sizeBytes: Long) {
        if (names.add(name)) {
            photoCount++
            bytes += sizeBytes
        }
    }
}
