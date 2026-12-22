package com.faire.layout.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.seo.BotCaptureResolver.getBotName
import com.faire.layout.seo.BotCaptureResolver.getPageType
import com.faire.layout.seo.BotCaptureResolver.resolveBotFolder
import com.faire.layout.seo.BotCaptureResolver.resolveHtmlFileName
import com.faire.seo.metrics.RobotMetaTagPageType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class BotCaptureResolverTest {
    @Test
    fun `getPageType classifies product urls`() {
        assertThat(getPageType("https://www.faire.com/product/p_abc123"))
            .isEqualTo(RobotMetaTagPageType.PRODUCT)
    }

    @Test
    fun `getPageType classifies brand urls`() {
        assertThat(getPageType("https://www.faire.com/brand/b_abc123"))
            .isEqualTo(RobotMetaTagPageType.BRAND)
    }

    @Test
    fun `getPageType classifies category urls`() {
        assertThat(getPageType("https://www.faire.com/category/candles"))
            .isEqualTo(RobotMetaTagPageType.CATEGORY)
    }

    @Test
    fun `getPageType classifies suppliers urls`() {
        assertThat(getPageType("https://www.faire.com/suppliers/home-decor"))
            .isEqualTo(RobotMetaTagPageType.SUPPLIERS)
    }

    @Test
    fun `getPageType classifies discover urls`() {
        assertThat(getPageType("https://www.faire.com/discover/candles"))
            .isEqualTo(RobotMetaTagPageType.DISCOVER)
    }

    @Test
    fun `getPageType classifies search urls`() {
        assertThat(getPageType("https://www.faire.com/search/candles"))
            .isEqualTo(RobotMetaTagPageType.SEARCH)
    }

    @Test
    fun `getPageType classifies hub urls`() {
        assertThat(getPageType("https://www.faire.com/hub/how-to-sell"))
            .isEqualTo(RobotMetaTagPageType.HUB)
    }

    @Test
    fun `getPageType classifies store-type urls`() {
        assertThat(getPageType("https://www.faire.com/store-type/boutique"))
            .isEqualTo(RobotMetaTagPageType.STORE_TYPE)
    }

    @Test
    fun `getPageType classifies direct urls as faire direct`() {
        assertThat(getPageType("https://www.faire.com/direct/some-brand"))
            .isEqualTo(RobotMetaTagPageType.FAIRE_DIRECT)
    }

    @Test
    fun `getPageType classifies blog urls`() {
        assertThat(getPageType("https://www.faire.com/blog/how-to-merchandise"))
            .isEqualTo(RobotMetaTagPageType.BLOG)
    }

    @Test
    fun `getPageType classifies the homepage as general`() {
        assertThat(getPageType("https://www.faire.com/"))
            .isEqualTo(RobotMetaTagPageType.GENERAL)
    }

    @Test
    fun `getPageType classifies the bare domain with no trailing slash as general`() {
        assertThat(getPageType("https://www.faire.com"))
            .isEqualTo(RobotMetaTagPageType.GENERAL)
    }

    @Test
    fun `getPageType ignores a locale prefix`() {
        assertThat(getPageType("https://www.faire.com/en-us/product/p_abc123"))
            .isEqualTo(RobotMetaTagPageType.PRODUCT)
    }

    @Test
    fun `getPageType is case-insensitive for the path segment`() {
        assertThat(getPageType("https://www.faire.com/PRODUCT/p_abc123"))
            .isEqualTo(RobotMetaTagPageType.PRODUCT)
    }

    @Test
    fun `getPageType ignores a mixed-case locale prefix`() {
        assertThat(getPageType("https://www.faire.com/EN-US/Brand/b_abc123"))
            .isEqualTo(RobotMetaTagPageType.BRAND)
    }

    @Test
    fun `getPageType ignores query parameters`() {
        assertThat(getPageType("https://www.faire.com/category/candles?page=2"))
            .isEqualTo(RobotMetaTagPageType.CATEGORY)
    }

    @Test
    fun `getPageType returns unknown for an unrecognized path`() {
        assertThat(getPageType("https://www.faire.com/foo/bar"))
            .isEqualTo(RobotMetaTagPageType.UNKNOWN)
    }

    @Test
    fun `getPageType returns unknown for an unparseable url`() {
        assertThat(getPageType("not a url"))
            .isEqualTo(RobotMetaTagPageType.UNKNOWN)
    }

    @Test
    fun `resolveHtmlFileName uses the matched crawler name for a known bot`() {
        val fileName = resolveHtmlFileName(
            uniqueId = 42,
            pageType = "discover",
            userAgent = "Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko); compatible; ClaudeBot/1.0; +claudebot@anthropic.com)",
        )

        assertThat(fileName).isEqualTo("42_discover_claudebot.html")
    }

    @Test
    fun `resolveHtmlFileName trims and lowercases both tokens`() {
        val fileName = resolveHtmlFileName(
            uniqueId = 7,
            pageType = "  Category  ",
            userAgent = "prefix GoogleBot suffix",
        )

        assertThat(fileName).isEqualTo("7_category_googlebot.html")
    }

    @Test
    fun `resolveHtmlFileName replaces unsafe characters for an unknown user agent`() {
        val fileName = resolveHtmlFileName(
            uniqueId = 99,
            pageType = "product",
            userAgent = "Custom Agent 1.0",
        )

        assertThat(fileName).isEqualTo("99_product_custom_agent_1_0.html")
    }

    @Test
    fun `getBotName returns the matched crawler name for a known bot`() {
        assertThat(getBotName("Mozilla/5.0 (compatible; ClaudeBot/1.0; +claudebot@anthropic.com)"))
            .isEqualToIgnoringCase("claudebot")
    }

    @Test
    fun `getBotName returns null for an unknown user agent`() {
        assertThat(getBotName("Custom Agent 1.0")).isNull()
    }

    @Test
    fun `resolveBotFolder returns the file-safe bot name for a known bot`() {
        assertThat(resolveBotFolder("prefix GoogleBot suffix")).isEqualTo("googlebot")
    }

    @Test
    fun `resolveBotFolder sanitizes a bot name that contains unsafe characters`() {
        assertThat(resolveBotFolder("Mozilla compatible net/bot crawler")).isEqualTo("net_bot")
    }

    @Test
    fun `resolveBotFolder falls back to the sanitized user agent when no bot matches`() {
        assertThat(resolveBotFolder("Custom Agent 1.0")).isEqualTo("custom_agent_1_0")
    }
}
