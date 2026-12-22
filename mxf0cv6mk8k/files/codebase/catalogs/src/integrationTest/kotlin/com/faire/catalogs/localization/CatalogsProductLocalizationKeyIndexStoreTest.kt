package com.faire.catalogs.localization

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.service.CatalogsProductLocalizationKeyIndexStore
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DynamoLocalizationIndexStores
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.LocalizationKeyIndexStore
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsProductLocalizationKeyIndexStoreTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var store: CatalogsProductLocalizationKeyIndexStore

    @Inject
    @field:DynamoLocalizationIndexStores
    private lateinit var indexStores: Map<TokenType, @JvmSuppressWildcards LocalizationKeyIndexStore<*>>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `the store is bound for products under the qualified index stores map`() {
        assertThat(indexStores[PRODUCT]).isInstanceOf(CatalogsProductLocalizationKeyIndexStore::class.java)
    }

    @Test
    fun `getAll returns the indexes putAll wrote and omits absent tokens`() {
        val storedToken = "p_stored_${UUID.randomUUID()}".toToken<PRODUCT>()
        val absentToken = "p_absent_${UUID.randomUUID()}".toToken<PRODUCT>()
        val entries = LocalizationKeyIndexEntries(
            stringIds = mapOf("PRODUCTS__NAME" to mapOf("" to UUID.randomUUID().toString())),
        )

        store.putAll(mapOf<Token<*>, ProductLocalizationKeyIndex>(storedToken to store.create(storedToken, entries)))
        val read = store.getAll(listOf(storedToken, absentToken))

        assertThat(read.keys).containsExactly(storedToken)
        assertThat(read.getValue(storedToken).rootToken).isEqualTo(storedToken)
        assertThat(read.getValue(storedToken).entries).isEqualTo(entries)
    }

    @Test
    fun `create reads entries as the product's index`() {
        val productToken = "p_${UUID.randomUUID()}".toToken<PRODUCT>()
        val nameStringId = UUID.randomUUID()
        val entries = LocalizationKeyIndexEntries(
            stringIds = mapOf(
                LocalizableField.PRODUCTS__NAME.name to mapOf(
                    ProductLocalizationKeyIndex.name.key to nameStringId.toString(),
                ),
            ),
        )

        val index = store.create(productToken, entries)

        assertThat(
            index.entries.stringId(rootEntityId = productToken.id, key = ProductLocalizationKeyIndex.name),
        ).isEqualTo(
            LocalizableStringId(
                rootEntityId = productToken.id,
                field = LocalizableField.PRODUCTS__NAME,
                stringId = nameStringId,
            ),
        )
    }

    @Test
    fun `getAll of no tokens is empty`() {
        assertThat(store.getAll(listOf())).isEmpty()
    }

    @Test
    fun `the store is disabled while the kill switch is engaged`() {
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)

        assertThat(store.isEnabled()).isFalse()
    }

    @Test
    fun `the store is enabled once the kill switch is released`() {
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        assertThat(store.isEnabled()).isTrue()
    }
}
