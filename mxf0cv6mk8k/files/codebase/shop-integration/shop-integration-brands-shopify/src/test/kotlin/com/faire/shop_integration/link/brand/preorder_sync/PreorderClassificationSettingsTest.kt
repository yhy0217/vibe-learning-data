package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val TITLE_PREORDER = mapOf(PreorderSignalSource.TITLE to setOf("preorder"))
private val SELLING_PLANS = mapOf(PreorderSignalSource.PREORDER_APP to setOf<String>())

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderClassificationSettingsTest {
    @Test
    fun `refreshes every product when a brand starts syncing preorders as preorders`() {
        assertThat(shouldRefresh(before = null, after = syncAsPreorder(TITLE_PREORDER)))
            .isTrue()
        assertThat(shouldRefresh(before = availableToShip(TITLE_PREORDER), after = syncAsPreorder(TITLE_PREORDER)))
            .isTrue()
    }

    @Test
    fun `refreshes every product when a preorder brand changes its signal sources or keywords`() {
        val withTags = TITLE_PREORDER + (PreorderSignalSource.TAGS to setOf("preorder"))

        assertThat(shouldRefresh(before = syncAsPreorder(TITLE_PREORDER), after = syncAsPreorder(withTags)))
            .isTrue()
        assertThat(
            shouldRefresh(
                before = syncAsPreorder(TITLE_PREORDER),
                after = syncAsPreorder(mapOf(PreorderSignalSource.TITLE to setOf("presale"))),
            ),
        ).isTrue()
    }

    @Test
    fun `does nothing when a preorder brand saves settings that classify the same way`() {
        assertThat(shouldRefresh(before = syncAsPreorder(TITLE_PREORDER), after = syncAsPreorder(TITLE_PREORDER)))
            .isFalse()
    }

    @Test
    fun `does nothing when a brand stops syncing preorders as preorders`() {
        assertThat(shouldRefresh(before = syncAsPreorder(TITLE_PREORDER), after = availableToShip(TITLE_PREORDER)))
            .isFalse()
    }

    @Test
    fun `does nothing for a brand that never synced preorders as preorders`() {
        assertThat(shouldRefresh(before = null, after = availableToShip(TITLE_PREORDER)))
            .isFalse()
        assertThat(shouldRefresh(before = availableToShip(mapOf()), after = availableToShip(TITLE_PREORDER)))
            .isFalse()
    }

    @Test
    fun `pulls selling plan groups when a preorder brand starts using selling plans`() {
        assertThat(shouldPull(before = null, after = syncAsPreorder(SELLING_PLANS)))
            .isTrue()
        assertThat(shouldPull(before = syncAsPreorder(TITLE_PREORDER), after = syncAsPreorder(SELLING_PLANS)))
            .isTrue()
        assertThat(shouldPull(before = availableToShip(SELLING_PLANS), after = syncAsPreorder(SELLING_PLANS)))
            .isTrue()
    }

    @Test
    fun `does not pull selling plan groups when selling plans were already used`() {
        val withTitle = SELLING_PLANS + TITLE_PREORDER

        assertThat(shouldPull(before = syncAsPreorder(SELLING_PLANS), after = syncAsPreorder(withTitle)))
            .isFalse()
        assertThat(shouldPull(before = syncAsPreorder(SELLING_PLANS), after = syncAsPreorder(SELLING_PLANS)))
            .isFalse()
    }

    @Test
    fun `does not pull selling plan groups when selling plans stop being used`() {
        assertThat(shouldPull(before = syncAsPreorder(SELLING_PLANS), after = syncAsPreorder(TITLE_PREORDER)))
            .isFalse()
        assertThat(shouldPull(before = syncAsPreorder(SELLING_PLANS), after = availableToShip(SELLING_PLANS)))
            .isFalse()
    }

    @Test
    fun `does not pull selling plan groups when selling plans are not used`() {
        assertThat(shouldPull(before = null, after = syncAsPreorder(TITLE_PREORDER)))
            .isFalse()
        assertThat(shouldPull(before = null, after = availableToShip(SELLING_PLANS)))
            .isFalse()
    }

    private fun shouldPull(
        before: PreorderClassificationSettings?,
        after: PreorderClassificationSettings?,
    ): Boolean {
        return PreorderClassificationSettings.shouldPullAllSellingPlanGroups(before = before, after = after)
    }

    private fun shouldRefresh(
        before: PreorderClassificationSettings?,
        after: PreorderClassificationSettings?,
    ): Boolean {
        return PreorderClassificationSettings.shouldRefreshPreorderClassifications(before = before, after = after)
    }

    private fun syncAsPreorder(keywords: Map<PreorderSignalSource, Set<String>>): PreorderClassificationSettings {
        return PreorderClassificationSettings(PreorderProductSyncMode.SYNC_AS_PREORDER, keywords)
    }

    private fun availableToShip(keywords: Map<PreorderSignalSource, Set<String>>): PreorderClassificationSettings {
        return PreorderClassificationSettings(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP, keywords)
    }
}
