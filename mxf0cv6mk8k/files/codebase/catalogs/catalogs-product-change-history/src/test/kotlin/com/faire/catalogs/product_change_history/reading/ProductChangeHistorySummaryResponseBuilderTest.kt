package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistoryActorBuilder
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistorySummaryResponseBuilder
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistorySummaryVersionsFetcher
import com.faire.catalogs.product_change_history.service.reading.ProductFieldChangeFilter
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val BASE_TIME = DateTime(2024, 1, 1, 0, 0)

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistorySummaryResponseBuilderTest {
    private val actorBuilder = ProductChangeHistoryActorBuilder(mockk<Transactor>(), mockk<StringTranslator>())
    private val responseBuilder = ProductChangeHistorySummaryResponseBuilder(actorBuilder, ProductFieldChangeFilter())

    @Test
    fun `returns empty response when there are no version summaries`() {
        val response = responseBuilder.build(sortedVersionSummaries = listOf(), changeEntries = listOf())

        assertThat(response.changeVersions).isEmpty()
        assertThat(response.paginationData).isNull()
    }

    @Test
    fun `groups multiple entries by version correctly`() {
        val entries = listOf(
            entry(versionId = "version-1", fieldType = LIFECYCLE_STATE),
            entry(versionId = "version-1", fieldType = ON_HAND_INVENTORY),
            entry(versionId = "version-1", fieldType = WHOLESALE_PRICE),
        )

        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = entries,
        )

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().fieldChanges).hasSize(3)
    }

    @Test
    fun `drops version summaries with no matching change entries`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1"), versionSummary("version-2")),
            changeEntries = listOf(entry(versionId = "version-1", fieldType = LIFECYCLE_STATE)),
        )

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().versionId).isEqualTo("version-1")
    }

    @Test
    fun `preserves the order of the given version summaries`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-b"), versionSummary("version-a")),
            changeEntries = listOf(
                entry(versionId = "version-a", fieldType = LIFECYCLE_STATE),
                entry(versionId = "version-b", fieldType = LIFECYCLE_STATE),
            ),
        )

        assertThat(response.changeVersions.map { it.versionId }).containsExactly("version-b", "version-a")
    }

    @Test
    fun `sorts field changes within a version by field type priority`() {
        val entries = listOf(
            entry(versionId = "version-1", fieldType = ON_HAND_INVENTORY),
            entry(versionId = "version-1", fieldType = WHOLESALE_PRICE),
            entry(versionId = "version-1", fieldType = LIFECYCLE_STATE),
        )

        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = entries,
        )

        assertThat(response.changeVersions.single().fieldChanges.map { it.fieldType }).containsExactly(
            LIFECYCLE_STATE,
            WHOLESALE_PRICE,
            ON_HAND_INVENTORY,
        )
    }

    @Test
    fun `filters out option lifecycle state changes on default product options`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = listOf(
                entry(
                    versionId = "version-1",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productOptionName = null,
                ),
            ),
        )

        assertThat(response.changeVersions).isEmpty()
    }

    @Test
    fun `includes option lifecycle state changes on named product options`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = listOf(
                entry(
                    versionId = "version-1",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productOptionName = "Size: Large",
                ),
            ),
        )

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().fieldChanges.single().fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
    }

    @Test
    fun `populates actor field from the first entry in the version`() {
        val apiPartnerToken = Token.generate<API_PARTNER>()

        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = listOf(
                entry(versionId = "version-1", fieldType = LIFECYCLE_STATE, changeApiPartnerToken = apiPartnerToken),
            ),
        )

        val actor = response.changeVersions.single().actor
        assertThat(actor).isNotNull()
        assertThat(actor!!.apiPartnerReference!!.token).isEqualTo(apiPartnerToken.id)
    }

    @Test
    fun `builds pagination data from the last change version`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1", BASE_TIME), versionSummary("version-2", BASE_TIME.minusHours(1))),
            changeEntries = listOf(
                entry(versionId = "version-1", fieldType = LIFECYCLE_STATE),
                entry(versionId = "version-2", fieldType = LIFECYCLE_STATE),
            ),
        )

        assertThat(response.paginationData).isNotNull()
        assertThat(response.paginationData!!.maxVersionId).isEqualTo("version-2")
        assertThat(response.paginationData!!.maxChangedAtTimestamp).isEqualTo(BASE_TIME.minusHours(1).millis)
    }

    @Test
    fun `returns null pagination data when no version summaries have matching entries`() {
        val response = responseBuilder.build(
            sortedVersionSummaries = listOf(versionSummary("version-1")),
            changeEntries = listOf(),
        )

        assertThat(response.changeVersions).isEmpty()
        assertThat(response.paginationData).isNull()
    }

    private fun versionSummary(
        versionId: String,
        maxChangedAt: DateTime = BASE_TIME,
    ): ProductChangeHistorySummaryVersionsFetcher.VersionSummary =
        ProductChangeHistorySummaryVersionsFetcher.VersionSummary(versionId = versionId, maxChangedAt = maxChangedAt)

    private fun entry(
        versionId: String,
        fieldType: ProductFieldChange.FieldType,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
        changeApiPartnerToken: Token<API_PARTNER>? = null,
    ): ProductChangeHistoryEntryData = ProductChangeHistoryEntryData(
        versionId = versionId,
        fieldName = fieldType.name,
        fieldType = fieldType,
        entityIdentifier = "entity-123",
        beforeValue = "old",
        afterValue = "new",
        changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
        productOptionToken = productOptionToken,
        productOptionName = productOptionName,
        changeSource = null,
        changeUserToken = null,
        changeApiPartnerToken = changeApiPartnerToken,
        changedAt = BASE_TIME,
        inventoryLocation = null,
    )
}
