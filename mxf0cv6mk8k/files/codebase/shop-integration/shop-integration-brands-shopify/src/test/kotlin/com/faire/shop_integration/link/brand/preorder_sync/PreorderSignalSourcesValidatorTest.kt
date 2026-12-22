package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shop_integration.preorder_sync.PreorderSyncSettingLimits
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

private val PREORDER_SYNC_SETTING_LIMITS = PreorderSyncSettingLimits(
    maxPreorderKeywordsPerSignal = 100,
    maxPreorderKeywordLength = 100,
)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSignalSourcesValidatorTest {
    @Test
    fun `accepts a preorder app and tags with keywords`() {
        assertAccepted(
            preorderSignalSources = listOf(preorderAppSource(), tagsSource(keywords = listOf("preorder"))),
            expectedPreorderSignals = setOf(PreorderSignalSource.PREORDER_APP, PreorderSignalSource.TAGS),
        )
    }

    @Test
    fun `accepts the OTHER source without keywords`() {
        assertAccepted(
            preorderSignalSources = listOf(otherSource()),
            expectedPreorderSignals = setOf(PreorderSignalSource.OTHER),
        )
    }

    @Test
    fun `accepts an empty list of signal sources`() {
        assertAccepted(preorderSignalSources = listOf(), expectedPreorderSignals = setOf())
    }

    @Test
    fun `rejects a repeated signal source`() {
        assertRejected(
            preorderSignalSources = listOf(preorderAppSource(), preorderAppSource()),
            message = "Preorder signal sources must not repeat",
        )
    }

    @Test
    fun `rejects an unknown signal source`() {
        assertRejected(
            preorderSignalSources = listOf(
                PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.SOURCE_UNKNOWN),
            ),
            message = "Every preorder signal source needs a source type",
        )
    }

    @Test
    fun `rejects keywords on a source that does not use keywords`() {
        assertRejected(
            preorderSignalSources = listOf(preorderAppSource().copy(preorderKeywords = listOf("preorder"))),
            message = "Keywords are only allowed on title, description, tags, and theme template signal sources",
        )
    }

    @Test
    fun `rejects a keyword-based source without keywords`() {
        assertRejected(
            preorderSignalSources = listOf(tagsSource(keywords = listOf())),
            message = "Every keyword-based signal source needs at least one keyword",
        )
    }

    @Test
    fun `rejects a blank keyword`() {
        assertRejected(
            preorderSignalSources = listOf(tagsSource(keywords = listOf("  "))),
            message = "Keywords must not be blank",
        )
    }

    @Test
    fun `rejects a keyword over the length limit`() {
        assertRejected(
            preorderSignalSources = listOf(tagsSource(keywords = listOf("a".repeat(101)))),
            message = "Keywords must be at most 100 characters",
        )
    }

    @Test
    fun `rejects keywords that repeat within a source ignoring case and spaces`() {
        assertRejected(
            preorderSignalSources = listOf(tagsSource(keywords = listOf("Preorder", " preorder "))),
            message = "Keywords must not repeat within a signal source",
        )
    }

    @Test
    fun `accepts the same keyword under two different sources`() {
        assertAccepted(
            preorderSignalSources = listOf(
                tagsSource(keywords = listOf("preorder")),
                titleSource(keywords = listOf("preorder")),
            ),
            expectedPreorderSignals = setOf(PreorderSignalSource.TAGS, PreorderSignalSource.TITLE),
        )
    }

    @Test
    fun `rejects more keywords on one source than the keyword limit`() {
        assertRejected(
            preorderSignalSources = listOf(tagsSource(keywords = (1..101).map { index -> "tag-$index" })),
            message = "At most 100 keywords are allowed per signal source",
        )
    }

    @Test
    fun `accepts the keyword limit on each of two sources`() {
        assertAccepted(
            preorderSignalSources = listOf(
                tagsSource(keywords = (1..100).map { index -> "tag-$index" }),
                titleSource(keywords = (1..100).map { index -> "title-$index" }),
            ),
            expectedPreorderSignals = setOf(PreorderSignalSource.TAGS, PreorderSignalSource.TITLE),
        )
    }

    private fun assertAccepted(
        preorderSignalSources: List<PreorderSignalSourceProto>,
        expectedPreorderSignals: Set<PreorderSignalSource>,
    ) {
        val selectedPreorderSignals = PreorderSignalSourcesValidator.validate(
            preorderSignalSources = preorderSignalSources,
            preorderSyncSettingLimits = PREORDER_SYNC_SETTING_LIMITS,
        )

        assertThat(selectedPreorderSignals).isEqualTo(expectedPreorderSignals)
    }

    private fun assertRejected(preorderSignalSources: List<PreorderSignalSourceProto>, message: String) {
        assertThatThrownBy {
            PreorderSignalSourcesValidator.validate(
                preorderSignalSources = preorderSignalSources,
                preorderSyncSettingLimits = PREORDER_SYNC_SETTING_LIMITS,
            )
        }.isBadRequest(message)
    }

    private fun preorderAppSource(): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.PREORDER_APP)

    private fun otherSource(): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.OTHER)

    private fun tagsSource(keywords: List<String>): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TAGS, preorderKeywords = keywords)

    private fun titleSource(keywords: List<String>): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TITLE, preorderKeywords = keywords)
}
