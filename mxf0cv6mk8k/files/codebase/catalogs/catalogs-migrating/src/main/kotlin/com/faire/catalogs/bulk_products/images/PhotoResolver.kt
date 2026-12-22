package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour

private const val MAX_KEY_LENGTH_TO_MATCH = 256
private const val MAX_STEM_TOKENS_TO_MATCH = 16

/**
 * A photo is labelled with the first rule, in [PhotoResolver.rules] order, that made the offer it was decided by, even
 * when later rules made the same offer. [matcher] is null for the legacy product-name match, which is reported as the
 * product-name path. [stayDraft] is set when that matcher's status behaviour asks the product to stay a draft.
 * [digitsOnly] records that the match rests on a stem of digits alone; no code reads it yet. [tier] is the tier the
 * photo was decided in, so a reader can tell a name the brand wrote from a guessed one. [optionRowNumbers] are the
 * rows of the options the photo is also the image of; an option has one image, so it goes to the first photo in the
 * product's display order whose name points at it.
 */
data class PhotoAssignment(
    val key: String,
    val matcher: BulkImageMatcher?,
    val tier: PhotoMatchTier,
    val stayDraft: Boolean,
    val digitsOnly: Boolean = false,
    val optionRowNumbers: List<Int> = listOf(),
)

data class UnassignedPhoto(val key: String, val reason: UnassignedPhotoReason, val candidateCount: Int)

enum class UnassignedPhotoReason {
    NO_CANDIDATE,
    AMBIGUOUS,
    UPDATE_ROW_ONLY,
    CANDIDATE_HAS_IMAGE_CELLS,
    IDENTIFIER_TOO_SHORT,
    DIGITS_ONLY,
    OVER_CAP,
    LOG_ONLY_MATCHER,
    LEGACY_NAME_TAKEN,
}

/**
 * [assignments] are keyed by the product's first row number, each list in display order with the hero first. Photos
 * named in an image cell appear in neither list, because the cell, not a rule, decides them.
 *
 * Building a resolution that assigns one photo to two products throws [IllegalArgumentException], so a defect in the
 * resolver fails the whole resolution instead of attaching a photo twice. The layer that calls the resolver is
 * responsible for handling that failure.
 */
data class PhotoResolution(
    val assignments: Map<Int, List<PhotoAssignment>>,
    val unassigned: List<UnassignedPhoto>,
) {
    init {
        val assignedCount = assignments.values.sumOf { it.size }
        val distinctKeys = assignments.values.flatMapTo(mutableSetOf()) { photos -> photos.map(PhotoAssignment::key) }
        require(assignedCount == distinctKeys.size) { "A photo is assigned to more than one product" }
    }
}

/**
 * Decides once per pass, with the whole sheet in view, which uploaded photos the automatic rules attach to which
 * product, so that no photo can reach two products and every product job of the pass applies the same decision.
 *
 * Every rule and the legacy match offer a photo to products, and only the strongest offers decide it: exact offers
 * when there are any, otherwise likely ones, and within that tier the longest identifier, see
 * [PhotoMatchOffer.strongestOf]. A photo is assigned only when those offers reach exactly one product, and only through
 * the first rule that made one of them. When that rule only logs or refuses the match, or the product has image cells
 * or is an update row, the photo stays unassigned rather than passing to a weaker offer, because the strongest offer
 * still names the product the brand most likely meant. A photo's offers depend only on the sheet and its own name, so
 * a retry, a later pass or a different set of uploads cannot move a photo to another product; other uploads can only
 * keep it off its product, through the legacy rule's one photo or the cap. Offers of a rule that only logs still
 * count, so switching a matcher between logging and attaching never changes which product a photo could go to.
 *
 * The legacy product-name match runs before [rules] because brands already rely on it as their main way to attach a
 * photo; a product it serves takes nothing from the other rules, so turning those rules on cannot add photos to it.
 *
 * A photo whose name also points at some of the product's options, such as `AB1234_red.jpg` for its red options, is
 * still decided as a photo of the product; the options it points at only say which option images it can become.
 */
object PhotoResolver {
    internal const val MAX_PHOTOS_PER_PRODUCT = 10

    internal val rules: List<PhotoMatchRule> = listOf(
        SkuPhotoMatchRule,
        StyleCodePhotoMatchRule,
        StyleCodeViewPhotoMatchRule,
        OptionValuePhotoMatchRule,
        IdentifierSuffixPhotoMatchRule,
        NormalisedProductNamePhotoMatchRule,
        StyleCodeRunOnPhotoMatchRule,
        SkuRunOnPhotoMatchRule,
    )

    /**
     * [listing] is the run's stored upload keys; a matcher missing from [behaviours] attaches nothing.
     * [matchByProductName] switches the legacy product-name match.
     */
    fun resolve(
        sheetView: PhotoSheetView,
        listing: Set<String>,
        behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig>,
        matchByProductName: Boolean,
    ): PhotoResolution = resolve(sheetView, listing, behaviours, matchByProductName, ::UploadedImageFileNames)

    /** Reading the uploads through [uploadedNamesOf] once keeps a huge listing from being folded per product or photo. */
    internal fun resolve(
        sheetView: PhotoSheetView,
        listing: Set<String>,
        behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig>,
        matchByProductName: Boolean,
        uploadedNamesOf: (Set<String>) -> UploadedImageFileNames,
    ): PhotoResolution {
        val uploadedNames = uploadedNamesOf(listing)
        val explicitKeys = ExplicitPhotoKeys.of(sheetView, listing, uploadedNames)
        val keys = listing.sorted().filterNot { it in explicitKeys }
        val productsWithImageCells = sheetView.products
            .filter { it.hasImageCells(uploadedNames) }
            .mapTo(mutableSetOf()) { it.firstRowNumber }
        val legacyProducts = if (matchByProductName) {
            sheetView.products.filter { it.firstRowNumber !in productsWithImageCells }
        } else {
            listOf()
        }
        val pass = ResolutionPass(
            index = PhotoMatchIndex(sheetView.products),
            productsByFirstRowNumber = sheetView.products.associateBy { it.firstRowNumber },
            productsWithImageCells = productsWithImageCells,
            legacyMatches = LegacyProductNameMatches(legacyProducts, keys),
            behaviours = behaviours,
        )
        return assemble(keys.map(pass::decide))
    }

    /**
     * The legacy match reads a photo inside a dropped folder by its leaf, so the offer names the leaf: the folders in
     * front of it would make the identifier look longer than the name the match compared.
     */
    internal fun legacyNameMatchOffer(firstRowNumber: Int, key: String): PhotoMatchOffer {
        return PhotoMatchOffer.ofLegacyNameMatch(firstRowNumber, FolderFoldedImageKey.leafOf(key))
    }

    private fun assemble(decisions: List<Decision>): PhotoResolution {
        val unassigned = decisions.filterIsInstance<Decision.Unassigned>().mapTo(mutableListOf()) { it.photo }
        val assignments = mutableMapOf<Int, List<PhotoAssignment>>()
        val productsWithLegacyPhoto = mutableSetOf<Int>()
        for ((firstRowNumber, photos) in decisions.filterIsInstance<Decision.Assigned>().groupBy { it.firstRowNumber }) {
            val (legacyPhotos, rulePhotos) = photos.partition { it.assignment.matcher == null }
            val kept = legacyPhotos.ifEmpty { rulePhotos }.sortedWith(compareBy(PhotoOrder.comparator) { it.placement })
            val optionsWithImage = mutableSetOf<Int>()
            assignments[firstRowNumber] = kept.take(MAX_PHOTOS_PER_PRODUCT).map { photo ->
                photo.assignment.copy(optionRowNumbers = photo.optionRowNumbers.filter(optionsWithImage::add))
            }
            unassigned += kept.drop(MAX_PHOTOS_PER_PRODUCT).map { it.unassigned(UnassignedPhotoReason.OVER_CAP) }
            if (legacyPhotos.isNotEmpty()) {
                productsWithLegacyPhoto += firstRowNumber
                unassigned += rulePhotos.map { it.unassigned(UnassignedPhotoReason.LEGACY_NAME_TAKEN) }
            }
        }
        for (decision in decisions.filterIsInstance<Decision.LegacyNameOnly>()) {
            unassigned += if (decision.firstRowNumber in productsWithLegacyPhoto) {
                UnassignedPhoto(decision.key, UnassignedPhotoReason.LEGACY_NAME_TAKEN, candidateCount = 1)
            } else {
                UnassignedPhoto(decision.key, UnassignedPhotoReason.NO_CANDIDATE, candidateCount = 0)
            }
        }
        return PhotoResolution(assignments, unassigned.sortedBy { it.key })
    }

    private class ResolutionPass(
        private val index: PhotoMatchIndex,
        private val productsByFirstRowNumber: Map<Int, PhotoSheetProduct>,
        private val productsWithImageCells: Set<Int>,
        private val legacyMatches: LegacyProductNameMatches,
        private val behaviours: Map<BulkImageMatcher, BulkImageMatcherConfig>,
    ) {
        fun decide(key: String): Decision {
            val stem = stemOf(key)
            val legacyOffers = legacyMatches.candidates(key).map { legacyNameMatchOffer(it, key) }
            val claims = if (stem == null) {
                mapOf()
            } else {
                rules.associateWith { it.candidates(stem, index) }.filterValues { it.isNotEmpty() }
            }
            val winningOffers = PhotoMatchOffer.strongestOf(legacyOffers + claims.values.flatten())
            val candidates = winningOffers.mapTo(mutableSetOf()) { it.firstRowNumber }
            if (candidates.size > 1) {
                return unassigned(key, UnassignedPhotoReason.AMBIGUOUS, candidates.size)
            }

            val product = candidates.singleOrNull()?.let(productsByFirstRowNumber::getValue)
                ?: return unassigned(key, UnassignedPhotoReason.NO_CANDIDATE, candidateCount = 0)
            val digitsOnly = stem != null && PhotoNameNormalizer.isDigitsOnly(stem)
            val winningOffer = winningOffers.first()
            val legacyWins = winningOffers.any { it in legacyOffers }
            if (legacyWins && legacyMatches.isFirstKeyOf(product.firstRowNumber, key)) {
                val assignment = PhotoAssignment(
                    key = key,
                    matcher = null,
                    tier = winningOffer.tier,
                    stayDraft = false,
                    digitsOnly = digitsOnly,
                )
                return assigned(product, stem, assignment)
            }

            val label = labelOf(claims, winningOffers, product.firstRowNumber)
            if (label == null || stem == null) {
                return Decision.LegacyNameOnly(product.firstRowNumber, key)
            }

            val rule = label.rule
            val attachingConfig = behaviours[rule.matcher]?.takeIf { it.delivery == Delivery.ATTACH }
            val reason = rule.refusal(stem, label.offer.identifier) ?: when {
                product.isUpdate -> UnassignedPhotoReason.UPDATE_ROW_ONLY
                product.firstRowNumber in productsWithImageCells -> UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS
                attachingConfig == null -> UnassignedPhotoReason.LOG_ONLY_MATCHER
                else -> return assigned(
                    product = product,
                    stem = stem,
                    assignment = PhotoAssignment(
                        key = key,
                        matcher = rule.matcher,
                        tier = winningOffer.tier,
                        stayDraft = attachingConfig.statusBehaviour == StatusBehaviour.STAY_DRAFT,
                        digitsOnly = digitsOnly,
                    ),
                    optionRowNumbers = label.offer.optionRowNumbers,
                )
            }
            return unassigned(key, reason, candidateCount = 1)
        }

        /**
         * The rule that labels a photo and the offer its refusal judges: the first rule that made a winning offer. When
         * only the legacy match won, but the photo is not the product's one legacy photo, the first rule that offered
         * the product anything labels it instead, through its strongest offer, so a second photo named after the
         * product is still judged by the rules.
         */
        private fun labelOf(
            claims: Map<PhotoMatchRule, Set<PhotoMatchOffer>>,
            winningOffers: List<PhotoMatchOffer>,
            firstRowNumber: Int,
        ): RuleLabel? {
            val winningLabel = claims.firstNotNullOfOrNull { (rule, offers) ->
                offers.firstOrNull { it in winningOffers }?.let { RuleLabel(rule, it) }
            }
            return winningLabel ?: claims.firstNotNullOfOrNull { (rule, offers) ->
                val offersToProduct = offers.filter { it.firstRowNumber == firstRowNumber }
                PhotoMatchOffer.strongestOf(offersToProduct).firstOrNull()?.let { RuleLabel(rule, it) }
            }
        }

        /**
         * Bounding the names the rules read keeps a listing of huge file names as cheap as one of short ones. The rules
         * read the photo's own name, so folders folded in front of it neither hide its SKU nor count toward the bound.
         */
        private fun stemOf(key: String): String? {
            val leaf = FolderFoldedImageKey.leafOf(key)
            return PhotoNameNormalizer.normalize(leaf)?.takeIf { stem ->
                leaf.length <= MAX_KEY_LENGTH_TO_MATCH && PhotoNameNormalizer.tokens(stem).size <= MAX_STEM_TOKENS_TO_MATCH
            }
        }

        private fun assigned(
            product: PhotoSheetProduct,
            stem: String?,
            assignment: PhotoAssignment,
            optionRowNumbers: Set<Int> = setOf(),
        ): Decision {
            val identifiers = index.identifiersOf(product.firstRowNumber)
            return Decision.Assigned(
                firstRowNumber = product.firstRowNumber,
                assignment = assignment,
                placement = PhotoOrder.placementOf(assignment.key, stem, assignment.matcher, identifiers),
                optionRowNumbers = optionRowNumbers,
            )
        }
    }

    private data class RuleLabel(val rule: PhotoMatchRule, val offer: PhotoMatchOffer)

    private fun unassigned(key: String, reason: UnassignedPhotoReason, candidateCount: Int): Decision {
        return Decision.Unassigned(UnassignedPhoto(key, reason, candidateCount))
    }

    private sealed interface Decision {
        /** [optionRowNumbers] are every option the photo's name points at, before another photo can take one. */
        data class Assigned(
            val firstRowNumber: Int,
            val assignment: PhotoAssignment,
            val placement: PhotoPlacement,
            val optionRowNumbers: Set<Int>,
        ) : Decision {
            fun unassigned(reason: UnassignedPhotoReason): UnassignedPhoto {
                return UnassignedPhoto(assignment.key, reason, candidateCount = 1)
            }
        }

        data class Unassigned(val photo: UnassignedPhoto) : Decision

        /**
         * A photo whose only claim is the legacy name match of a product whose one legacy photo is another key. It is
         * taken only if that product really got its legacy photo, which is known once every key is decided.
         */
        data class LegacyNameOnly(val firstRowNumber: Int, val key: String) : Decision
    }
}

/**
 * Today's product-name match, kept as it behaves now: a product whose rows name no photo takes the first upload, in
 * key order, whose name without its extension is the product name folded the way uploads are staged, ignoring case. It
 * applies to update rows too and has no digits guard. Every product whose name matches a key competes for it, so the
 * product a photo could go to never depends on which other photos were uploaded.
 *
 * Only products whose rows name no photo are considered here, but the other rules still offer photos to every product.
 * This match is exact, so it wins over a likely offer to a product it does not consider, such as one with image cells.
 * The photo goes to nobody only when an equally strong offer reaches another product, or when such a product's offer
 * wins and leaves the photo unassigned as [UnassignedPhotoReason.CANDIDATE_HAS_IMAGE_CELLS].
 *
 * A product whose name matches no whole key matches the photos uploaded inside a dropped folder by their leaf, so
 * moving photos into subfolders does not cost a brand its name matches; a whole-key match always wins over a leaf one.
 */
private class LegacyProductNameMatches(products: List<PhotoSheetProduct>, sortedKeys: List<String>) {
    private val candidatesByKey = mutableMapOf<String, MutableSet<Int>>()
    private val firstKeyByProduct = mutableMapOf<Int, String>()

    init {
        val keysByFoldedName = sortedKeys.groupBy { it.substringBeforeLast('.').lowercase() }
        val folderFoldedKeysByLeafName = sortedKeys.asSequence()
            .filter { FolderFoldedImageKey.isFolded(it) }
            .groupBy { FolderFoldedImageKey.leafOf(it.lowercase()).substringBeforeLast('.') }
        for (product in products) {
            val name = product.name?.takeIf { it.isNotBlank() } ?: continue
            val foldedName = stagedFold(name)
            val keys = keysByFoldedName[foldedName] ?: folderFoldedKeysByLeafName[foldedName] ?: continue
            for (key in keys) {
                candidatesByKey.getOrPut(key) { mutableSetOf() } += product.firstRowNumber
            }
            firstKeyByProduct[product.firstRowNumber] = keys.first()
        }
    }

    fun candidates(key: String): Set<Int> = candidatesByKey[key].orEmpty()

    fun isFirstKeyOf(firstRowNumber: Int, key: String): Boolean = firstKeyByProduct[firstRowNumber] == key

    private fun stagedFold(name: String): String = name.lowercase().replace(' ', '_')
}
