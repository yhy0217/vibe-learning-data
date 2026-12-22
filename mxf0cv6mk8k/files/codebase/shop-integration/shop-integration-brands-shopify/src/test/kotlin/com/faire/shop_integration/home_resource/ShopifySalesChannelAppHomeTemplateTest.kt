package com.faire.shop_integration.home_resource

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.github.mustachejava.DefaultMustacheFactory
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.StringWriter

private val GLOBAL_DECLARATION = Regex("""^\s*var (\w+) = (.*);$""", RegexOption.MULTILINE)
private val POLYFILL_SCRIPT_TAG = Regex("""<script id="app-bridge-polyfill">""")

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifySalesChannelAppHomeTemplateTest {
    @Test
    fun `normal request includes app bridge and does not install the impersonation polyfill`() {
        val html = renderTemplate(normalTemplateModel())

        assertThat(html).contains(
            """<meta name="shopify-api-key" content="test-public-key" />""",
            """<script src="https://cdn.shopify.com/shopifycloud/app-bridge.js"></script>""",
        )
        assertThat(renderedGlobals(html)).containsExactlyEntriesOf(normalGlobals())
        assertThat(hasPolyfillScript(html)).isFalse()
    }

    @Test
    fun `impersonation request omits app bridge, adds impersonation globals, and installs the polyfill`() {
        val html = renderTemplate(impersonationTemplateModel())

        assertThat(html).doesNotContain("shopify-api-key")
        assertThat(html).doesNotContain("cdn.shopify.com/shopifycloud/app-bridge.js")
        assertThat(renderedGlobals(html)).containsExactlyEntriesOf(impersonationGlobals())
        assertThat(hasPolyfillScript(html)).isTrue()
    }

    @Test
    fun `impersonation polyfill styles ui-nav-menu from an html template and tracks the active item`() {
        val html = renderTemplate(impersonationTemplateModel())

        assertThat(html).contains(
            """defineElement("ui-nav-menu", UiNavMenuElement);""",
            """<template id="ui-nav-menu-template">""",
            "::slotted(a) {",
            "::slotted(a:hover) {",
            "<style data-active-item>",
            "var(--p-color-bg-surface, #ffffff)",
            """document.getElementById("ui-nav-menu-template").content.cloneNode(true)""",
            "this._activeSheet.cssRules[0].selectorText = `::slotted(",
            """["pushState", "replaceState"]""",
            """window.addEventListener("popstate", this._onLocationChange);""",
            """root.querySelector("slot").addEventListener("slotchange", this._onLocationChange);""",
        )
        assertThat(html).doesNotContain("""defineElement("ui-nav-menu", class extends SlottedElement {});""")
    }

    @Test
    fun `impersonation polyfill renders ui-save-bar as a host bar outside the app dom and forwards clicks to the app buttons`() {
        val html = renderTemplate(impersonationTemplateModel())

        assertThat(html).contains(
            """<template id="ui-save-bar-template">""",
            """<span class="message">Unsaved changes</span>""",
            "position: fixed;",
            "var(--p-color-bg-inverse, #1a1a1a)",
            """document.getElementById("ui-save-bar-template").content.cloneNode(true)""",
            "document.body.append(this._host);",
            """this.style.display = "none";""",
            """saveBar.querySelectorAll("button")""",
            """mirror.addEventListener("click", () => source.click());""",
            "mirror.disabled = source.disabled;",
            """["title", "aria-label"].forEach((name) => {""",
            """toggleAttribute("data-primary", source.getAttribute("variant") === "primary")""",
            "new MutationObserver(() => this._syncButtons());",
            "attributes: true,",
            "characterData: true,",
            "childList: true,",
            "subtree: true,",
            "this._observer.disconnect();",
            "this._host.remove();",
            "disconnectedCallback() {",
        )
    }

    @Test
    fun `impersonation polyfill contains no mustache delimiters that would be parsed as tags`() {
        val polyfill = javaClass.getResource("/templates/partials/app-bridge-polyfill.html")!!.readText()

        assertThat(polyfill).doesNotContain("{{")
    }

    private fun renderTemplate(model: Map<String, Any?>): String {
        val factory = DefaultMustacheFactory("templates")
        val mustache = factory.compile("shopify-sales-channel.html")
        val writer = StringWriter()
        mustache.execute(writer, model).flush()
        return writer.toString()
    }

    private fun renderedGlobals(html: String): Map<String, String> =
        GLOBAL_DECLARATION.findAll(html).associate { it.groupValues[1] to it.groupValues[2] }

    private fun hasPolyfillScript(html: String): Boolean =
        POLYFILL_SCRIPT_TAG.containsMatchIn(html)

    private fun normalTemplateModel(): Map<String, Any?> = mapOf(
        "cdnUrl" to "https://cdn.example.com/",
        "jsVersion" to "test-version",
        "envName" to "test",
        "appPublicKey" to "test-public-key",
        "settingsValues" to "{}",
        "settingsMemento" to "test-memento",
        "localeKey" to """{"language":"en","country":"US"}""",
        "appInstallationStatus" to "SHOPIFY_LINKED",
        "shopifyStoreId" to "test-store",
        "impersonation" to false,
    )

    private fun impersonationTemplateModel(): Map<String, Any?> = mapOf(
        "cdnUrl" to "https://cdn.example.com/",
        "jsVersion" to "test-version",
        "envName" to "test",
        "appPublicKey" to "test-public-key",
        "settingsValues" to "{}",
        "settingsMemento" to "test-memento",
        "localeKey" to """{"language":"en","country":"US"}""",
        "appInstallationStatus" to "SHOPIFY_LINKED",
        "shopifyStoreId" to "impersonated-store",
        "impersonation" to true,
        "impersonationWriteMode" to "READ_ONLY",
        "impersonationToken" to "bootstrap-token-123",
    )

    private fun normalGlobals(): Map<String, String> = linkedMapOf(
        "faire" to "globalThis.faire || {}",
        "envName" to "\"test\"",
        "appPublicKey" to "\"test-public-key\"",
        "settingsValues" to "{}",
        "settingsMemento" to "\"test-memento\"",
        "localeKey" to """{"language":"en","country":"US"}""",
        "appInstallationStatus" to "\"SHOPIFY_LINKED\"",
        "shopifyStoreId" to "\"test-store\"",
    )

    private fun impersonationGlobals(): Map<String, String> = normalGlobals() + linkedMapOf(
        "shopifyStoreId" to "\"impersonated-store\"",
        "impersonation" to "true",
        "impersonationWriteMode" to "\"READ_ONLY\"",
        "impersonationToken" to "\"bootstrap-token-123\"",
    )
}
