package com.faire.catalogs.product_change_history.recording

import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryReferenceFetcher
import com.faire.catalogs.product_change_history.service.recording.RawProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.RealProductChangeHistoryEntryEnricher
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistoryEntryEnricherTest {
    private lateinit var enricher: RealProductChangeHistoryEntryEnricher
    private lateinit var gson: Gson
    private lateinit var referenceFetcher: ProductChangeHistoryReferenceFetcher

    private val productToken = Token.generate<TokenType.PRODUCT>()
    private val userToken = Token.generate<TokenType.USER>()

    @BeforeEach
    fun setUp() {
        gson = Gson()
        referenceFetcher = mockk()
        enricher = RealProductChangeHistoryEntryEnricher(gson, referenceFetcher)
    }

    @Test
    fun `enriches entry with all fields populated`() {
        val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<TokenType.INVENTORY_LOCATION>()
        every { referenceFetcher.getProductOptionName(productOptionToken) } returns "Size: Large"

        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = productOptionToken,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = "Old Name",
            newValue = "New Name",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            changeSource = ProductCreationSource(
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                createdByUserToken = userToken.id,
            ),
            mdcOp = "test-op-id",
            mdcRop = "test-rop-id",
            inventoryLocationToken = inventoryLocationToken,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.productToken).isEqualTo(productToken)
        assertThat(enriched.versionId).isEqualTo("test-rop-id")
        assertThat(enriched.changedAt.millis).isEqualTo(1000L)
        assertThat(enriched.entityTableName).isEqualTo("products")
        assertThat(enriched.entityIdentifier).isEqualTo("123")
        assertThat(enriched.changeOperation).isEqualTo(ProductFieldChange.ChangeOperation.MODIFIED)
        assertThat(enriched.changeSource).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
        assertThat(enriched.changeUserToken).isEqualTo(userToken)
        assertThat(enriched.changeApiPartnerToken).isNull()
        assertThat(enriched.productOptionToken).isEqualTo(productOptionToken)
        assertThat(enriched.productOptionName).isEqualTo("Size: Large")
        assertThat(enriched.fieldName).isEqualTo("name")
        assertThat(enriched.beforeValue).isEqualTo("\"Old Name\"")
        assertThat(enriched.afterValue).isEqualTo("\"New Name\"")
        assertThat(enriched.mdcOp).isEqualTo("test-op-id")
        assertThat(enriched.mdcRop).isEqualTo("test-rop-id")
        assertThat(enriched.inventoryLocationToken).isEqualTo(inventoryLocationToken)
    }

    @Test
    fun `version ID uses mdcRop when present`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = null,
            mdcOp = "different-op-id",
            mdcRop = "rop-id-should-be-used",
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.versionId).isEqualTo("rop-id-should-be-used")
    }

    @Test
    fun `version ID falls back to mdcOp when mdcRop is null`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = null,
            mdcOp = "op-id-fallback",
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.versionId).isEqualTo("op-id-fallback")
    }

    @Test
    fun `version ID is generated when both mdcRop and mdcOp are null`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = null,
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.versionId).isNotBlank()
        assertThat(enriched.versionId).hasSize(10) // VERSION_ID_LENGTH constant
    }

    @Test
    fun `extracts change user token from change source`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = ProductCreationSource(
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                createdByUserToken = userToken.id,
            ),
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.changeUserToken).isEqualTo(userToken)
        assertThat(enriched.changeApiPartnerToken).isNull()
    }

    @Test
    fun `extracts change API partner token from change source`() {
        val apiPartnerToken = Token.generate<TokenType.API_PARTNER>()

        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = ProductCreationSource(
                createdWith = Product.CreatedWith.EXTERNAL_API,
                createdWithApiPartnerToken = apiPartnerToken.id,
            ),
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.changeUserToken).isNull()
        assertThat(enriched.changeApiPartnerToken).isEqualTo(apiPartnerToken)
    }

    @Test
    fun `handles null change source gracefully`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = null,
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.changeSource).isNull()
        assertThat(enriched.changeUserToken).isNull()
        assertThat(enriched.changeApiPartnerToken).isNull()
    }

    @Test
    fun `serializes values to JSON strings`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "metadata",
            fieldType = LIFECYCLE_STATE,
            oldValue = mapOf("old" to "data"),
            newValue = mapOf("key1" to "value1", "key2" to 123),
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            changeSource = null,
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.beforeValue).isEqualTo("{\"old\":\"data\"}")
        assertThat(enriched.afterValue).isEqualTo("{\"key1\":\"value1\",\"key2\":123}")
    }

    @Test
    fun `includes product option data when the entry has a product option token`() {
        val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        every { referenceFetcher.getProductOptionName(productOptionToken) } returns "Color: Red"

        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "product_options",
            entityId = Id.of(456L),
            productToken = productToken,
            productOptionToken = productOptionToken,
            fieldName = "inventory",
            fieldType = LIFECYCLE_STATE,
            oldValue = 10,
            newValue = 5,
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            changeSource = null,
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.productOptionToken).isEqualTo(productOptionToken)
        assertThat(enriched.productOptionName).isEqualTo("Color: Red")
    }

    @Test
    fun `product option data is null when the entry has no product option token`() {
        val raw = RawProductChangeHistoryEntry(
            token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
            entityTableName = "products",
            entityId = Id.of(123L),
            productToken = productToken,
            productOptionToken = null,
            fieldName = "name",
            fieldType = LIFECYCLE_STATE,
            oldValue = null,
            newValue = "value",
            changedAt = 1000L,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            changeSource = null,
            mdcOp = null,
            mdcRop = null,
            inventoryLocationToken = null,
        )

        val enriched = enricher.enrichRawEntry(raw)

        assertThat(enriched.productOptionToken).isNull()
        assertThat(enriched.productOptionName).isNull()
    }
}
