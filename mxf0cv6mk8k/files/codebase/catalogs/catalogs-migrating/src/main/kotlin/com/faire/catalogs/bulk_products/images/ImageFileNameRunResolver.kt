package com.faire.catalogs.bulk_products.images

/**
 * Decides which file names a space-separated run in an image cell refers to. Brands both list several files with
 * spaces between them and name single files with spaces in them, so a run is read as one name only where the
 * uploaded files say so: neighbouring pieces are joined when the joined name matches an uploaded file and none of
 * the pieces does on its own. A placeholder piece such as `-` can be part of an uploaded name, as in
 * `Product - Blue.jpg`, so it is dropped only when no joined name that includes it matches, which reads
 * `IMG_1.jpg - IMG_2.jpg` as two names. A stretch that is the full name of a photo dropped inside a folder, as Product
 * Images hands it back (`Shoot A IMG_1.jpg`), is read as that one name first, even when a piece such as `IMG_1.jpg`
 * also names another upload on its own.
 */
internal object ImageFileNameRunResolver {
    fun resolve(run: String, uploadedNames: ImageFileNameLookup): List<String> {
        val pieces = run.split(' ').filter { it.isNotEmpty() }
        if (pieces.size < 2) {
            return listOf(run)
        }

        val pieceIsPlaceholder = pieces.map { ImageCellPlaceholders.isPlaceholder(it, uploadedNames::matches) }
        val pieceMatches = pieces.map { uploadedNames.matches(it) }
        val resolved = mutableListOf<String>()
        var start = 0
        while (start < pieces.size) {
            val foldedFullNameEnd = longestStretchEnd(pieces, start, uploadedNames, { false }, uploadedNames::matchesFoldedFullName)
            val joinedEnd = when {
                foldedFullNameEnd != null -> foldedFullNameEnd
                pieceMatches[start] -> null
                else -> longestStretchEnd(pieces, start, uploadedNames, { pieceMatches[it] }, uploadedNames::matches)
            }
            if (joinedEnd == null && pieceIsPlaceholder[start]) {
                start++
                continue
            }

            val end = joinedEnd ?: (start + 1)
            resolved += pieces.subList(start, end).joinToString(separator = " ")
            start = end
        }
        return resolved
    }

    /**
     * A stretch never grows past a piece it [stopsAt], such as one that matches on its own, and stops growing once the
     * pieces before its last are longer than any uploaded name, which keeps a long run from being joined in quadratic
     * time.
     */
    private fun longestStretchEnd(
        pieces: List<String>,
        start: Int,
        uploadedNames: ImageFileNameLookup,
        stopsAt: (Int) -> Boolean,
        matches: (String) -> Boolean,
    ): Int? {
        var longestEnd: Int? = null
        var joined = pieces[start]
        var end = start + 1
        while (end < pieces.size && !stopsAt(end) && joined.length <= uploadedNames.longestNameLength) {
            joined = "$joined ${pieces[end]}"
            end++
            if (matches(joined)) {
                longestEnd = end
            }
        }
        return longestEnd
    }
}

/**
 * What the resolver needs to know about a run's uploaded files, kept apart from how they are compared so a test can
 * see which joined names a run makes the resolver look up.
 */
internal interface ImageFileNameLookup {
    val longestNameLength: Int

    fun matches(candidate: String): Boolean

    /** Whether [candidate] is the full name of a folded upload with each folder break read as one space. */
    fun matchesFoldedFullName(candidate: String): Boolean = false
}

/**
 * The stored upload keys of a run, normalized once per cell and compared the way the bulk image matchers compare
 * them (ignoring case and reading spaces as underscores, with or without the file extension), so a name resolved
 * here is one the matcher will then find. A key folded from a dropped folder also matches by the names
 * [FolderFoldedImageKey.alternativeNamesOf] gives it, as the matchers try them. Callers pass the stored upload keys.
 */
internal class UploadedImageFileNames(uploadedFileNames: Set<String>) : ImageFileNameLookup {
    private val wholeNames = uploadedFileNames.mapTo(mutableSetOf()) { it.normalizeFileName() }
    private val foldedNames = wholeNames.filter { FolderFoldedImageKey.isFolded(it) }
    private val collapsedNames = foldedNames.mapTo(mutableSetOf()) { FolderFoldedImageKey.collapsedOf(it) }
    private val collapsedNamesWithoutExtension = collapsedNames.mapTo(mutableSetOf()) { it.removeFileExtension() }
    private val names = wholeNames + foldedNames.flatMap { FolderFoldedImageKey.alternativeNamesOf(it) }
    private val namesWithoutExtension = names.mapTo(mutableSetOf()) { it.removeFileExtension() }
    val namesWithAndWithoutExtension = names + namesWithoutExtension
    override val longestNameLength = names.maxOfOrNull { it.length } ?: 0

    override fun matches(candidate: String): Boolean = candidate.normalizeFileName().isIn(names, namesWithoutExtension)

    override fun matchesFoldedFullName(candidate: String): Boolean {
        return candidate.normalizeFileName().isIn(collapsedNames, collapsedNamesWithoutExtension)
    }
}

private fun String.isIn(names: Set<String>, namesWithoutExtension: Set<String>): Boolean {
    return this in names || this in namesWithoutExtension || removeCandidateFileExtension() in namesWithoutExtension
}

private fun String.normalizeFileName(): String = lowercase().replace(' ', '_')

private fun String.removeFileExtension(): String = substringBeforeLast('.')

/**
 * Text after a candidate's last `.` counts as an extension only when it holds no space or underscore. Otherwise a
 * word after a file name, as in `Blue Mug.jpg Red`, would be read as part of the extension and joined into the name.
 */
private fun String.removeCandidateFileExtension(): String {
    val extension = substringAfterLast('.', missingDelimiterValue = "")
    return if (extension.any { it == ' ' || it == '_' }) this else substringBeforeLast('.')
}
