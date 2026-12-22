package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_STORE_ID = "preorder-signal-source-keywords-store"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSignalSourceKeywordsLoaderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testDataCreator: PreorderSyncSettingTestDataCreator

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = testDataCreator.createBrandLinkId(SHOPIFY_STORE_ID)
    }

    @Test
    fun `normalizes each selected source's keywords, including other, and leaves a source without keywords empty`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TITLE, keywords = listOf("Pre-Order", "Presale"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TAGS, keywords = listOf("Coming Soon"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.PREORDER_APP)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.OTHER, keywords = listOf("Made to order"))

        assertThat(loadCompactKeywords(settingId)).isEqualTo(
            mapOf(
                PreorderSignalSource.TITLE to PreorderKeywords.of(listOf("Pre-Order", "Presale")).compactKeywords,
                PreorderSignalSource.TAGS to PreorderKeywords.of(listOf("Coming Soon")).compactKeywords,
                PreorderSignalSource.PREORDER_APP to setOf(),
                PreorderSignalSource.OTHER to PreorderKeywords.of(listOf("Made to order")).compactKeywords,
            ),
        )
    }

    @Test
    fun `leaves out deleted signal sources and deleted keywords`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        val titleSourceId = testDataCreator.addSignalSource(
            settingId = settingId,
            source = PreorderSignalSource.TITLE,
            keywords = listOf("Pre-Order", "Presale"),
        )
        testDataCreator.softDeleteKeyword(titleSourceId, "Presale")
        val tagsSourceId = testDataCreator.addSignalSource(settingId, PreorderSignalSource.TAGS, keywords = listOf("Soon"))
        testDataCreator.softDeleteSignalSource(tagsSourceId)

        assertThat(loadCompactKeywords(settingId)).isEqualTo(
            mapOf(PreorderSignalSource.TITLE to PreorderKeywords.of(listOf("Pre-Order")).compactKeywords),
        )
    }

    @Test
    fun `is empty when the brand selected no signal sources`() {
        val settingId = testDataCreator.createSetting(brandLinkId)

        assertThat(loadCompactKeywords(settingId)).isEmpty()
    }

    private fun loadCompactKeywords(
        settingId: Id<DbBrandLinkPreorderSyncSetting>,
    ): Map<PreorderSignalSource, Set<String>> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSignalSourceKeywordsLoader.load(session, settingId)
                .mapValues { (_, keywords) -> keywords.compactKeywords }
        }
    }
}
