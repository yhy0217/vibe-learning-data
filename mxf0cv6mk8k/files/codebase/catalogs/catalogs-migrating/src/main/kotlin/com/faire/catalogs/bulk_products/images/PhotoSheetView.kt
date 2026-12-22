package com.faire.catalogs.bulk_products.images

import com.faire.common.ContentDigest
import com.faire.common.DigestVersion

/**
 * The parts of a whole sheet the photo resolver reads, in plain types so both bulk uploaders can build it from their
 * own row classes. Every product is a separate claimant, so the caller groups rows exactly as it splits them into
 * product jobs.
 */
data class PhotoSheetView(val products: List<PhotoSheetProduct>)

/**
 * [firstRowNumber] names the product in the resolver's result and must be unique in the sheet. [isUpdate] marks a row
 * with a Product Token: an existing product competes for photos, so a photo it could own is never given to another
 * product, but it receives none from the automatic rules.
 *
 * [style] is the exact style a mapper knows for the product, such as a style from N41, the wholesale ERP many apparel
 * brands export their line sheets from, so photos named after it match without guessing the style from the option
 * SKUs. It is null for a sheet without the style code column.
 */
data class PhotoSheetProduct(
    val firstRowNumber: Int,
    val isUpdate: Boolean,
    val name: String?,
    val rows: List<PhotoSheetRow>,
    val style: String? = null,
) {
    /**
     * A product with a row that names a photo is left to its image cells and gets no automatic photo. A cell holding
     * only "no image" placeholders such as `N/A` or `-` names none, as the cell parser reads it, while a cell too long
     * to split is taken to name one.
     */
    internal fun hasImageCells(uploadedNames: UploadedImageFileNames): Boolean {
        return rows.any { row -> row.imageCells.any { cell -> cell.namesPhoto(uploadedNames) } }
    }
}

/**
 * [imageCells] are the raw Product Images and Option Image texts of the row; a cell that fails to parse is absent.
 * [rowNumber] names the row's option when a photo is matched to it. [optionValues] are the row's option values in
 * option order, null for an empty one, so a photo named after a value can reach the options that have it.
 */
data class PhotoSheetRow(
    val rowNumber: Int,
    val sku: String?,
    val imageCells: List<String>,
    val optionValues: List<String?> = listOf(),
)

/**
 * The uploaded photos some image cell of the sheet can resolve to. A photo a brand names in a cell is an instruction,
 * so no automatic rule may hand it to any product, even one with no image cells. To hold that while the job parses
 * cells on its own later, this reads a cell the ways the job can (split by the shared splitter, its space-separated
 * pieces, the whole cell) and keeps every key today's cell match could pick: same name, same name without the key's
 * extension, or without both extensions. A name also reserves every folded key it can name, even beside a whole key,
 * since the job may match an older cached listing that lacks the whole key. Space-separated pieces reserve folded keys
 * only when the cell has too many separators to split, the one case where the job matches pieces one by one.
 */
internal object ExplicitPhotoKeys {
    /** [uploadedNames] must be read from [listing]. */
    fun of(sheetView: PhotoSheetView, listing: Set<String>, uploadedNames: UploadedImageFileNames): Set<String> {
        val keysByName = listing.groupBy { it.lowercase() }
        val keysByNameWithoutExtension = listing.groupBy { it.lowercase().substringBeforeLast('.') }
        val folderFoldedKeys = FolderFoldedImageKeys(listing)
        fun wholeKeysNamedBy(name: String): List<String> {
            return keysByName[name].orEmpty() +
                keysByNameWithoutExtension[name].orEmpty() +
                keysByNameWithoutExtension[name.substringBeforeLast('.')].orEmpty()
        }
        return sheetView.products.asSequence()
            .flatMap { it.rows }
            .flatMap { it.imageCells }
            .flatMap { cell ->
                val split = splitOrNull(cell, uploadedNames)
                val pieces = stagingNames(cell.split(' '))
                val namesOfFoldedKeys = stagingNames(split.orEmpty() + cell.trim()) + pieces.takeIf { split == null }.orEmpty()
                namesOfFoldedKeys.flatMap { folderFoldedKeys.keysNamedBy(it) } +
                    (namesOfFoldedKeys + pieces).flatMap { wholeKeysNamedBy(it) }
            }
            .toSet()
    }

    private fun splitOrNull(cell: String, uploadedNames: UploadedImageFileNames): List<String>? {
        return try {
            ImageCellSplitter.split(cell, uploadedNames)
        } catch (_: TooManyImageCellSeparatorsException) {
            null
        }
    }

    private fun stagingNames(references: List<String>): List<String> {
        return references.mapNotNull { reference -> reference.takeIf { it.isNotBlank() }?.let(::stagingName) }
    }

    private fun stagingName(reference: String): String {
        val isUrl = reference.startsWith("http://") || reference.startsWith("https://")
        return if (isUrl) ContentDigest.hex(reference, DigestVersion.MD5) else reference.lowercase().replace(' ', '_')
    }
}

private fun String.namesPhoto(uploadedNames: UploadedImageFileNames): Boolean {
    return try {
        ImageCellSplitter.split(this, uploadedNames).isNotEmpty()
    } catch (_: TooManyImageCellSeparatorsException) {
        true
    }
}
