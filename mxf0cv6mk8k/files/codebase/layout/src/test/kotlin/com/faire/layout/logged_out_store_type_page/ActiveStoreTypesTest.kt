package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out_store_type_page.ActiveStoreTypes.fromRecords
import com.faire.localization.LocaleKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class ActiveStoreTypesTest {
    @Test
    fun `sorts by slug and uses the locale translation`() {
        val recordsBySlug = mapOf(
            "gift-shop" to record("Gift shop", mapOf(LocaleKey.FRENCH.toLocaleId() to "Boutique cadeaux")),
            "coffee-shop" to record("Coffee shop", mapOf(LocaleKey.FRENCH.toLocaleId() to "Café")),
        )

        assertThat(fromRecords(recordsBySlug, LocaleKey.FRENCH)).containsExactly(
            ActiveStoreType(slug = "coffee-shop", displayName = "Café"),
            ActiveStoreType(slug = "gift-shop", displayName = "Boutique cadeaux"),
        )
    }

    @Test
    fun `falls back to the canonical name when no translation exists`() {
        val recordsBySlug = mapOf(
            "bakery" to record("Bakery"),
        )

        assertThat(fromRecords(recordsBySlug, LocaleKey.FRENCH)).containsExactly(
            ActiveStoreType(slug = "bakery", displayName = "Bakery"),
        )
    }

    @Test
    fun `falls back to the broadened locale before the canonical name`() {
        val recordsBySlug = mapOf(
            "bakery" to record("Bakery", mapOf(LocaleKey.ENGLISH.toLocaleId() to "International Bakery")),
        )

        assertThat(fromRecords(recordsBySlug, LocaleKey.ENGLISH_GB)).containsExactly(
            ActiveStoreType(slug = "bakery", displayName = "International Bakery"),
        )
    }

    private fun record(
        canonicalName: String,
        translationsByLocaleId: Map<String, String> = mapOf(),
    ): LocalizedStoreTypeRecord {
        return LocalizedStoreTypeRecord(
            canonicalGoogleStoreType = canonicalName,
            translationsByLocaleId = translationsByLocaleId,
        )
    }
}
