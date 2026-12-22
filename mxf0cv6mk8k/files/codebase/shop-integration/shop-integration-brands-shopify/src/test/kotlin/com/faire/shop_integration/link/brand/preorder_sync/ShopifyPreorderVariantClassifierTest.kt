package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PREORDER_KEYWORD = "preorder"
private val FIRST_OPTION_ID = 1L.toId<DbPosProductOption>()
private val SECOND_OPTION_ID = 2L.toId<DbPosProductOption>()
private val PREORDER_SELLING_PLAN = PreorderSellingPlan(
    name = "Pre-order",
    fulfillmentTrigger = null,
    fulfillmentExactTime = null,
)

@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPreorderVariantClassifierTest {
    @Test
    fun `matches the title source on the product title for every variant`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TITLE to setOf(PREORDER_KEYWORD)),
            productTitle = "Linen Shirt (Pre-Order)",
        )

        assertThat(classifications.values).allSatisfy { classification ->
            assertThat(classification.matchedSignalSources).containsExactly(PreorderSignalSource.TITLE)
        }
    }

    @Test
    fun `matches the title source on option values only for the matching variant`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TITLE to setOf(PREORDER_KEYWORD)),
            firstOptionValues = listOf("Blue", "Preorder"),
            secondOptionValues = listOf("Red", "In stock"),
        )

        assertThat(classifications.getValue(FIRST_OPTION_ID).matchedSignalSources)
            .containsExactly(PreorderSignalSource.TITLE)
        assertThat(classifications.getValue(SECOND_OPTION_ID).isPreorder).isFalse()
    }

    @Test
    fun `matches the description source on the description text without its html`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.DESCRIPTION to setOf("ships in march")),
            productDescriptionHtml = "<p>Soft linen.</p><p><b>Ships</b> in&nbsp;March</p>",
        )

        assertThat(classifications.values).allSatisfy { classification ->
            assertThat(classification.matchedSignalSources).containsExactly(PreorderSignalSource.DESCRIPTION)
        }
    }

    @Test
    fun `does not match the description source on html markup`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.DESCRIPTION to setOf(PREORDER_KEYWORD)),
            productDescriptionHtml = """<div class="preorder">Soft linen.</div>""",
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `matches the tags source when a whole product tag equals a keyword`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TAGS to setOf(PREORDER_KEYWORD)),
            productTags = setOf("summer", "Pre-Order"),
        )

        assertThat(classifications.values).allSatisfy { classification ->
            assertThat(classification.matchedSignalSources).containsExactly(PreorderSignalSource.TAGS)
        }
    }

    @Test
    fun `does not match the tags source when a keyword is only part of a tag`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TAGS to setOf(PREORDER_KEYWORD)),
            productTags = setOf("Preorder - March"),
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `matches the theme template source on the template suffix`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.THEME_TEMPLATE to setOf(PREORDER_KEYWORD)),
            templateSuffix = "preorder",
        )

        assertThat(classifications.values).allSatisfy { classification ->
            assertThat(classification.matchedSignalSources).containsExactly(PreorderSignalSource.THEME_TEMPLATE)
        }
    }

    @Test
    fun `does not match the theme template source when there is no template suffix`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.THEME_TEMPLATE to setOf(PREORDER_KEYWORD)),
            templateSuffix = null,
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `returns every matched source`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(
                PreorderSignalSource.TITLE to setOf(PREORDER_KEYWORD),
                PreorderSignalSource.DESCRIPTION to setOf(PREORDER_KEYWORD),
                PreorderSignalSource.TAGS to setOf("coming soon"),
            ),
            productTitle = "Preorder Linen Shirt",
            productDescriptionHtml = "Preorder now",
            productTags = setOf("Coming Soon"),
        )

        assertThat(classifications.values).allSatisfy { classification ->
            assertThat(classification.matchedSignalSources).containsExactlyInAnyOrder(
                PreorderSignalSource.TITLE,
                PreorderSignalSource.DESCRIPTION,
                PreorderSignalSource.TAGS,
            )
        }
    }

    @Test
    fun `only matches a source against its own keywords`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(
                PreorderSignalSource.TITLE to setOf("coming soon"),
                PreorderSignalSource.TAGS to setOf(PREORDER_KEYWORD),
            ),
            productTitle = "Preorder Linen Shirt",
            productTags = setOf("summer"),
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `does not match sources the brand has not enabled`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TAGS to setOf(PREORDER_KEYWORD)),
            productTitle = "Preorder Linen Shirt",
            productDescriptionHtml = "Preorder now",
            templateSuffix = "preorder",
            firstOptionValues = listOf("Preorder"),
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `nothing is a preorder when the brand has no signal sources`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(),
            productTitle = "Preorder Linen Shirt",
            productTags = setOf(PREORDER_KEYWORD),
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `ignores the other source`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.OTHER to setOf(PREORDER_KEYWORD)),
            productTitle = "Preorder Linen Shirt",
            productTags = setOf(PREORDER_KEYWORD),
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `matches the preorder app source only for variants with a preorder selling plan`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.PREORDER_APP to setOf()),
            firstHasPreorderSellingPlan = true,
            secondHasPreorderSellingPlan = false,
        )

        assertThat(classifications.getValue(FIRST_OPTION_ID).matchedSignalSources)
            .containsExactly(PreorderSignalSource.PREORDER_APP)
        assertThat(classifications.getValue(FIRST_OPTION_ID).matchesOnlySellingPlan).isTrue()
        assertThat(classifications.getValue(SECOND_OPTION_ID).isPreorder).isFalse()
        assertThat(classifications.getValue(SECOND_OPTION_ID).matchesOnlySellingPlan).isFalse()
    }

    @Test
    fun `does not match the preorder app source when the brand has not enabled it`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TITLE to setOf(PREORDER_KEYWORD)),
            firstHasPreorderSellingPlan = true,
            secondHasPreorderSellingPlan = true,
        )

        assertThat(classifications.values).noneMatch { it.isPreorder }
    }

    @Test
    fun `returns the preorder app source together with keyword sources`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(
                PreorderSignalSource.PREORDER_APP to setOf(),
                PreorderSignalSource.TAGS to setOf(PREORDER_KEYWORD),
            ),
            productTags = setOf(PREORDER_KEYWORD),
            firstHasPreorderSellingPlan = true,
        )

        assertThat(classifications.getValue(FIRST_OPTION_ID).matchedSignalSources)
            .containsExactlyInAnyOrder(PreorderSignalSource.PREORDER_APP, PreorderSignalSource.TAGS)
        assertThat(classifications.getValue(FIRST_OPTION_ID).matchesOnlySellingPlan).isFalse()
        assertThat(classifications.getValue(SECOND_OPTION_ID).matchedSignalSources)
            .containsExactly(PreorderSignalSource.TAGS)
    }

    @Test
    fun `returns one classification per variant`() {
        val classifications = classify(
            keywordsBySignalSource = mapOf(PreorderSignalSource.TITLE to setOf(PREORDER_KEYWORD)),
        )

        assertThat(classifications.keys).containsExactly(FIRST_OPTION_ID, SECOND_OPTION_ID)
    }

    private fun classify(
        keywordsBySignalSource: Map<PreorderSignalSource, Set<String>>,
        productTitle: String? = "Linen Shirt",
        productDescriptionHtml: String? = "<p>Soft linen.</p>",
        productTags: Set<String> = setOf(),
        templateSuffix: String? = null,
        firstOptionValues: List<String> = listOf("Blue"),
        secondOptionValues: List<String> = listOf("Red"),
        firstHasPreorderSellingPlan: Boolean = false,
        secondHasPreorderSellingPlan: Boolean = false,
    ): Map<Id<DbPosProductOption>, VariantPreorderClassification> {
        val input = PreorderClassificationInput(
            keywordsBySignalSource = keywordsBySignalSource.mapValues { (_, keywords) -> PreorderKeywords.of(keywords) },
            signalFields = ProductPreorderSignalFields(
                title = productTitle,
                descriptionHtml = productDescriptionHtml,
                tags = productTags,
                templateSuffix = templateSuffix,
                variants = listOf(
                    VariantPreorderSignalFields(
                        posProductOptionId = FIRST_OPTION_ID,
                        optionValues = firstOptionValues,
                        preorderSellingPlans = preorderSellingPlansIf(firstHasPreorderSellingPlan),
                    ),
                    VariantPreorderSignalFields(
                        posProductOptionId = SECOND_OPTION_ID,
                        optionValues = secondOptionValues,
                        preorderSellingPlans = preorderSellingPlansIf(secondHasPreorderSellingPlan),
                    ),
                ),
            ),
        )
        return ShopifyPreorderVariantClassifier.classify(input).associateBy { it.posProductOptionId }
    }

    private fun preorderSellingPlansIf(hasPreorderSellingPlan: Boolean): List<PreorderSellingPlan> {
        return if (hasPreorderSellingPlan) listOf(PREORDER_SELLING_PLAN) else listOf()
    }
}
