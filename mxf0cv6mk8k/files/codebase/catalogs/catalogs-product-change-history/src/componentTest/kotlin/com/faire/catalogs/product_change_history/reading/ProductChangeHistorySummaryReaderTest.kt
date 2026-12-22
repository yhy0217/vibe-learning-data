package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.CatalogsDatabaseModule
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistorySummaryReader
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private object ProductChangeHistorySummaryReaderTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsDatabaseModule)
        install(ProductChangeHistoryPersistenceModule)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistorySummaryReaderTest {
    @MiskTestModule
    private val module = ProductChangeHistorySummaryReaderTestModule

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productChangeHistoryTestHelper: ProductChangeHistoryTestHelper

    @Inject
    private lateinit var productChangeHistorySummaryReader: ProductChangeHistorySummaryReader

    private val productToken: Token<PRODUCT> = Token.generate()

    @Test
    fun `returns empty response when product has no change history`() {
        val response = productChangeHistorySummaryReader.getProductChangeHistorySummary(
            productToken = productToken,
            maxVersionId = null,
            maxChangedAtTimestamp = null,
            pageSize = 20,
        )

        assertThat(response.changeVersions).isEmpty()
        assertThat(response.paginationData).isNull()
    }

    @Test
    fun `returns multiple versions ordered by timestamp descending`() {
        val baseTime = clock.currentDateTime()
        val olderTime = baseTime.minusHours(1)
        val oldestTime = baseTime.minusHours(2)

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, oldestTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-3", UNPUBLISHED, PUBLISHED, olderTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(3)
        assertThat(response.changeVersions[0].versionId).isEqualTo("version-2")
        assertThat(response.changeVersions[1].versionId).isEqualTo("version-3")
        assertThat(response.changeVersions[2].versionId).isEqualTo("version-1")
    }

    @Test
    fun `respects page size parameter`() {
        val baseTime = clock.currentDateTime()

        for (i in 1..5) {
            productChangeHistoryTestHelper.createChangeEntry(
                productToken = productToken,
                versionId = "version-$i",
                fieldName = "lifecycleState",
                beforeValue = DRAFT,
                afterValue = PUBLISHED,
                changedAt = baseTime.minusMinutes(i),
            )
        }

        val firstPage = getSummary(pageSize = 3)

        assertThat(firstPage.changeVersions).hasSize(3)
        assertThat(firstPage.paginationData).isNotNull()

        val secondPage = getSummary(
            pageSize = 3,
            maxVersionId = firstPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = firstPage.paginationData!!.maxChangedAtTimestamp,
        )

        assertThat(secondPage.changeVersions).hasSize(2)
    }

    @Test
    fun `pagination continues from previous page using maxVersionId and maxChangedAtTimestamp`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, baseTime.minusHours(1)),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-3", UNPUBLISHED, DRAFT, baseTime.minusHours(2)),
            ),
        )

        val firstPage = getSummary(pageSize = 1)
        assertThat(firstPage.changeVersions.single().versionId).isEqualTo("version-1")

        val secondPage = getSummary(
            pageSize = 1,
            maxVersionId = firstPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = firstPage.paginationData!!.maxChangedAtTimestamp,
        )
        assertThat(secondPage.changeVersions.single().versionId).isEqualTo("version-2")
    }

    @Test
    fun `handles multiple versions with same timestamp ordered by versionId descending`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-b", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-a", PUBLISHED, UNPUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-c", UNPUBLISHED, DRAFT, baseTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions.map { it.versionId }).containsExactly("version-c", "version-b", "version-a")
    }

    @Test
    fun `only returns entries for specified product`() {
        val otherProductToken = Token.generate<PRODUCT>()
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(otherProductToken, "version-2", DRAFT, PUBLISHED, baseTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().versionId).isEqualTo("version-1")
    }

    @Test
    fun `handles versions with overlapping timestamps correctly`() {
        val baseTime = clock.currentDateTime()
        val time1 = baseTime.minusHours(3)
        val time2 = baseTime.minusHours(2)
        val time3 = baseTime.minusHours(1)
        val time4 = baseTime

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, time1),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-1", 10L, 20L, time2),
                productChangeHistoryTestHelper.wholesalePriceChange(productToken, "version-1", 1000L, 1500L, time3),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-2", 20L, 30L, time1),
                productChangeHistoryTestHelper.wholesalePriceChange(productToken, "version-2", 1500L, 2000L, time3),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, time4),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(2)

        val version2 = response.changeVersions[0]
        assertThat(version2.versionId).isEqualTo("version-2")
        assertThat(version2.changedAt).isEqualTo(time4.millis)
        assertThat(version2.fieldChanges).hasSize(3)

        val version1 = response.changeVersions[1]
        assertThat(version1.versionId).isEqualTo("version-1")
        assertThat(version1.changedAt).isEqualTo(time3.millis)
        assertThat(version1.fieldChanges).hasSize(3)
    }

    @Test
    fun `paginates correctly when versions have overlapping timestamps`() {
        val baseTime = clock.currentDateTime()
        val time1 = baseTime.minusHours(3)
        val time2 = baseTime.minusHours(2)
        val time3 = baseTime.minusHours(1)
        val time4 = baseTime

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-a", DRAFT, PUBLISHED, time1),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-b", 10L, 20L, time3),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-c", 20L, 30L, time2),
                productChangeHistoryTestHelper.wholesalePriceChange(productToken, "version-c", 1500L, 2000L, time3),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-c", PUBLISHED, UNPUBLISHED, time4),
            ),
        )

        val firstPage = getSummary(pageSize = 1)
        with(firstPage.changeVersions.single()) {
            assertThat(versionId).isEqualTo("version-c")
            assertThat(changedAt).isEqualTo(time4.millis)
            assertThat(fieldChanges).hasSize(3)
        }

        val secondPage = getSummary(
            pageSize = 1,
            maxVersionId = firstPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = firstPage.paginationData!!.maxChangedAtTimestamp,
        )
        with(secondPage.changeVersions.single()) {
            assertThat(versionId).isEqualTo("version-b")
            assertThat(changedAt).isEqualTo(time3.millis)
            assertThat(fieldChanges).hasSize(1)
        }

        val thirdPage = getSummary(
            pageSize = 1,
            maxVersionId = secondPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = secondPage.paginationData!!.maxChangedAtTimestamp,
        )
        with(thirdPage.changeVersions.single()) {
            assertThat(versionId).isEqualTo("version-a")
            assertThat(changedAt).isEqualTo(time1.millis)
            assertThat(fieldChanges).hasSize(1)
        }
    }

    @Test
    fun `handles pagination correctly when versions with same max timestamp are split across pages`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-a", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-b", 10L, 20L, baseTime),
                productChangeHistoryTestHelper.wholesalePriceChange(productToken, "version-c", 1000L, 1500L, baseTime),
            ),
        )

        val firstPage = getSummary(pageSize = 2)

        assertThat(firstPage.changeVersions).hasSize(2)
        assertThat(firstPage.changeVersions.map { it.versionId }).containsExactly("version-c", "version-b")

        val secondPage = getSummary(
            pageSize = 2,
            maxVersionId = firstPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = firstPage.paginationData!!.maxChangedAtTimestamp,
        )

        assertThat(secondPage.changeVersions).hasSize(1)
        assertThat(secondPage.changeVersions.single().versionId).isEqualTo("version-a")
        assertThat(secondPage.changeVersions.map { it.versionId }).doesNotContain("version-b")
    }

    @Test
    fun `returns empty results when cursor points beyond all data`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, baseTime.minusHours(1)),
            ),
        )

        val firstPage = getSummary(pageSize = 2)
        assertThat(firstPage.changeVersions).hasSize(2)

        val nextPage = getSummary(
            pageSize = 2,
            maxVersionId = firstPage.paginationData!!.maxVersionId,
            maxChangedAtTimestamp = firstPage.paginationData!!.maxChangedAtTimestamp,
        )

        assertThat(nextPage.changeVersions).isEmpty()
        assertThat(nextPage.paginationData).isNull()
    }

    @Test
    fun `filters out field types not in exposed set in summary`() {
        settingsMutator.writeSingleValue(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES, setOf(WHOLESALE_PRICE, LIFECYCLE_STATE))
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-1", 50L, 75L, baseTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().fieldChanges.map { it.fieldType }).containsExactly(LIFECYCLE_STATE)
    }

    @Test
    fun `when all changes are on disabled field types, change versions are empty`() {
        settingsMutator.writeSingleValue(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES, setOf(WHOLESALE_PRICE, RETAIL_PRICE))
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).isEmpty()
    }

    @Test
    fun `filters out change versions older than TTL setting`() {
        val baseTime = clock.currentDateTime()
        val recentTime = baseTime.minusDays(30)
        val tooOldTime = baseTime.minusDays(120)

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-recent", DRAFT, PUBLISHED, recentTime),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-old", PUBLISHED, UNPUBLISHED, tooOldTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().versionId).isEqualTo("version-recent")
    }

    @Test
    fun `includes all versions when TTL is large enough`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime.minusDays(30)),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, baseTime.minusDays(60)),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-3", UNPUBLISHED, DRAFT, baseTime.minusDays(80)),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(3)
    }

    @Test
    fun `includes all field types when all are exposed in summary`() {
        settingsMutator.writeSingleValue(
            setting = EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES,
            value = setOf(WHOLESALE_PRICE, RETAIL_PRICE, LIFECYCLE_STATE, ON_HAND_INVENTORY),
        )
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-1", 50L, 75L, baseTime),
            ),
        )

        val response = getSummary()

        assertThat(response.changeVersions).hasSize(1)
        assertThat(response.changeVersions.single().fieldChanges.map { it.fieldType }).containsExactlyInAnyOrder(
            LIFECYCLE_STATE,
            ON_HAND_INVENTORY,
        )
    }

    private fun getSummary(
        pageSize: Int = 20,
        maxVersionId: String? = null,
        maxChangedAtTimestamp: Long? = null,
    ) = productChangeHistorySummaryReader.getProductChangeHistorySummary(
        productToken = productToken,
        maxVersionId = maxVersionId,
        maxChangedAtTimestamp = maxChangedAtTimestamp,
        pageSize = pageSize,
    )
}
