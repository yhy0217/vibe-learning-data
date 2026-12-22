package com.faire.catalogs.bulk_products.service

internal data class CustomizationLegacyAliasWrites(
    val legacyCharLimit: Int? = null,
    val groupOneCharLimit: Int? = null,
) {
    fun hasConflict(): Boolean =
        legacyCharLimit != null && groupOneCharLimit != null && legacyCharLimit != groupOneCharLimit

    fun writtenCharLimit(): Int? = groupOneCharLimit ?: legacyCharLimit
}
