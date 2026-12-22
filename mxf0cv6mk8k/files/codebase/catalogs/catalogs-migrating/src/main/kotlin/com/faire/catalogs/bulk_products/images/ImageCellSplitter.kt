package com.faire.catalogs.bulk_products.images

/**
 * Turns a spreadsheet image cell into the references the bulk image matchers look up, so both bulk uploaders read
 * joined cells (several URLs or file names separated by commas, semicolons, pipes or newlines) the same way with one
 * call per cell.
 *
 * Callers pass the run's stored upload keys. They decide whether a bare `0` or `1` is a file name or a spreadsheet
 * placeholder, and whether `Blue Mug.jpg` is one file or two. File names without an image extension are kept,
 * because the matchers accept a name written without its extension. Each reference is returned once, in the order it
 * first appears, even when a run or a later run repeats it.
 */
object ImageCellSplitter {
    fun split(cell: String, uploadedFileNames: Set<String>): List<String> {
        return split(cell, UploadedImageFileNames(uploadedFileNames))
    }

    /** For callers that split many cells against one run's uploads, so the uploads are normalized once. */
    internal fun split(cell: String, uploadedNames: UploadedImageFileNames): List<String> {
        return ImageCellParser.parse(
            cell = cell,
            uploadedFileNames = uploadedNames.namesWithAndWithoutExtension,
            keepNamesWithoutImageExtension = true,
        ).flatMap { item ->
            when (item) {
                is ImageCellItem.Url -> listOf(item.url.toString())
                is ImageCellItem.FileNameCandidate -> ImageFileNameRunResolver.resolve(item.run, uploadedNames)
            }
        }.distinct()
    }
}
