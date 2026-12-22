package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncSettingsPersistorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testDataCreator: PreorderSyncSettingTestDataCreator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var persistor: PreorderSyncSettingsPersistor

    @Inject
    private lateinit var reader: PreorderSyncSettingsReader

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = testDataCreator.createBrandLinkId(shopifyStoreId = "preorder-sync-persistor-shop")
    }

    @Test
    fun `first save creates the settings row with every field and inserts sources and keywords`() {
        val newPreorderSyncSettings = preorderSettings(
            signalSource(PreorderSignalSourceProto.Source.TITLE, "preorder"),
            signalSource(PreorderSignalSourceProto.Source.TAGS, "pre-order", "soon"),
            signalSource(PreorderSignalSourceProto.Source.OTHER),
        )

        save(newPreorderSyncSettings)

        assertThat(read()).isEqualTo(newPreorderSyncSettings)
        assertThat(signalSourceRows().map { row -> row.source to row.deleted }).containsExactly(
            PreorderSignalSource.TITLE to false,
            PreorderSignalSource.TAGS to false,
            PreorderSignalSource.OTHER to false,
        )
        assertThat(keywordRows().map { row -> row.keyword to row.deleted }).containsExactly(
            "preorder" to false,
            "pre-order" to false,
            "soon" to false,
        )
    }

    @Test
    fun `saving the same settings twice keeps every row`() {
        val newPreorderSyncSettings = preorderSettings(
            signalSource(PreorderSignalSourceProto.Source.TITLE, "preorder"),
            signalSource(PreorderSignalSourceProto.Source.TAGS, "pre-order"),
        )
        save(newPreorderSyncSettings)
        val settingIdAfterFirstSave = settingId()
        val signalSourceRowsAfterFirstSave = signalSourceRows()
        val keywordRowsAfterFirstSave = keywordRows()

        save(newPreorderSyncSettings)

        assertThat(settingId()).isEqualTo(settingIdAfterFirstSave)
        assertThat(signalSourceRows()).isEqualTo(signalSourceRowsAfterFirstSave)
        assertThat(keywordRows()).isEqualTo(keywordRowsAfterFirstSave)
    }

    @Test
    fun `second save updates the scalar fields on the same settings row`() {
        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TITLE, "preorder")))
        val settingIdAfterFirstSave = settingId()
        val changedPreorderSyncSettings = PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            preorderSignalSources = listOf(signalSource(PreorderSignalSourceProto.Source.TITLE, "preorder")),
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
            orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
        )

        save(changedPreorderSyncSettings)

        assertThat(settingId()).isEqualTo(settingIdAfterFirstSave)
        assertThat(read()).isEqualTo(changedPreorderSyncSettings)
    }

    @Test
    fun `saves and then changes the answer for selling-plan-only matches on the same settings row`() {
        val reviewSettings = preorderSettings(signalSource(PreorderSignalSourceProto.Source.PREORDER_APP))
            .copy(sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW)
        save(reviewSettings)
        val settingIdAfterFirstSave = settingId()
        assertThat(read()).isEqualTo(reviewSettings)

        val alwaysPreorderSettings = reviewSettings.copy(
            sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.CONVERT_TO_PREORDER,
        )
        save(alwaysPreorderSettings)

        assertThat(settingId()).isEqualTo(settingIdAfterFirstSave)
        assertThat(read()).isEqualTo(alwaysPreorderSettings)
    }

    @Test
    fun `second save soft deletes a dropped keyword and inserts an added one`() {
        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TAGS, "dropped", "kept")))
        val keywordRowsAfterFirstSave = keywordRows().associateBy { row -> row.keyword }

        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TAGS, "kept", "added")))

        val keywordRowsByKeyword = keywordRows().associateBy { row -> row.keyword }
        assertThat(keywordRowsByKeyword.getValue("dropped"))
            .isEqualTo(keywordRowsAfterFirstSave.getValue("dropped").copy(deleted = true))
        assertThat(keywordRowsByKeyword.getValue("kept")).isEqualTo(keywordRowsAfterFirstSave.getValue("kept"))
        assertThat(keywordRowsByKeyword.getValue("added").deleted).isFalse()
        assertThat(read()?.preorderSignalSources).containsExactly(
            signalSource(PreorderSignalSourceProto.Source.TAGS, "kept", "added"),
        )
    }

    @Test
    fun `second save soft deletes a dropped source and its keywords`() {
        save(
            preorderSettings(
                signalSource(PreorderSignalSourceProto.Source.TITLE, "title keyword"),
                signalSource(PreorderSignalSourceProto.Source.TAGS, "tags keyword"),
            ),
        )
        val signalSourceRowsAfterFirstSave = signalSourceRows()
        val keywordRowsAfterFirstSave = keywordRows()

        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TAGS, "tags keyword")))

        assertThat(signalSourceRows()).containsExactly(
            signalSourceRowsAfterFirstSave[0].copy(deleted = true),
            signalSourceRowsAfterFirstSave[1],
        )
        assertThat(keywordRows()).containsExactly(
            keywordRowsAfterFirstSave[0].copy(deleted = true),
            keywordRowsAfterFirstSave[1],
        )
    }

    @Test
    fun `selecting a dropped source and keyword again restores their rows`() {
        val originalPreorderSyncSettings = preorderSettings(
            signalSource(PreorderSignalSourceProto.Source.TITLE, "title keyword"),
            signalSource(PreorderSignalSourceProto.Source.TAGS, "dropped", "kept"),
        )
        save(originalPreorderSyncSettings)
        val signalSourceRowsAfterFirstSave = signalSourceRows()
        val keywordRowsAfterFirstSave = keywordRows()
        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TAGS, "kept")))

        save(originalPreorderSyncSettings)

        assertThat(signalSourceRows()).isEqualTo(signalSourceRowsAfterFirstSave)
        assertThat(keywordRows()).isEqualTo(keywordRowsAfterFirstSave)
        assertThat(read()).isEqualTo(originalPreorderSyncSettings)
    }

    @Test
    fun `switching to sync as available to ship clears the date fields on the same row`() {
        save(preorderSettings(signalSource(PreorderSignalSourceProto.Source.TITLE, "preorder")))
        val settingIdAfterFirstSave = settingId()
        val availableToShipSettings = PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
            preorderSignalSources = listOf(signalSource(PreorderSignalSourceProto.Source.TAGS, "soon")),
        )

        save(availableToShipSettings)

        assertThat(settingId()).isEqualTo(settingIdAfterFirstSave)
        assertThat(read()).isEqualTo(availableToShipSettings)
        assertThat(signalSourceRows().map { row -> row.source to row.deleted }).containsExactly(
            PreorderSignalSource.TITLE to true,
            PreorderSignalSource.TAGS to false,
        )
    }

    @Test
    fun `trims keywords and feedback and stores a blank feedback as null`() {
        save(
            preorderSettings(
                signalSource(PreorderSignalSourceProto.Source.TAGS, "  preorder  "),
                unsupportedPreorderSourceFeedback = "  We use a spreadsheet  ",
            ),
        )

        assertThat(read()?.unsupportedPreorderSourceFeedback).isEqualTo("We use a spreadsheet")
        assertThat(keywordRows().map { row -> row.keyword }).containsExactly("preorder")

        save(
            preorderSettings(
                signalSource(PreorderSignalSourceProto.Source.TAGS, "preorder"),
                unsupportedPreorderSourceFeedback = "   ",
            ),
        )

        assertThat(read()?.unsupportedPreorderSourceFeedback).isNull()
        assertThat(keywordRows().map { row -> row.keyword to row.deleted }).containsExactly("preorder" to false)
    }

    private fun preorderSettings(
        vararg preorderSignalSources: PreorderSignalSourceProto,
        unsupportedPreorderSourceFeedback: String? = null,
    ): PreorderSyncSettings {
        return PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            preorderSignalSources = preorderSignalSources.toList(),
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            defaultShipWindowEndDaysAfterStart = 14,
            orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 7,
            unsupportedPreorderSourceFeedback = unsupportedPreorderSourceFeedback,
        )
    }

    private fun signalSource(
        source: PreorderSignalSourceProto.Source,
        vararg preorderKeywords: String,
    ): PreorderSignalSourceProto {
        return PreorderSignalSourceProto(source = source, preorderKeywords = preorderKeywords.toList())
    }

    private fun save(newPreorderSyncSettings: PreorderSyncSettings) {
        transactor.callPrimary { session ->
            persistor.save(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                newPreorderSyncSettings = newPreorderSyncSettings,
            )
        }
    }

    private fun read(): PreorderSyncSettings? {
        return transactor.callPrimaryReadOnly { session -> reader.read(session, session.load(brandLinkId)) }
    }

    private fun settingId(): Id<DbBrandLinkPreorderSyncSetting> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, brandLinkId)!!.id
        }
    }

    private fun signalSourceRows(): List<SignalSourceRow> {
        val settingId = settingId()
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkPreorderSignalSourceQueries
                .findBySettingId(session, settingId, excludeDeleted = false)
                .map { dbSignalSource ->
                    SignalSourceRow(
                        id = dbSignalSource.id,
                        source = dbSignalSource.source,
                        deleted = dbSignalSource.deleted,
                    )
                }
        }
    }

    private fun keywordRows(): List<KeywordRow> {
        val signalSourceIds = signalSourceRows().map { row -> row.id }
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkPreorderKeywordQueries
                .findBySignalSourceIds(
                    session = session,
                    signalSourceIds = signalSourceIds,
                    excludeDeleted = false,
                )
                .map { dbKeyword ->
                    KeywordRow(
                        id = dbKeyword.id,
                        signalSourceId = dbKeyword.preorderSignalSource.id,
                        keyword = dbKeyword.keyword,
                        deleted = dbKeyword.deleted,
                    )
                }
        }
    }
}

private data class SignalSourceRow(
    val id: Id<DbBrandLinkPreorderSignalSource>,
    val source: PreorderSignalSource,
    val deleted: Boolean,
)

private data class KeywordRow(
    val id: Id<DbBrandLinkPreorderKeyword>,
    val signalSourceId: Id<DbBrandLinkPreorderSignalSource>,
    val keyword: String,
    val deleted: Boolean,
)
