package com.faire.catalogs.bulk_products.images

private const val STORED_FOLDER_DELIMITER = "____"

/**
 * When a brand drops a folder of photos, the brand's browser folds each subfolder into the photo's file name with four
 * spaces between levels, so `Shoot A/IMG_1.jpg` arrives as `Shoot A    IMG_1.jpg` and is stored, like every key callers
 * pass, lowercase with underscores: `shoot_a____img_1.jpg`. Brands still type the photo's own name and name files after
 * SKUs, so the matchers read a folded key by its leaf too. A file name holding four underscores in a row is cut early;
 * the matchers try the whole key first, so such a name is still found when typed in full.
 */
internal object FolderFoldedImageKey {
    fun isFolded(key: String): Boolean = STORED_FOLDER_DELIMITER in key

    /** The photo's own name, without the folders in front of it. */
    fun leafOf(key: String): String = key.substringAfterLast(STORED_FOLDER_DELIMITER).ifEmpty { key }

    /**
     * Every name the photo's own name can be when the delimiter sits in a longer run of underscores, [leafOf] first:
     * `shoot_a_____mg_1234.jpg` may be the camera file `_MG_1234.JPG` in `Shoot A` or `mg_1234.jpg` in `Shoot A_`.
     */
    fun leavesOf(key: String): List<String> {
        val delimiterStart = key.lastIndexOf(STORED_FOLDER_DELIMITER)
        if (delimiterStart < 0) {
            return listOf(key)
        }

        val leaf = key.substring(delimiterStart + STORED_FOLDER_DELIMITER.length)
        if (leaf.isEmpty()) {
            return listOf(key)
        }

        val extraUnderscores = key.substring(0, delimiterStart).takeLastWhile { it == '_' }.length
        return (0..extraUnderscores).map { "_".repeat(it) + leaf }
    }

    /** The folder that holds the photo, the level just before [leafOf]. */
    fun folderOf(key: String): String = key.substringBeforeLast(STORED_FOLDER_DELIMITER).substringAfterLast(STORED_FOLDER_DELIMITER)

    /**
     * The key as it reads when a brand types the full folded name in Product Images: that column splits a cell on
     * spaces and drops blank pieces, so the four spaces come back as one.
     */
    fun collapsedOf(key: String): String = key.replace(STORED_FOLDER_DELIMITER, "_")

    /** The names a template cell may give a folded key besides the key itself, in the order the matchers try them. */
    fun alternativeNamesOf(key: String): List<String> = listOf(collapsedOf(key)) + leavesOf(key)
}

/** [withExtension] tells that the typed name carried the key's extension, which the matchers count as an exact name. */
data class FolderFoldedKeyMatch(val key: String, val withExtension: Boolean)

/**
 * Finds the folded upload a template cell names, for a name no whole key matched; callers try whole keys first so a
 * whole-key match always wins. The collapsed name is tried before the leaves, each as it is, without the key's
 * extension, then without both. When several keys share the name, as the same file in two folders, only the one whose
 * folder is named after one of the product's SKUs or its style wins; if no folder or more than one qualifies, none
 * does, because a guess could attach another product's photo. Each name is looked up in constant time.
 */
class FolderFoldedImageKeys(keys: Collection<String>) {
    private val foldedKeys = keys.filter { FolderFoldedImageKey.isFolded(it) }
    private val collapsedNames = FolderFoldedNames(foldedKeys) { listOf(FolderFoldedImageKey.collapsedOf(it)) }
    private val leafNames = FolderFoldedNames(foldedKeys) { FolderFoldedImageKey.leavesOf(it) }

    /** [productSkus] are the SKUs of every row of the product whose cell typed [name]. */
    fun match(name: String, productSkus: List<String?>): FolderFoldedKeyMatch? {
        val lowercaseName = name.lowercase()
        val candidates = collapsedNames.candidates(lowercaseName) ?: leafNames.candidates(lowercaseName) ?: return null
        return pick(candidates.keys, productSkus)?.let { FolderFoldedKeyMatch(it, candidates.withExtension) }
    }

    /** Every folded key [match] could pick for [name] from any listing of these keys, for callers that reserve them. */
    fun keysNamedBy(name: String): Set<String> {
        val lowercaseName = name.lowercase()
        return collapsedNames.keysNamedBy(lowercaseName) + leafNames.keysNamedBy(lowercaseName)
    }

    /** Product names are matched by the leaf written without an extension, the way they are matched to whole keys. */
    fun matchProductName(name: String, productSkus: List<String?>): String? {
        return leafNames.keysByNameWithoutExtension[name.lowercase()]?.let { pick(it, productSkus) }
    }

    private fun pick(keys: List<String>, productSkus: List<String?>): String? {
        if (keys.size == 1) {
            return keys.single()
        }

        val identifiers = ProductIdentifierDeriver.derive(productSkus)
        val folderNames = identifiers.optionSkus.map { it.value } + listOfNotNull(identifiers.style?.value)
        return keys.singleOrNull { PhotoNameNormalizer.normalize(FolderFoldedImageKey.folderOf(it)) in folderNames }
    }

    private class Candidates(val keys: List<String>, val withExtension: Boolean)

    private class FolderFoldedNames(foldedKeys: List<String>, namesOf: (String) -> List<String>) {
        private val keysByName = mutableMapOf<String, MutableList<String>>()
        val keysByNameWithoutExtension = mutableMapOf<String, MutableList<String>>()

        init {
            for (key in foldedKeys) {
                for (name in namesOf(key.lowercase()).distinct()) {
                    keysByName.getOrPut(name) { mutableListOf() } += key
                    keysByNameWithoutExtension.getOrPut(name.substringBeforeLast('.')) { mutableListOf() } += key
                }
            }
        }

        fun candidates(name: String): Candidates? {
            val exactKeys = keysByName[name]
            if (exactKeys != null) {
                return Candidates(exactKeys, withExtension = true)
            }

            return keysWithoutExtension(name).firstOrNull()?.let { Candidates(it, withExtension = false) }
        }

        fun keysNamedBy(name: String): Set<String> {
            return (listOfNotNull(keysByName[name]) + keysWithoutExtension(name)).flatMapTo(mutableSetOf()) { it }
        }

        private fun keysWithoutExtension(name: String): List<List<String>> {
            val nameWithoutExtension = name.substringBeforeLast('.')
            return listOfNotNull(keysByNameWithoutExtension[name], keysByNameWithoutExtension[nameWithoutExtension])
        }
    }
}
