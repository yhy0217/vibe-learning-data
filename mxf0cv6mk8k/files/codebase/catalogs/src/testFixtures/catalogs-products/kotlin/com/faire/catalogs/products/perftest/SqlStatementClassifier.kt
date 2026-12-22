package com.faire.catalogs.products.perftest

private const val MAX_UNCLASSIFIED_LENGTH = 60

private val LEADING_COMMENTS = """^\s*(/\*[\s\S]*?\*/\s*)+""".toRegex()
private val WHITESPACE = """\s+""".toRegex()
private val IDENTIFIER_QUOTES = """["`]""".toRegex()

private val TABLE_PATTERNS = mapOf(
    "select" to """\bfrom ([^\s,()]+)""".toRegex(),
    "insert" to """^insert (?:ignore )?into ([^\s(]+)""".toRegex(),
    "upsert" to """^upsert into ([^\s(]+)""".toRegex(),
    "update" to """^update (\S+)""".toRegex(),
    "delete" to """^delete from (\S+)""".toRegex(),
)

internal object SqlStatementClassifier {
    fun classify(sql: String): String {
        val normalized = sql.replaceFirst(LEADING_COMMENTS, "").trim().replace(WHITESPACE, " ").lowercase()
        val keyword = normalized.substringBefore(' ')
        val table = TABLE_PATTERNS[keyword]?.find(normalized)?.groupValues?.get(1)
            ?: return normalized.take(MAX_UNCLASSIFIED_LENGTH)
        return "$keyword ${table.replace(IDENTIFIER_QUOTES, "").substringAfterLast('.')}"
    }
}
