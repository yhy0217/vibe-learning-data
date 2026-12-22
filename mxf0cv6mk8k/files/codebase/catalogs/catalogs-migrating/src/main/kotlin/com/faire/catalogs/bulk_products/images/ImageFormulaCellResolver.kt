package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES_FOR_VALIDATION
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet

private const val MAX_FORMULA_LENGTH = 8192

private val IMAGE_COLUMN_IDENTIFIERS: Set<String> =
    setOf(OPTION_IMAGE, PRODUCT_IMAGES, PRODUCT_IMAGES_FOR_VALIDATION).mapTo(mutableSetOf()) { it.value }
private val FORMULA_WHITESPACE = setOf(' ', '\t', '\n', '\u000B', '\u000C', '\r')
private val FUNCTION_PREFIXES = listOf("_xlfn.", "_xludf.")
private val URL_FUNCTIONS = listOf("IMAGE", "HYPERLINK")

/**
 * Lets both bulk uploaders take image URLs out of `IMAGE()` and `HYPERLINK()` formulas in a product sheet read with
 * the XLSX reader's formula text kept, while every other cell reads as it does without it.
 *
 * Neither cell's value is the URL: an `IMAGE()` cell's stored result is the picture (empty text from Google Sheets,
 * `#VALUE!` from Excel) and a `HYPERLINK()` cell shows its label. In an image column, a cell whose formula is itself
 * that call, with quoted text as its first argument, is read as that text, so it then goes through the image cell
 * parser like a typed URL. Every other cell keeps the value the reader gave it, and the first cell the reader couldn't
 * read fails the sheet with the reader's own error, as the reader would have without formula text.
 * Callers run this before validating the sheet, because the validated sheet is stored as cell values only.
 */
object ImageFormulaCellResolver {
    /**
     * [identifierRow] is null when the sheet has none, so no column counts as an image column. A column is found the
     * way the sheet parser finds it, by the identifier's position in the row, so the URL lands in the cell the parser
     * reads for that column.
     */
    fun resolve(sheet: UnvalidatedSheet, identifierRow: UnvalidatedRow?): Result {
        if (sheet.rows.none { row -> row.cells.any { it.formula != null } }) return Result.Success(sheet)

        val imageColumnIndices = identifierRow?.cells.orEmpty()
            .mapIndexedNotNull { index, cell -> index.takeIf { cell.value in IMAGE_COLUMN_IDENTIFIERS } }
            .toSet()
        var formulaCellCount = 0
        var resolvedCount = 0
        val resolvedRows = sheet.rows.map { row ->
            val cells = row.cells.map resolveCell@{ cell ->
                if (cell.columnIndex !in imageColumnIndices) return@resolveCell cell
                val formula = cell.formula ?: return@resolveCell cell

                // Include unsupported formulas so the readout measures how many formula cells yielded a URL.
                formulaCellCount++
                val url = readUrl(formula) ?: return@resolveCell cell
                resolvedCount++
                cell.withFormulaUrl(url)
            }
            UnvalidatedRow(rowNumber = row.rowNumber, cells = cells, key = row.key)
        }

        val readError = resolvedRows.firstNotNullOfOrNull { row -> row.cells.firstNotNullOfOrNull { it.readError } }
        if (readError != null) return Result.Error(readError)

        return Result.Success(sheet.copy(rows = resolvedRows), formulaCellCount, resolvedCount)
    }

    /**
     * A first argument that is a cell reference or a concatenation is not a URL this can know without evaluating the
     * sheet, and a formula longer than Excel allows is not one Excel wrote, so both return null and the cell reads as
     * before. The text is not checked as a URL: the image cell parser does that, as for typed text.
     */
    internal fun readUrl(formula: String): String? {
        if (formula.length > MAX_FORMULA_LENGTH) return null

        val quotedArgument = UrlFormulaScanner(formula).readQuotedFirstArgument() ?: return null
        return quotedArgument.replace("\"\"", "\"").trim().takeIf { it.isNotEmpty() }
    }

    sealed interface Result {
        data class Success(
            val sheet: UnvalidatedSheet,
            val formulaCellCount: Int = 0,
            val resolvedCount: Int = 0,
        ) : Result

        data class Error(val error: XlsxError) : Result
    }
}

private fun UnvalidatedCell.withFormulaUrl(url: String): UnvalidatedCell {
    return UnvalidatedCell(
        columnIndex = columnIndex,
        type = type,
        value = url,
        hyperlink = hyperlink,
        formula = formula,
    )
}

/**
 * Reads the quoted first argument of a formula that is itself an `IMAGE()` or `HYPERLINK()` call. It is a scanner
 * rather than a regex so it stays deterministic and linear, one pass with no backtracking and no regex recursion on
 * long arguments. Function names match ignoring case with Unicode case folding, as Kotlin's `RegexOption.IGNORE_CASE`
 * does, and whitespace is only `[ \t\n\u000B\f\r]`, as a regex `\s` is.
 */
private class UrlFormulaScanner(private val formula: String) {
    private var position = 0

    fun readQuotedFirstArgument(): String? {
        skipWhitespace()
        consume('=')
        skipWhitespace()
        FUNCTION_PREFIXES.any { consumeIgnoringCase(it) }
        if (URL_FUNCTIONS.none { consumeIgnoringCase(it) }) return null

        skipWhitespace()
        if (!consume('(')) return null

        skipWhitespace()
        val argument = readStringLiteral() ?: return null
        skipWhitespace()
        return argument.takeIf { consume(',') || consume(')') }
    }

    /** Returns the literal's text with its doubled quotes still doubled, or null if it has no closing quote. */
    private fun readStringLiteral(): String? {
        if (!consume('"')) return null

        val start = position
        while (position < formula.length) {
            when {
                formula[position] != '"' -> position++
                formula.getOrNull(position + 1) == '"' -> position += 2
                else -> {
                    position++
                    return formula.substring(start, position - 1)
                }
            }
        }
        return null
    }

    private fun skipWhitespace() {
        while (formula.getOrNull(position) in FORMULA_WHITESPACE) position++
    }

    private fun consume(char: Char): Boolean {
        val matches = formula.getOrNull(position) == char
        if (matches) position++
        return matches
    }

    private fun consumeIgnoringCase(keyword: String): Boolean {
        val matches = formula.regionMatches(position, keyword, 0, keyword.length, ignoreCase = true)
        if (matches) position += keyword.length
        return matches
    }
}
