package com.faire.layout.content_modules

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content.ArticleMetadata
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
import com.faire.layout.content_modules.ContentModuleParser.DIVIDER
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ContentModuleParserTest {

    @Test
    fun `parses a single markdown text piece`() {
        val result = ContentModuleParser.parseRawModuleContents("Some **markdown** text")

        assertThat(result).hasSize(1)
        assertThat(result[0].text).isEqualTo(ModuleText(text = "Some **markdown** text", isMarkdown = true))
        assertThat(result[0].list).isNull()
        assertThat(result[0].table).isNull()
        assertThat(result[0].image).isNull()
    }

    @Test
    fun `trims leading and trailing whitespace on pieces before classification`() {
        val raw = "   hello world   " + DIVIDER + "\tsecond piece\n"

        val result = ContentModuleParser.parseRawModuleContents(raw)

        assertThat(result).hasSize(2)
        assertThat(result[0].text).isEqualTo(ModuleText(text = "hello world", isMarkdown = true))
        assertThat(result[1].text).isEqualTo(ModuleText(text = "second piece", isMarkdown = true))
    }

    @Test
    fun `skips blank pieces between dividers`() {
        val raw = "first piece" + DIVIDER + "   " + DIVIDER + "second piece"

        val result = ContentModuleParser.parseRawModuleContents(raw)

        assertThat(result).hasSize(2)
        assertThat(result[0].text?.text).isEqualTo("first piece")
        assertThat(result[1].text?.text).isEqualTo("second piece")
    }

    @Test
    fun `parses multiple pieces of mixed types`() {
        val listJson = """{"isOrdered": false, "items": [["item A"], ["item B"]]}"""
        val tableJson = """{"columns": [["Size"]], "rows": [[["Small"]]]}"""
        val raw = "intro text" + DIVIDER + listJson + DIVIDER + tableJson

        val result = ContentModuleParser.parseRawModuleContents(raw)

        assertThat(result).hasSize(3)
        assertThat(result[0].text?.text).isEqualTo("intro text")
        assertThat(result[1].list).isNotNull()
        assertThat(result[2].table).isNotNull()
    }

    @Test
    fun `parses an unordered list with simple items`() {
        val json = """{"isOrdered": false, "items": [["first"], ["second"]]}"""

        val result = ContentModuleParser.parseRawModuleContents(json)

        val expectedList = ModuleList(
            isOrdered = false,
            items = listOf(
                ModuleListItem(
                    parts = listOf(
                        ModuleListItemPart(text = ModuleText(text = "first", isMarkdown = true)),
                    ),
                ),
                ModuleListItem(
                    parts = listOf(
                        ModuleListItemPart(text = ModuleText(text = "second", isMarkdown = true)),
                    ),
                ),
            ),
        )
        assertThat(result).hasSize(1)
        assertThat(result[0].list).isEqualTo(expectedList)
    }

    @Test
    fun `parses an ordered list with nested sub-list`() {
        val json = """
            {
              "isOrdered": true,
              "items": [
                ["top-level", {"isOrdered": false, "items": [["nested"]]}]
              ]
            }
        """.trimIndent()

        val result = ContentModuleParser.parseRawModuleContents(json)

        val parsedList = result.single().list
        assertThat(parsedList).isNotNull()
        assertThat(parsedList!!.isOrdered).isTrue()
        assertThat(parsedList.items).hasSize(1)
        val parts = parsedList.items[0].parts
        assertThat(parts).hasSize(2)
        assertThat(parts[0].text).isEqualTo(ModuleText(text = "top-level", isMarkdown = true))
        assertThat(parts[1].subList).isEqualTo(
            ModuleList(
                isOrdered = false,
                items = listOf(
                    ModuleListItem(
                        parts = listOf(
                            ModuleListItemPart(text = ModuleText(text = "nested", isMarkdown = true)),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `parses a table with matching column and row counts`() {
        val json = """
            {"columns": [["Size"], ["Color"], ["Price"]],
             "rows": [[["Small"], ["Green"], ["10USD"]],
                      [["Large"], ["Red"], ["15USD"]]]}
        """.trimIndent()

        val result = ContentModuleParser.parseRawModuleContents(json)

        val expected = ModuleTable(
            columns = listOf(
                ModuleTableCol(
                    parts = listOf(
                        ModuleTableColPart(text = ModuleText(text = "Size", isMarkdown = true)),
                    ),
                ),
                ModuleTableCol(
                    parts = listOf(
                        ModuleTableColPart(text = ModuleText(text = "Color", isMarkdown = true)),
                    ),
                ),
                ModuleTableCol(
                    parts = listOf(
                        ModuleTableColPart(text = ModuleText(text = "Price", isMarkdown = true)),
                    ),
                ),
            ),
            rows = listOf(
                ModuleTableRow(
                    cells = listOf(
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "Small", isMarkdown = true)),
                            ),
                        ),
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "Green", isMarkdown = true)),
                            ),
                        ),
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "10USD", isMarkdown = true)),
                            ),
                        ),
                    ),
                ),
                ModuleTableRow(
                    cells = listOf(
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "Large", isMarkdown = true)),
                            ),
                        ),
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "Red", isMarkdown = true)),
                            ),
                        ),
                        ModuleTableRowCell(
                            parts = listOf(
                                ModuleTableRowCellPart(text = ModuleText(text = "15USD", isMarkdown = true)),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertThat(result.single().table).isEqualTo(expected)
    }

    @Test
    fun `parses a table with multiple parts per column and cell`() {
        val json = """
            {"columns": [["Part A", "Part B"]],
             "rows": [[["Cell part 1", "Cell part 2"]]]}
        """.trimIndent()

        val result = ContentModuleParser.parseRawModuleContents(json)

        val table = result.single().table
        assertThat(table).isNotNull()
        assertThat(table!!.columns.single().parts.map { it.text?.text }).containsExactly("Part A", "Part B")
        assertThat(table.rows.single().cells.single().parts.map { it.text?.text })
            .containsExactly("Cell part 1", "Cell part 2")
    }

    @Test
    fun `throws when raw string produces no pieces`() {
        assertThatThrownBy { ContentModuleParser.parseRawModuleContents("") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("no module contents")

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents("   " + DIVIDER + "   ") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("no module contents")
    }

    @Test
    fun `throws when piece looks like JSON but is malformed`() {
        assertThatThrownBy { ContentModuleParser.parseRawModuleContents("{not valid json}") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("could not be parsed")
    }

    @Test
    fun `throws when JSON object is not a list or table shape`() {
        assertThatThrownBy { ContentModuleParser.parseRawModuleContents("""{"foo": "bar"}""") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("Unrecognized JSON object")
    }

    @Test
    fun `throws when list items array is empty`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"isOrdered": true, "items": []}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("at least one item")
    }

    @Test
    fun `throws when list item has no parts`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"isOrdered": true, "items": [[]]}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("at least one part")
    }

    @Test
    fun `throws when list isOrdered field is missing`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"items": [["a"]]}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("Unrecognized JSON object")
    }

    @Test
    fun `throws when list isOrdered field is not a boolean`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"isOrdered": "yes", "items": [["a"]]}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("isOrdered")
    }

    @Test
    fun `throws when list item part is not a string or nested list object`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"isOrdered": false, "items": [[42]]}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("markdown string or a nested list")
    }

    @Test
    fun `throws when nested list object is missing required fields`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents(
                """{"isOrdered": false, "items": [[{"foo": "bar"}]]}""",
            )
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("Nested list part")
    }

    @Test
    fun `throws when table has zero columns`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"columns": [], "rows": [[["x"]]]}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("at least one column")
    }

    @Test
    fun `throws when table has zero rows`() {
        assertThatThrownBy {
            ContentModuleParser.parseRawModuleContents("""{"columns": [["Size"]], "rows": []}""")
        }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("at least one row")
    }

    @Test
    fun `throws when row cell count does not match column count`() {
        val json = """
            {"columns": [["Size"], ["Color"]],
             "rows": [[["Small"]]]}
        """.trimIndent()

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("declares 2 columns")
    }

    @Test
    fun `throws when table column parts array is empty`() {
        val json = """{"columns": [[]], "rows": [[["x"]]]}"""

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("Table column must contain at least one part")
    }

    @Test
    fun `throws when table row cell parts array is empty`() {
        val json = """{"columns": [["Size"]], "rows": [[[]]]}"""

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("Table row cell must contain at least one part")
    }

    @Test
    fun `throws when table column part is not a string`() {
        val json = """{"columns": [[123]], "rows": [[["x"]]]}"""

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("table column part must be a markdown string")
    }

    @Test
    fun `throws when table row cell part is not a string`() {
        val json = """{"columns": [["Size"]], "rows": [[[123]]]}"""

        assertThatThrownBy { ContentModuleParser.parseRawModuleContents(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("table row cell part must be a markdown string")
    }

    @Test
    fun `parseArticleMetadata parses all fields`() {
        val json = """
            {
              "urlIdentifier": "/home_living/bath/bath-decor",
              "title": "Bath Decor",
              "publishedDate": 1737033600,
              "category": "home_living",
              "h1": "Bath Decor Ideas",
              "h2": "Top Picks",
              "metaTitle": "Bath Decor | Faire",
              "metaDescription": "Discover bath decor from top brands."
            }
        """.trimIndent()

        val result = ContentModuleParser.parseRawArticleMetadata(json)

        assertThat(result).isEqualTo(
            ArticleMetadata(
                urlIdentifier = "/home_living/bath/bath-decor",
                title = "Bath Decor",
                publishedDate = "2025-01-16",
                category = "home_living",
                h1 = "Bath Decor Ideas",
                h2 = "Top Picks",
                metaTitle = "Bath Decor | Faire",
                metaDescription = "Discover bath decor from top brands.",
            ),
        )
    }

    @Test
    fun `parseArticleMetadata trims surrounding whitespace`() {
        val json = "  " + """{"urlIdentifier":"/a","title":"t","publishedDate":0,""" +
            """"category":"c","h1":"h1","h2":"h2","metaTitle":"mt","metaDescription":"md"}""" + "  "

        val result = ContentModuleParser.parseRawArticleMetadata(json)

        assertThat(result.urlIdentifier).isEqualTo("/a")
    }

    @Test
    fun `parseArticleMetadata throws when input is not a JSON object`() {
        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata("not json") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("must be a JSON object")

        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata("[\"a\"]") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("must be a JSON object")
    }

    @Test
    fun `parseArticleMetadata throws when JSON is malformed`() {
        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata("{not valid json}") }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("could not be parsed")
    }

    @Test
    fun `parseArticleMetadata throws when a required field is missing`() {
        val json = """
            {
              "urlIdentifier": "/a",
              "title": "t",
              "publishedDate": 0,
              "category": "c",
              "h1": "h1",
              "h2": "h2",
              "metaTitle": "mt"
            }
        """.trimIndent()

        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("missing required 'metaDescription' field")
    }

    @Test
    fun `parseArticleMetadata throws when publishedDate is not a number`() {
        val json = """
            {
              "urlIdentifier": "/a",
              "title": "t",
              "publishedDate": "2025-01-16",
              "category": "c",
              "h1": "h1",
              "h2": "h2",
              "metaTitle": "mt",
              "metaDescription": "md"
            }
        """.trimIndent()

        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("'publishedDate' must be a number")
    }

    @Test
    fun `parseArticleMetadata throws when a field is not a string`() {
        val json = """
            {
              "urlIdentifier": "/a",
              "title": 42,
              "publishedDate": 0,
              "category": "c",
              "h1": "h1",
              "h2": "h2",
              "metaTitle": "mt",
              "metaDescription": "md"
            }
        """.trimIndent()

        assertThatThrownBy { ContentModuleParser.parseRawArticleMetadata(json) }
            .isInstanceOf(ContentModuleParseException::class.java)
            .hasMessageContaining("'title' must be a string")
    }
}
