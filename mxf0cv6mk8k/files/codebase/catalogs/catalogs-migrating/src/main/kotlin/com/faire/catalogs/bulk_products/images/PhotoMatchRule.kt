package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher

private const val MIN_RUN_ON_IDENTIFIER_LENGTH = 3

/** The words brands add after a style to tell one shot of it from another, besides a photo number. */
private val VIEW_WORDS = setOf(
    "front",
    "back",
    "side",
    "left",
    "right",
    "top",
    "bottom",
    "detail",
    "closeup",
    "flat",
    "model",
    "lifestyle",
    "alt",
    "main",
)
private val PHOTO_NUMBER_REGEX = Regex("""\d{1,2}|\(\d{1,2}\)""")

/**
 * How far a photo's match can be trusted. A match is [EXACT] when the stem equals an identifier the brand wrote itself:
 * an option SKU, the style code column, or the product name the legacy match compares with the whole file name. It is
 * also exact when the stem is made of what the brand wrote: such an identifier followed by one of the product's option
 * values, or the style code followed by a colour or a view word. Every other match rests on a guess about how the
 * brand names photos, such as a style derived from SKUs or a suffix after an identifier, so it is [LIKELY]. Recording
 * the tier lets the decision prefer what the brand wrote over what was guessed.
 */
enum class PhotoMatchTier {
    EXACT,
    LIKELY,
}

/**
 * A rule's offer of a photo to the product whose first row is [firstRowNumber]. [identifier] is the part of the stem
 * the rule recognised, in index form, so offers of one photo can be compared by how much of its name they explain.
 * [optionRowNumbers] are the rows of the options the name also points at, so the photo can become their image too.
 */
internal data class PhotoMatchOffer(
    val firstRowNumber: Int,
    val identifier: PhotoIdentifier,
    val tier: PhotoMatchTier,
    val optionRowNumbers: Set<Int> = setOf(),
) {
    companion object {
        /**
         * The legacy product-name match compares [comparedName], a photo's file name, before its extension with the
         * product name the brand wrote, so it offers the photo exactly, through that name.
         */
        fun ofLegacyNameMatch(firstRowNumber: Int, comparedName: String): PhotoMatchOffer {
            val nameWithoutExtension = comparedName.substringBeforeLast('.')
            val normalizedName = PhotoNameNormalizer.normalize(nameWithoutExtension) ?: nameWithoutExtension.lowercase()
            return PhotoMatchOffer(firstRowNumber, PhotoIdentifier(normalizedName), PhotoMatchTier.EXACT)
        }

        /**
         * The offers that decide a photo. What the brand wrote outranks what was guessed, so likely offers count only
         * when no offer is exact. Within that tier the longest identifier explains most of the name, as `aa9999 7`
         * does over `aa9999` for `AA9999-7.jpg`, so it is the most specific match. When the returned offers reach two
         * or more products, nobody can tell which product the brand meant.
         */
        fun strongestOf(offers: Collection<PhotoMatchOffer>): List<PhotoMatchOffer> {
            val tier = if (offers.any { it.tier == PhotoMatchTier.EXACT }) PhotoMatchTier.EXACT else PhotoMatchTier.LIKELY
            val offersInTier = offers.filter { it.tier == tier }
            val longest = offersInTier.maxOfOrNull { it.identifier.value.length } ?: return listOf()
            return offersInTier.filter { it.identifier.value.length == longest }
        }
    }
}

/**
 * One automatic way a photo's name can point at a product. A rule only proposes offers: the resolver gathers every
 * rule's offers for a photo before deciding, so no rule can give away a photo a stronger offer gives elsewhere.
 */
internal interface PhotoMatchRule {
    val matcher: BulkImageMatcher

    /**
     * Returns an offer to each product this rule offers [stem] to: those whose name under this rule equals it, or, for
     * the suffix and run-on rules, those whose identifier it starts with. A product reached through several identifiers
     * gets an offer for each.
     */
    fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer>

    /**
     * Why this rule may not attach [stem] through [identifier], the identifier of the offer that won the photo, or null
     * when it may. A refused photo goes to nobody, not to a weaker offer, because the strongest offer still says which
     * product the brand most likely meant.
     */
    fun refusal(stem: String, identifier: PhotoIdentifier): UnassignedPhotoReason? {
        return UnassignedPhotoReason.DIGITS_ONLY.takeUnless { DigitsOnlyPhotoStemGuard.allowsExactMatch(stem) }
    }
}

/** A stem equal to an option SKU names that option, so the photo is offered to its product and to its options. */
internal object SkuPhotoMatchRule : PhotoMatchRule {
    override val matcher = BulkImageMatcher.SKU

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        return index.productsBySku[stem].orEmpty().mapTo(mutableSetOf()) { product ->
            val optionRowNumbers = index.optionsOf(product).rowsWithSku(stem)
            PhotoMatchOffer(product, PhotoIdentifier(stem), PhotoMatchTier.EXACT, optionRowNumbers)
        }
    }
}

/**
 * A stem made of an identifier the brand wrote, a separator, then text that names options of the product, as in
 * `AB1234_red.jpg`. Every identifier the stem starts with is tried, and the offer names the identifier alone, so a
 * product whose whole name or SKU is the stem still wins with the longer identifier.
 *
 * Because the name is assembled from two parts, a short or digits-only identifier is refused even though the match is
 * exact, as [IdentifierSuffixPhotoMatchRule] refuses it: `AB12_front.jpg` could be any of many products.
 */
internal abstract class CompositeNamePhotoMatchRule : PhotoMatchRule {
    protected abstract fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int>

    /** The option rows [rest] names on a product with [options], empty for the product alone, or null for no match. */
    protected abstract fun optionRowsNamedBy(rest: String, options: ProductOptions): Set<Int>?

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        val tokens = PhotoNameNormalizer.tokens(stem)
        return (tokens.size - 1 downTo 1).flatMapTo(mutableSetOf()) { identifierTokenCount ->
            val identifier = PhotoNameNormalizer.joinTokens(tokens.take(identifierTokenCount))
            val rest = PhotoNameNormalizer.joinTokens(tokens.drop(identifierTokenCount))
            productsOf(identifier, index).mapNotNull { product ->
                optionRowsNamedBy(rest, index.optionsOf(product))?.let { optionRowNumbers ->
                    PhotoMatchOffer(product, PhotoIdentifier(identifier), PhotoMatchTier.EXACT, optionRowNumbers)
                }
            }
        }
    }

    override fun refusal(stem: String, identifier: PhotoIdentifier): UnassignedPhotoReason? {
        return when {
            !DigitsOnlyPhotoStemGuard.allowsExactMatch(identifier.value) -> UnassignedPhotoReason.DIGITS_ONLY
            identifier.isShort -> UnassignedPhotoReason.IDENTIFIER_TOO_SHORT
            else -> null
        }
    }
}

/**
 * N41 brands name photos by the style code, then optionally a colour, then optionally one view word, as in
 * `AB1234_BLACK_front.jpg`. The colour must be written as one of the product's option values, so `BLK` does not match
 * `BLACK`; the photo then also goes to the options of that colour.
 *
 * These stems were matched before as a style followed by a suffix, so the rule keeps the
 * [BulkImageMatcher.IDENTIFIER_SUFFIX] label: the photo still falls under the brand's attach and Draft behaviour for
 * that matcher, and only its tier changes.
 */
internal object StyleCodeViewPhotoMatchRule : CompositeNamePhotoMatchRule() {
    override val matcher = BulkImageMatcher.IDENTIFIER_SUFFIX

    override fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int> {
        return index.productsByExactStyle[identifier].orEmpty()
    }

    /**
     * An option value wins over a view word, so `AB1234_left.jpg` reaches the options whose value is Left. The last
     * token is read as a view word only when the whole text names no option.
     */
    override fun optionRowsNamedBy(rest: String, options: ProductOptions): Set<Int>? {
        return options.rowsNamedBy(rest) ?: viewWordOptionRows(rest, options)
    }

    /** The option rows of [rest] read as a colour and a view word, empty for a lone view word. */
    private fun viewWordOptionRows(rest: String, options: ProductOptions): Set<Int>? {
        val tokens = PhotoNameNormalizer.tokens(rest)
        return when {
            !isViewWord(tokens.last()) -> null
            tokens.size == 1 -> setOf()
            else -> options.rowsNamedBy(PhotoNameNormalizer.joinTokens(tokens.dropLast(1)))
        }
    }

    private fun isViewWord(token: String): Boolean = token in VIEW_WORDS || PHOTO_NUMBER_REGEX.matches(token)
}

/**
 * An option SKU, exact style or product name followed by an option value or the full option key, as in
 * `AB1234_red.jpg` or `Rose Mug_red_s.jpg`. The photo goes to the product and to every option with that value. It is
 * labelled [BulkImageMatcher.IDENTIFIER_SUFFIX], as an identifier followed by a suffix is.
 */
internal object OptionValuePhotoMatchRule : CompositeNamePhotoMatchRule() {
    override val matcher = BulkImageMatcher.IDENTIFIER_SUFFIX

    override fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int> {
        return index.productsBySku[identifier].orEmpty() +
            index.productsByExactStyle[identifier].orEmpty() +
            index.productsByName[identifier].orEmpty()
    }

    override fun optionRowsNamedBy(rest: String, options: ProductOptions): Set<Int>? = options.rowsNamedBy(rest)
}

/**
 * A stem equal to a derived or exact style identifier, or to a first part only one product has. Only the exact style
 * was written by the brand; a product whose derived style or first part is also its exact style gets the exact offer
 * alone.
 */
internal object StyleCodePhotoMatchRule : PhotoMatchRule {
    override val matcher = BulkImageMatcher.STYLE_CODE

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        val exactProducts = index.productsByExactStyle[stem].orEmpty()
        val likelyProducts = index.productsByStyle[stem].orEmpty() + index.productsByFirstPart[stem].orEmpty()
        return offersTo(exactProducts, stem, PhotoMatchTier.EXACT) +
            offersTo(likelyProducts - exactProducts, stem, PhotoMatchTier.LIKELY)
    }
}

/**
 * Brands shoot several photos of one option or style and number or name them after its identifier, as in
 * `CV5000-2.jpg` or `X-DARK-RED-front-left-view.jpg`. An option SKU or a style identifier takes a suffix of any length
 * and shape, bounded only by the resolver's limits on the whole name; a first part only one product has, as in
 * `AD2477_front.jpg` for `AD2477-VR-BLACK`, takes at most [MAX_FIRST_PART_SUFFIX_TOKENS] suffix tokens. Every
 * identifier the stem starts with is offered, and the resolver keeps the longest, so `AA9999-7_front.jpg` goes to the
 * identifier `aa9999 7` over `aa9999`; a longest prefix two products share keeps the photo from both. A stem equal
 * to an identifier is left to [SkuPhotoMatchRule] and [StyleCodePhotoMatchRule], because this rule needs a suffix.
 */
internal object IdentifierSuffixPhotoMatchRule : PhotoMatchRule {
    /**
     * The suffix cap for a first-part identifier, the first token of a multi-token option SKU. With longer suffixes, 10
     * of 22 photos attached through a first part went to the wrong product.
     */
    const val MAX_FIRST_PART_SUFFIX_TOKENS = 3

    override val matcher = BulkImageMatcher.IDENTIFIER_SUFFIX

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        val identifierOffers = identifierPrefixes(stem, index).flatMap { prefix ->
            offersTo(index.productsByIdentifier(prefix), prefix, PhotoMatchTier.LIKELY)
        }
        val firstPartOffers = firstPartPrefixes(stem, index).flatMap { prefix ->
            offersTo(index.productsByFirstPart.getValue(prefix), prefix, PhotoMatchTier.LIKELY)
        }
        return (identifierOffers + firstPartOffers).toSet()
    }

    /**
     * A digits-only stem such as `123-2` is more likely a camera counter than an identifier and a number, unless the
     * identifier is a long product number; see [DigitsOnlyPhotoStemGuard]. A short identifier such as `st` starts too
     * many unrelated names to claim `st-9.jpg`, though it still wins it over shorter offers. Because that floor of five
     * letters and digits still applies, a digits-only identifier needs five digits to claim a photo by suffix:
     * `12345_2.jpg` is claimed by `12345`, while `1234_2.jpg` is not claimed by `1234`.
     */
    override fun refusal(stem: String, identifier: PhotoIdentifier): UnassignedPhotoReason? {
        return when {
            !DigitsOnlyPhotoStemGuard.allowsSuffixMatch(stem, identifier.value) -> UnassignedPhotoReason.DIGITS_ONLY
            identifier.isShort -> UnassignedPhotoReason.IDENTIFIER_TOO_SHORT
            else -> null
        }
    }

    /**
     * The token counts of the prefixes that leave a suffix of one to [maxSuffixTokens] tokens, longest prefix first.
     * Option SKUs and style identifiers have no suffix cap; first-part identifiers take at most
     * [MAX_FIRST_PART_SUFFIX_TOKENS].
     */
    fun prefixTokenCounts(tokenCount: Int, maxSuffixTokens: Int = Int.MAX_VALUE): IntProgression {
        return (tokenCount - 1) downTo maxOf(1, tokenCount - maxSuffixTokens)
    }

    /** The prefixes of [stem] that are an option SKU or a style identifier, followed by a suffix of any length. */
    private fun identifierPrefixes(stem: String, index: PhotoMatchIndex): List<String> {
        return prefixesOf(stem).filter { index.productsByIdentifier(it).isNotEmpty() }
    }

    /**
     * The prefixes of [stem] that are a first part, followed by at most [MAX_FIRST_PART_SUFFIX_TOKENS] tokens. Beyond
     * that cap a first part does not even compete.
     */
    private fun firstPartPrefixes(stem: String, index: PhotoMatchIndex): List<String> {
        return prefixesOf(stem, MAX_FIRST_PART_SUFFIX_TOKENS).filter { it in index.productsByFirstPart }
    }

    private fun prefixesOf(stem: String, maxSuffixTokens: Int = Int.MAX_VALUE): List<String> {
        val tokens = PhotoNameNormalizer.tokens(stem)
        return prefixTokenCounts(tokens.size, maxSuffixTokens).map { PhotoNameNormalizer.joinTokens(tokens.take(it)) }
    }
}

/**
 * Brands also run a colour, a view or an index straight onto an identifier, as in `ab123front.jpg` for `ab123`. Only
 * identifiers of [MIN_RUN_ON_IDENTIFIER_LENGTH] or more characters take part, and the text after one must not start
 * with a separator, which leaves `ab123_front.jpg` to [IdentifierSuffixPhotoMatchRule]. Every identifier the stem
 * starts with is offered and the longest wins, whichever run-on rule offers it, so the photo goes to the identifier
 * that explains most of its name. Each subclass names the identifiers it reads.
 */
internal abstract class RunOnPhotoMatchRule : PhotoMatchRule {
    /**
     * The distinct lengths of the identifiers this rule reads, longest first, so a stem is cut only at those lengths.
     */
    protected abstract fun identifierLengths(index: PhotoMatchIndex): List<Int>

    protected abstract fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int>

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        return identifierLengths(index).asSequence()
            .map { stem.take(it) }
            .filter { suffixAfter(stem, it) != null }
            .flatMapTo(mutableSetOf()) { offersTo(productsOf(it, index), it, PhotoMatchTier.LIKELY) }
    }

    /**
     * Without a separator, `12345` followed by `6` cannot be told apart from the number `123456`, which can be another
     * of the brand's products outside the sheet, so a digits-only stem never matches by this form. Otherwise the
     * floor of five letters and digits applies as in [IdentifierSuffixPhotoMatchRule.refusal].
     */
    override fun refusal(stem: String, identifier: PhotoIdentifier): UnassignedPhotoReason? {
        return when {
            PhotoNameNormalizer.isDigitsOnly(stem) -> UnassignedPhotoReason.DIGITS_ONLY
            identifier.isShort -> UnassignedPhotoReason.IDENTIFIER_TOO_SHORT
            else -> null
        }
    }

    companion object {
        /**
         * The tokens of the text [stem] runs on with after [identifier], or null when [stem] is not that run-on form.
         */
        fun suffixAfter(stem: String, identifier: String): List<String>? {
            val isRunOn = identifier.length >= MIN_RUN_ON_IDENTIFIER_LENGTH &&
                stem.length > identifier.length &&
                stem.startsWith(identifier) &&
                !PhotoNameNormalizer.isSeparator(stem[identifier.length])
            return if (isRunOn) PhotoNameNormalizer.tokens(stem.substring(identifier.length)) else null
        }
    }
}

/**
 * The run-on form on a derived or exact style identifier, so `ab1234x.jpg` goes to the style `ab1234` over `ab123`.
 * The photo keeps the [BulkImageMatcher.STYLE_CODE] label.
 *
 * Because the winning identifier is the longest one, the product name, which is the whole stem, wins over a style run
 * on within it, and the style `x dark` wins `x-darkfront.jpg` over the first part `x` that the suffix rule offers.
 */
internal object StyleCodeRunOnPhotoMatchRule : RunOnPhotoMatchRule() {
    override val matcher = BulkImageMatcher.STYLE_CODE

    override fun identifierLengths(index: PhotoMatchIndex): List<Int> = index.styleIdentifierLengths

    override fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int> = index.productsByAnyStyle(identifier)
}

/**
 * The run-on form on an option SKU, as in `AB1234front.jpg` for the SKU `AB1234`, for brands that shoot each option
 * and name its photos after the SKU. A SKU usually extends the style it belongs to, so `bluelagoon123a.jpg` goes to the
 * SKU `bluelagoon123` over the derived style `bluelagoon`. The photo keeps the [BulkImageMatcher.SKU] label.
 *
 * It comes after [StyleCodeRunOnPhotoMatchRule] in [PhotoResolver.rules], so a photo run on from an identifier that is
 * both an option SKU and a style stays under the style matcher's behaviour, and switching the SKU matcher on cannot
 * change how photos named after a style are handled.
 */
internal object SkuRunOnPhotoMatchRule : RunOnPhotoMatchRule() {
    override val matcher = BulkImageMatcher.SKU

    override fun identifierLengths(index: PhotoMatchIndex): List<Int> = index.optionSkuLengths

    override fun productsOf(identifier: String, index: PhotoMatchIndex): Set<Int> {
        return index.productsBySku[identifier].orEmpty()
    }
}

/**
 * The folded name treats every separator alike, so a photo can match a name the brand never spelled that way; unlike
 * the legacy whole-name match, this match is only likely.
 */
internal object NormalisedProductNamePhotoMatchRule : PhotoMatchRule {
    override val matcher = BulkImageMatcher.NORMALISED_PRODUCT_NAME

    override fun candidates(stem: String, index: PhotoMatchIndex): Set<PhotoMatchOffer> {
        return offersTo(index.productsByName[stem].orEmpty(), stem, PhotoMatchTier.LIKELY)
    }
}

private fun offersTo(products: Set<Int>, identifier: String, tier: PhotoMatchTier): Set<PhotoMatchOffer> {
    return products.mapTo(mutableSetOf()) { PhotoMatchOffer(it, PhotoIdentifier(identifier), tier) }
}

/**
 * Digits-only stems, such as camera counters, collide across products, but a product number of four or more digits,
 * such as `2024` or `12345`, is a real identifier for many brands, who name photos by it. So a digits-only stem may
 * match only through a number that long: the stem itself for the exact rules, and the identifier it starts with for
 * [IdentifierSuffixPhotoMatchRule]. Shorter numbers are left unassigned rather than risk attaching a counter.
 */
internal object DigitsOnlyPhotoStemGuard {
    private const val MIN_DIGITS_TO_MATCH = 4

    fun allowsExactMatch(stem: String): Boolean = !PhotoNameNormalizer.isDigitsOnly(stem) || hasEnoughDigits(stem)

    /** [identifier] is the identifier [stem] starts with that won the photo. */
    fun allowsSuffixMatch(stem: String, identifier: String): Boolean {
        return !PhotoNameNormalizer.isDigitsOnly(stem) || hasEnoughDigits(identifier)
    }

    private fun hasEnoughDigits(text: String): Boolean = text.count(Char::isDigit) >= MIN_DIGITS_TO_MATCH
}

/**
 * The sheet's identifiers and names, folded once per pass, each mapped to every product that has it. Two products
 * whose SKUs or names fold to the same text therefore share one entry and both become candidates. A first part is the
 * exception: it identifies a product only when no other product of the sheet has it, see [productsByFirstPart].
 */
internal class PhotoMatchIndex(products: List<PhotoSheetProduct>) {
    private val identifiersByProduct = products.associate { product ->
        product.firstRowNumber to ProductIdentifierDeriver.derive(product.rows.map(PhotoSheetRow::sku), product.style)
    }
    private val optionsByProduct = products.associate { it.firstRowNumber to ProductOptions(it.rows) }

    val productsBySku = productsByKey(products) { product ->
        identifiersOf(product.firstRowNumber).optionSkus.map(PhotoIdentifier::value)
    }
    val productsByStyle = productsByKey(products) { product ->
        listOfNotNull(identifiersOf(product.firstRowNumber).style?.value)
    }

    /** Kept apart from [productsByStyle] so a rule can tell a style the sheet named from one guessed from SKUs. */
    val productsByExactStyle = productsByKey(products) { product ->
        listOfNotNull(identifiersOf(product.firstRowNumber).exactStyle?.value)
    }
    val productsByName = productsByKey(products) { product ->
        listOfNotNull(product.name?.let(PhotoNameNormalizer::normalize))
    }

    /**
     * Each first part only one product of the sheet has. A first part two products share would turn every photo named
     * after either product's SKUs into a tie, so it identifies neither. Kept apart from the option SKUs and styles
     * because a first part takes only a capped suffix and never the run-on form.
     */
    val productsByFirstPart = productsByKey(products) { product ->
        identifiersOf(product.firstRowNumber).firstParts.map(PhotoIdentifier::value)
    }.filterValues { it.size == 1 }

    /**
     * The distinct lengths of the derived and exact style identifiers, longest first, so a stem is cut only at those
     * lengths.
     */
    val styleIdentifierLengths: List<Int> = lengthsLongestFirst(productsByStyle.keys + productsByExactStyle.keys)

    /** The distinct lengths of the option SKUs, longest first, so a stem is cut only at those lengths. */
    val optionSkuLengths: List<Int> = lengthsLongestFirst(productsBySku.keys)

    fun identifiersOf(firstRowNumber: Int): ProductIdentifiers = identifiersByProduct.getValue(firstRowNumber)

    fun optionsOf(firstRowNumber: Int): ProductOptions = optionsByProduct.getValue(firstRowNumber)

    fun productsByIdentifier(identifier: String): Set<Int> {
        return productsBySku[identifier].orEmpty() + productsByAnyStyle(identifier)
    }

    /** The products whose derived or exact style is [style], since brands name photos by either. */
    fun productsByAnyStyle(style: String): Set<Int> {
        return productsByStyle[style].orEmpty() + productsByExactStyle[style].orEmpty()
    }

    private fun productsByKey(
        products: List<PhotoSheetProduct>,
        keysOf: (PhotoSheetProduct) -> List<String>,
    ): Map<String, Set<Int>> {
        val productsByKey = mutableMapOf<String, MutableSet<Int>>()
        for (product in products) {
            keysOf(product).forEach { key -> productsByKey.getOrPut(key) { mutableSetOf() } += product.firstRowNumber }
        }
        return productsByKey
    }

    private fun lengthsLongestFirst(keys: Set<String>): List<Int> {
        return keys.mapTo(sortedSetOf(reverseOrder()), String::length).toList()
    }
}
