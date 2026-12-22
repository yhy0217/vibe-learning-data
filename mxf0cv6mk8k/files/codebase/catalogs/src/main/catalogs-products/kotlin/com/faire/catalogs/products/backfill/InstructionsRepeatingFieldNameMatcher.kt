package com.faire.catalogs.products.backfill

internal object InstructionsRepeatingFieldNameMatcher {
    private val WHITESPACE_RUN = Regex("(?U)\\s+")

    fun repeatsFieldName(instructions: String, fieldName: String?): Boolean {
        if (fieldName == null) return false
        val normalizedInstructions = normalize(instructions)
        return normalizedInstructions.isNotEmpty() && normalizedInstructions == normalize(fieldName)
    }

    private fun normalize(value: String): String = value.trim().replace(WHITESPACE_RUN, " ")
}
