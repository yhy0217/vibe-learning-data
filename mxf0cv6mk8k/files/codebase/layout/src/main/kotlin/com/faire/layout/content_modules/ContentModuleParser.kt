package com.faire.layout.content_modules

import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content.ModuleContent
import com.faire.layout.content.ModuleList
import com.faire.layout.content.ModuleListItem
import com.faire.layout.content.ModuleListItemPart
import com.faire.layout.content.ModuleTable
import com.faire.layout.content.ModuleTableCol
import com.faire.layout.content.ModuleTableColPart
import com.faire.layout.content.ModuleTableRow
import com.faire.layout.content.ModuleTableRowCell
import com.faire.layout.content.ModuleTableRowCellPart
import com.faire.layout.content.ModuleText
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import java.time.Instant
import java.time.ZoneOffset

private const val ITEMS_FIELD = "items"
private const val IS_ORDERED_FIELD = "isOrdered"
private const val COLUMNS_FIELD = "columns"
private const val ROWS_FIELD = "rows"

/**
 * Parses a raw string from the content modules Dynamo table into a list of [ModuleContent].
 *
 * The raw string is composed of one or more pieces separated by [DIVIDER]. Each piece is either:
 *  - A markdown string that becomes a [ModuleText].
 *  - A JSON-encoded [ModuleList] (root has `items` + `isOrdered` fields).
 *  - A JSON-encoded [ModuleTable] (root has `columns` + `rows` fields).
 *
 * Images ([com.faire.layout.content.ModuleImage]) are not supported in the initial release and are
 * therefore not produced by this parser.
 *
 * Any malformed input causes a [ContentModuleParseException] to be thrown.
 */
internal object ContentModuleParser {
    const val DIVIDER: String = "+-+DIVIDER+-+"

    fun parseRawArticleMetadata(rawArticleMetadata: String): ArticleMetadata {
        val trimmed = rawArticleMetadata.trim()
        if (!looksLikeJsonObject(trimmed)) {
            throw ContentModuleParseException(
                "Article metadata must be a JSON object.",
            )
        }
        val jsonObject = parseJsonObjectOrThrow(trimmed)
        return ArticleMetadata(
            urlIdentifier = readStringField(jsonObject, "urlIdentifier", context = "article metadata"),
            title = readStringField(jsonObject, "title", context = "article metadata"),
            publishedDate = readEpochSecondsAsIsoDate(jsonObject, "publishedDate", context = "article metadata"),
            category = readStringField(jsonObject, "category", context = "article metadata"),
            h1 = readStringField(jsonObject, "h1", context = "article metadata"),
            h2 = readStringField(jsonObject, "h2", context = "article metadata"),
            metaTitle = readStringField(jsonObject, "metaTitle", context = "article metadata"),
            metaDescription = readStringField(jsonObject, "metaDescription", context = "article metadata"),
        )
    }

    fun parseRawModuleContents(rawModule: String): List<ModuleContent> {
        val contents = rawModule.split(DIVIDER)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { parsePiece(it) }
            .toList()

        if (contents.isEmpty()) {
            throw ContentModuleParseException(
                "Raw content string produced no module contents after parsing.",
            )
        }
        return contents
    }

    private fun parsePiece(piece: String): ModuleContent {
        return if (looksLikeJsonObject(piece)) {
            val jsonObject = parseJsonObjectOrThrow(piece)
            when {
                jsonObject.has(ITEMS_FIELD) && jsonObject.has(IS_ORDERED_FIELD) -> {
                    ModuleContent(list = parseModuleList(jsonObject))
                }
                jsonObject.has(COLUMNS_FIELD) && jsonObject.has(ROWS_FIELD) -> {
                    ModuleContent(table = parseModuleTable(jsonObject))
                }
                else -> throw ContentModuleParseException(
                    "Unrecognized JSON object in content piece; expected '$ITEMS_FIELD'+" +
                        "'$IS_ORDERED_FIELD' (list) or '$COLUMNS_FIELD'+'$ROWS_FIELD' (table).",
                )
            }
        } else {
            ModuleContent(text = parseModuleText(piece))
        }
    }

    private fun looksLikeJsonObject(piece: String): Boolean {
        return piece.startsWith("{") && piece.endsWith("}")
    }

    private fun parseJsonObjectOrThrow(piece: String): JsonObject {
        val element = try {
            JsonParser.parseString(piece)
        } catch (e: JsonSyntaxException) {
            throw ContentModuleParseException(
                "Content piece looks like JSON but could not be parsed: ${e.message}",
                cause = e,
            )
        }
        if (!element.isJsonObject) {
            throw ContentModuleParseException(
                "Content piece looks like JSON but is not a JSON object.",
            )
        }
        return element.asJsonObject
    }

    private fun parseModuleText(piece: String): ModuleText {
        return ModuleText(text = piece, isMarkdown = true)
    }

    private fun parseModuleList(jsonObject: JsonObject): ModuleList {
        val isOrdered = readBooleanField(jsonObject, IS_ORDERED_FIELD, context = "list")
        val itemsArray = readArrayField(jsonObject, ITEMS_FIELD, context = "list")
        if (itemsArray.isEmpty) {
            throw ContentModuleParseException("List must contain at least one item.")
        }

        val items = itemsArray.map { item ->
            if (!item.isJsonArray) {
                throw ContentModuleParseException(
                    "List item must be a JSON array of parts.",
                )
            }
            parseListItem(item.asJsonArray)
        }

        return ModuleList(items = items, isOrdered = isOrdered)
    }

    private fun parseListItem(partsArray: JsonArray): ModuleListItem {
        if (partsArray.isEmpty) {
            throw ContentModuleParseException("List item must contain at least one part.")
        }
        val parts = partsArray.map { part -> parseListItemPart(part) }
        return ModuleListItem(parts = parts)
    }

    private fun parseListItemPart(part: JsonElement): ModuleListItemPart {
        if (part.isJsonObject) {
            val nested = part.asJsonObject
            if (!(nested.has(ITEMS_FIELD) && nested.has(IS_ORDERED_FIELD))) {
                throw ContentModuleParseException(
                    "Nested list part must have '$ITEMS_FIELD' and '$IS_ORDERED_FIELD' fields.",
                )
            }
            return ModuleListItemPart(subList = parseModuleList(nested))
        }
        if (!(part.isJsonPrimitive && part.asJsonPrimitive.isString)) {
            throw ContentModuleParseException(
                "List item part must be a markdown string or a nested list object.",
            )
        }
        return ModuleListItemPart(text = parseMarkdownStringPart(part, context = "list item"))
    }

    private fun parseModuleTable(jsonObject: JsonObject): ModuleTable {
        val columnsArray = readArrayField(jsonObject, COLUMNS_FIELD, context = "table")
        val rowsArray = readArrayField(jsonObject, ROWS_FIELD, context = "table")

        if (columnsArray.isEmpty) {
            throw ContentModuleParseException("Table must contain at least one column.")
        }
        if (rowsArray.isEmpty) {
            throw ContentModuleParseException("Table must contain at least one row.")
        }

        val columns = columnsArray.map { column ->
            if (!column.isJsonArray) {
                throw ContentModuleParseException(
                    "Table column must be a JSON array of parts.",
                )
            }
            parseTableColumn(column.asJsonArray)
        }

        val expectedCellCount = columns.size
        val rows = rowsArray.map { row ->
            if (!row.isJsonArray) {
                throw ContentModuleParseException(
                    "Table row must be a JSON array of cells.",
                )
            }
            parseTableRow(row.asJsonArray, expectedCellCount)
        }

        return ModuleTable(columns = columns, rows = rows)
    }

    private fun parseTableColumn(partsArray: JsonArray): ModuleTableCol {
        if (partsArray.isEmpty) {
            throw ContentModuleParseException(
                "Table column must contain at least one part.",
            )
        }
        val parts = partsArray.map { part ->
            ModuleTableColPart(text = parseMarkdownStringPart(part, context = "table column"))
        }
        return ModuleTableCol(parts = parts)
    }

    private fun parseTableRow(cellsArray: JsonArray, expectedCellCount: Int): ModuleTableRow {
        if (cellsArray.size() != expectedCellCount) {
            throw ContentModuleParseException(
                "Table row has ${cellsArray.size()} cells but the table declares " +
                    "$expectedCellCount columns.",
            )
        }
        val cells = cellsArray.map { cell ->
            if (!cell.isJsonArray) {
                throw ContentModuleParseException(
                    "Table row cell must be a JSON array of parts.",
                )
            }
            parseTableRowCell(cell.asJsonArray)
        }
        return ModuleTableRow(cells = cells)
    }

    private fun parseTableRowCell(partsArray: JsonArray): ModuleTableRowCell {
        if (partsArray.isEmpty) {
            throw ContentModuleParseException(
                "Table row cell must contain at least one part.",
            )
        }
        val parts = partsArray.map { part ->
            ModuleTableRowCellPart(
                text = parseMarkdownStringPart(part, context = "table row cell"),
            )
        }
        return ModuleTableRowCell(parts = parts)
    }

    private fun parseMarkdownStringPart(element: JsonElement, context: String): ModuleText {
        if (!(element.isJsonPrimitive && element.asJsonPrimitive.isString)) {
            throw ContentModuleParseException(
                "$context part must be a markdown string.",
            )
        }
        return parseModuleText(element.asString)
    }

    private fun readArrayField(
        jsonObject: JsonObject,
        fieldName: String,
        context: String,
    ): JsonArray {
        val element = jsonObject.get(fieldName)
            ?: throw ContentModuleParseException(
                "$context is missing required '$fieldName' field.",
            )
        if (!element.isJsonArray) {
            throw ContentModuleParseException(
                "$context field '$fieldName' must be a JSON array.",
            )
        }
        return element.asJsonArray
    }

    private fun readStringField(
        jsonObject: JsonObject,
        fieldName: String,
        context: String,
    ): String {
        val element = jsonObject.get(fieldName)
            ?: throw ContentModuleParseException(
                "$context is missing required '$fieldName' field.",
            )
        if (!element.isJsonPrimitive || !element.asJsonPrimitive.isString) {
            throw ContentModuleParseException(
                "$context field '$fieldName' must be a string.",
            )
        }
        return element.asString
    }

    /**
     * Reads a JSON number field as a unix-epoch-in-seconds timestamp and formats it as an
     * ISO-8601 local date string in UTC (`yyyy-MM-dd`).
     *
     * Example: `1737033600` → `"2025-01-16"`.
     */
    private fun readEpochSecondsAsIsoDate(
        jsonObject: JsonObject,
        fieldName: String,
        context: String,
    ): String {
        val element = jsonObject.get(fieldName)
            ?: throw ContentModuleParseException(
                "$context is missing required '$fieldName' field.",
            )
        if (!element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) {
            throw ContentModuleParseException(
                "$context field '$fieldName' must be a number (unix epoch in seconds).",
            )
        }
        val epochSeconds = try {
            element.asJsonPrimitive.asLong
        } catch (e: NumberFormatException) {
            throw ContentModuleParseException(
                "$context field '$fieldName' must be an integer unix epoch in seconds.",
                cause = e,
            )
        }
        return Instant.ofEpochSecond(epochSeconds).atZone(ZoneOffset.UTC).toLocalDate().toString()
    }

    private fun readBooleanField(
        jsonObject: JsonObject,
        fieldName: String,
        context: String,
    ): Boolean {
        val element = jsonObject.get(fieldName)
            ?: throw ContentModuleParseException(
                "$context is missing required '$fieldName' field.",
            )
        if (!element.isJsonPrimitive || !element.asJsonPrimitive.isBoolean) {
            throw ContentModuleParseException(
                "$context field '$fieldName' must be a boolean.",
            )
        }
        return element.asBoolean
    }
}
