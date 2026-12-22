package com.faire.catalogs.bulk_products.images

object AssignedImageSelector {
    /**
     * Legacy product-name entries need only a first row with no image names in either column and also go to updates,
     * because they mirror today's per-row product-name fallback, which fills any row without image names.
     * Rule entries need a new product with no Product Images name on any row, so a planned photo never overrides a
     * brand's own product photos or an existing listing. A filled Option Image doesn't block them, because it names
     * only its own option's image.
     * The product's images stay within the planner's [PhotoResolver.MAX_PHOTOS_PER_PRODUCT], counting its filled
     * Option Images, because the parser adds every row's Option Image to the product's images next to the attached
     * photos. Rule entries are kept in the planner's photo order while they fit; one whose key a filled Option Image
     * already names costs nothing, since that photo is among the product's images either way.
     * Option entries follow their photo's rule entry, so an option gets a photo only when the product does, and need
     * their row's Option Image to be empty, so a brand's own Option Image always wins. The resolver gives each option
     * row at most one photo, and the first entry of a row is kept should a payload carry more.
     * Entries for other slots are ignored instead of failed, because the payload can carry slots a later planner
     * writes before this job knows them.
     * [rows] start with the product's first row and must be read after the job has split the image cells and cleared
     * placeholder Option Images, so a placeholder doesn't count as a name.
     */
    fun imagesToAttach(
        assignedImages: List<AssignedImage>,
        isEdit: Boolean,
        rows: List<Row>,
    ): List<AssignedImage> {
        val productHasProductImageNames = rows.any { row -> row.productImageNames.any { it.isNotBlank() } }
        val firstRowHasImageNames = rows.firstOrNull()?.hasImageNames() ?: false
        val productImages = assignedImages
            .filter { image ->
                when {
                    image.slot != AssignedImage.PRODUCT_SLOT -> false
                    image.matcherName == AssignedImage.PRODUCT_NAME_MATCHER_NAME -> !firstRowHasImageNames
                    else -> !isEdit && !productHasProductImageNames
                }
            }
            .distinctBy { it.key }
            .let { withinImageLimit(it, rows) }
        val ruleImageKeys = productImages
            .filter { it.matcherName != AssignedImage.PRODUCT_NAME_MATCHER_NAME }
            .mapTo(mutableSetOf()) { it.key }
        val rowNumbersWithEmptyOptionImage = rows
            .filter { it.optionImage.isNullOrBlank() }
            .mapTo(mutableSetOf()) { it.rowNumber }
        val optionImages = assignedImages
            .filter { image ->
                image.slot == AssignedImage.OPTION_SLOT &&
                    image.key in ruleImageKeys &&
                    image.rowNumber in rowNumbersWithEmptyOptionImage
            }
            .distinctBy { it.rowNumber }
        return productImages + optionImages
    }

    private fun withinImageLimit(productImages: List<AssignedImage>, rows: List<Row>): List<AssignedImage> {
        val optionImageNames = rows.mapNotNullTo(mutableSetOf()) { row -> row.optionImage?.takeIf { it.isNotBlank() } }
        val legacyKeys = productImages
            .filter { it.matcherName == AssignedImage.PRODUCT_NAME_MATCHER_NAME }
            .map { it.key }
        var imageCount = (optionImageNames + legacyKeys).size
        return buildList {
            for (image in productImages) {
                val alreadyCounted = image.matcherName == AssignedImage.PRODUCT_NAME_MATCHER_NAME ||
                    image.key in optionImageNames
                if (alreadyCounted) {
                    add(image)
                } else if (imageCount < PhotoResolver.MAX_PHOTOS_PER_PRODUCT) {
                    add(image)
                    imageCount++
                }
            }
        }
    }

    /** The image cells of one sheet row, as both uploader copies read them, so the selector stays shared. */
    data class Row(
        val rowNumber: Int,
        val productImageNames: List<String>,
        val optionImage: String?,
    ) {
        fun hasImageNames(): Boolean = productImageNames.any { it.isNotBlank() } || !optionImage.isNullOrBlank()
    }
}
