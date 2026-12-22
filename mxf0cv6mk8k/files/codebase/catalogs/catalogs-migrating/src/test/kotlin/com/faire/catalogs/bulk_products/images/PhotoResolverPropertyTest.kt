package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.random.Random

private const val SHEET_COUNT = 200
private const val MAX_PHOTOS_PER_PRODUCT = 10
private val TOKENS = listOf("cv5000", "ab", "st", "x", "dark", "red", "blue", "2", "10", "007", "(3)", "front", "2024", "12345", "123456")
private val SEPARATORS = listOf("-", "_", " ")
private val SUFFIX_SEPARATORS = SEPARATORS + ""
private val EXTENSIONS = listOf(".jpg", ".PNG", "")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoResolverPropertyTest {

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should never assign a photo to more than one product`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))

        val resolution = sheet.resolve()

        val assignedKeys = resolution.assignments.values.flatten().map { it.key }
        assertThat(assignedKeys).doesNotHaveDuplicates()
        assertThat(assignedKeys + resolution.unassigned.map { it.key }).doesNotHaveDuplicates()
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should attach rule photos only to new products without image cells, and at most ten`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val productsByFirstRowNumber = sheet.products.associateBy { it.firstRowNumber }

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            val product = productsByFirstRowNumber.getValue(firstRowNumber)
            assertThat(photos).hasSizeLessThanOrEqualTo(MAX_PHOTOS_PER_PRODUCT)
            assertThat(product.rows.flatMap { it.imageCells }).noneMatch { it.isNotBlank() }
            if (photos.any { it.matcher != null }) {
                assertThat(product.isUpdate).isFalse()
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should give each option of a product at most one photo, and only options of that product`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val productsByFirstRowNumber = sheet.products.associateBy { it.firstRowNumber }

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            val optionRowNumbers = photos.flatMap { it.optionRowNumbers }
            assertThat(optionRowNumbers).doesNotHaveDuplicates()
            assertThat(productsByFirstRowNumber.getValue(firstRowNumber).rows.map { it.rowNumber })
                .containsAll(optionRowNumbers)
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should give the same resolution whatever order the sheet and listing come in`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val shuffled = sheet.copy(
            products = sheet.products.shuffled(Random(seed)),
            listing = sheet.listing.shuffled(Random(seed)).toSet(),
        )

        assertThat(shuffled.resolve()).isEqualTo(sheet.resolve())
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should assign a photo only to the product it would go to if uploaded alone`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            assertThat(photos).allSatisfy { photo ->
                val alone = sheet.copy(listing = setOf(photo.key)).resolve()
                assertThat(alone.assignments.keys).containsExactly(firstRowNumber)
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should assign a photo to its product when both are the only ones uploaded and in the sheet`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            val product = sheet.products.filter { it.firstRowNumber == firstRowNumber }
            val checkedPhotos = photos.filterNot { startsWithSharedFirstPart(it.key, sheet.products) }
            assertThat(checkedPhotos).allSatisfy { photo ->
                val alone = sheet.copy(products = product, listing = setOf(photo.key)).resolve()
                assertThat(alone.assignments.keys).containsExactly(firstRowNumber)
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should assign a photo only to the product whose best offer beats every other product's`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val index = PhotoMatchIndex(sheet.products)

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            assertThat(photos).allSatisfy { photo ->
                val bestOffers = bestOfferByProduct(photo.key, sheet, index)
                val own = bestOffers.getValue(firstRowNumber)
                assertThat(bestOffers.filterKeys { it != firstRowNumber }.values).allSatisfy { other ->
                    assertThat(other).isLessThan(own)
                }
                assertThat(photo.tier).isEqualTo(own.tier)
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should leave a photo two products have equally strong best offers for to nobody`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val index = PhotoMatchIndex(sheet.products)

        val resolution = sheet.resolve()

        val assignedKeys = resolution.assignments.values.flatten().mapToSet { it.key }
        val tiedKeys = sheet.listing.filter { key ->
            val strengths = bestOfferByProduct(key, sheet, index).values
            val strongest = strengths.maxOrNull()
            strongest != null && strengths.count { it == strongest } >= 2
        }
        assertThat(tiedKeys).noneMatch { it in assignedKeys }
    }

    private fun bestOfferByProduct(key: String, sheet: GeneratedSheet, index: PhotoMatchIndex): Map<Int, OfferStrength> {
        val stem = PhotoNameNormalizer.normalize(FolderFoldedImageKey.leafOf(key))
        val ruleOffers = stem?.let { PhotoResolver.rules.flatMap { rule -> rule.candidates(stem, index) } }.orEmpty()
        val uploadedNames = UploadedImageFileNames(sheet.listing)
        val legacyOffers = sheet.products
            .filter { product ->
                sheet.matchByProductName &&
                    !product.hasImageCells(uploadedNames) &&
                    legacyNameMatches(key, product, sheet.listing)
            }
            .map { PhotoResolver.legacyNameMatchOffer(it.firstRowNumber, key) }
        return (ruleOffers + legacyOffers)
            .groupBy { it.firstRowNumber }
            .mapValues { (_, offers) -> offers.maxOf { OfferStrength(it.tier, it.identifier.value.length) } }
    }

    private data class OfferStrength(val tier: PhotoMatchTier, val identifierLength: Int) : Comparable<OfferStrength> {
        override fun compareTo(other: OfferStrength): Int {
            return compareValuesBy(this, other, { it.tier == PhotoMatchTier.EXACT }, { it.identifierLength })
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `resolve should record a photo as exact only when a rule or the legacy match offered its product exactly`(seed: Int) {
        val sheet = GeneratedSheet(Random(seed))
        val index = PhotoMatchIndex(sheet.products)
        val productsByFirstRowNumber = sheet.products.associateBy { it.firstRowNumber }

        val resolution = sheet.resolve()

        assertThat(resolution.assignments.entries).allSatisfy { (firstRowNumber, photos) ->
            val product = productsByFirstRowNumber.getValue(firstRowNumber)
            assertThat(photos).allSatisfy { photo ->
                val isExact = rulesOfferExactly(photo.key, firstRowNumber, index) ||
                    sheet.matchByProductName && legacyNameMatches(photo.key, product, sheet.listing)
                assertThat(photo.tier).isEqualTo(if (isExact) PhotoMatchTier.EXACT else PhotoMatchTier.LIKELY)
            }
        }
    }

    private fun rulesOfferExactly(key: String, firstRowNumber: Int, index: PhotoMatchIndex): Boolean {
        val stem = PhotoNameNormalizer.normalize(FolderFoldedImageKey.leafOf(key)) ?: return false
        return PhotoResolver.rules.any { rule ->
            rule.candidates(stem, index).any { it.firstRowNumber == firstRowNumber && it.tier == PhotoMatchTier.EXACT }
        }
    }

    private fun legacyNameMatches(key: String, product: PhotoSheetProduct, listing: Set<String>): Boolean {
        val foldedName = product.name?.takeIf { it.isNotBlank() }?.lowercase()?.replace(' ', '_') ?: return false
        val matchesAWholeKey = listing.any { it.substringBeforeLast('.').lowercase() == foldedName }
        return if (matchesAWholeKey) {
            key.substringBeforeLast('.').lowercase() == foldedName
        } else {
            FolderFoldedImageKey.isFolded(key) && FolderFoldedImageKey.leafOf(key.lowercase()).substringBeforeLast('.') == foldedName
        }
    }

    // Removing a product can make a first part another product shared become unique, by design, so those photos may
    // move or be refused.
    private fun startsWithSharedFirstPart(key: String, products: List<PhotoSheetProduct>): Boolean {
        val firstToken = PhotoNameNormalizer.normalize(key)?.let(PhotoNameNormalizer::tokens)?.firstOrNull()
            ?: return false
        val productsWithFirstPart = products.count { product ->
            PhotoIdentifier(firstToken) in ProductIdentifierDeriver.derive(product.rows.map { it.sku }).firstParts
        }
        return productsWithFirstPart >= 2
    }

    private data class GeneratedSheet(
        val products: List<PhotoSheetProduct>,
        val listing: Set<String>,
        val behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig>,
        val matchByProductName: Boolean,
    ) {
        constructor(random: Random) : this(random, generateProducts(random))

        private constructor(random: Random, products: List<PhotoSheetProduct>) : this(
            products = products,
            listing = generateListing(random, products),
            behaviours = BulkImageMatcher.entries.associateWith {
                val delivery = if (random.nextInt(4) == 0) Delivery.LOG_ONLY else Delivery.ATTACH
                BulkImageMatcherConfig(delivery, StatusBehaviour.KEEP_TEMPLATE)
            },
            matchByProductName = random.nextBoolean(),
        )

        fun resolve(): PhotoResolution {
            return PhotoResolver.resolve(PhotoSheetView(products), listing, behaviours, matchByProductName)
        }
    }

    companion object {
        @JvmStatic
        fun seeds(): List<Int> = (1..SHEET_COUNT).toList()
    }
}

private fun generateProducts(random: Random): List<PhotoSheetProduct> {
    return (1..random.nextInt(1, 7)).map { product ->
        val rows = (0 until random.nextInt(1, 4)).map { row ->
            val imageCells = if (random.nextInt(6) == 0) listOf("${generateName(random)}.jpg") else listOf()
            PhotoSheetRow(
                rowNumber = product * 10 + row,
                sku = generateName(random).takeIf { random.nextInt(5) != 0 },
                imageCells = imageCells,
                optionValues = (1..random.nextInt(3)).map { TOKENS.random(random).takeIf { random.nextInt(4) != 0 } },
            )
        }
        PhotoSheetProduct(
            firstRowNumber = product * 10,
            isUpdate = random.nextInt(4) == 0,
            name = generateName(random).takeIf { random.nextBoolean() },
            rows = rows,
            style = generateStyle(random, rows),
        )
    }
}

private fun generateStyle(random: Random, rows: List<PhotoSheetRow>): String? {
    return when (random.nextInt(3)) {
        0 -> rows.firstNotNullOfOrNull { it.sku }?.split(*SEPARATORS.toTypedArray())?.first()
        1 -> generateName(random)
        else -> null
    }
}

private fun generateListing(random: Random, products: List<PhotoSheetProduct>): Set<String> {
    val identifiers = products.flatMap { product ->
        val skus = product.rows.mapNotNull { it.sku }
        skus + skus.map { it.split(*SEPARATORS.toTypedArray()).first() } + listOfNotNull(product.name, product.style)
    }
    return (1..random.nextInt(1, 40)).mapToSet {
        val namesAProduct = identifiers.isNotEmpty() && random.nextBoolean()
        val base = if (namesAProduct) identifiers.random(random) else generateName(random)
        val suffix = if (random.nextBoolean()) "${SUFFIX_SEPARATORS.random(random)}${generateName(random)}" else ""
        "$base$suffix${EXTENSIONS.random(random)}"
    }
}

private fun generateName(random: Random): String {
    return (1..random.nextInt(1, 4)).joinToString(SEPARATORS.random(random)) { TOKENS.random(random) }
}
