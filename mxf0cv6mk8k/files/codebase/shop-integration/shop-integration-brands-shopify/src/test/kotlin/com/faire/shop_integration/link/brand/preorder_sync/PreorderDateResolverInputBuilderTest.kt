package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.languages.Language
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.link.brand.preorder_sync.date.FaireOptionPreorderDates
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolverInput
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val FIRST_OPTION_ID = 1L.toId<DbPosProductOption>()
private val SECOND_OPTION_ID = 2L.toId<DbPosProductOption>()
private val THIRD_OPTION_ID = 3L.toId<DbPosProductOption>()
private val BRAND_LOCALE = BrandLocale(country = Country.GBR, shopLanguage = Language.ENG)
private val FIRST_OPTION_SIGNAL_FIELDS = VariantPreorderSignalFields(
    posProductOptionId = FIRST_OPTION_ID,
    optionValues = listOf("Blue"),
    preorderSellingPlans = listOf(),
)
private val SECOND_OPTION_SIGNAL_FIELDS = VariantPreorderSignalFields(
    posProductOptionId = SECOND_OPTION_ID,
    optionValues = listOf("Red", "Ships April 2027"),
    preorderSellingPlans = listOf(
        PreorderSellingPlan(name = "Pre-order", fulfillmentTrigger = null, fulfillmentExactTime = null),
    ),
)
private val THIRD_OPTION_SIGNAL_FIELDS = VariantPreorderSignalFields(
    posProductOptionId = THIRD_OPTION_ID,
    optionValues = listOf("Green"),
    preorderSellingPlans = listOf(),
)
private val SIGNAL_FIELDS = ProductPreorderSignalFields(
    title = "Linen Shirt (Pre-order)",
    descriptionHtml = "<p>Ships March 2027</p>",
    tags = setOf("summer"),
    templateSuffix = null,
    variants = listOf(FIRST_OPTION_SIGNAL_FIELDS, SECOND_OPTION_SIGNAL_FIELDS, THIRD_OPTION_SIGNAL_FIELDS),
)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateResolverInputBuilderTest {
    @Test
    fun `pairs each preorder option's own fields with the product's fields, in option order, with no Faire dates`() {
        val input = buildFromNewProductOptions(setOf(THIRD_OPTION_ID, SECOND_OPTION_ID))

        assertThat(input.productOptions.map { it.productOptionSignalFields })
            .containsExactly(SECOND_OPTION_SIGNAL_FIELDS, THIRD_OPTION_SIGNAL_FIELDS)
        assertThat(input.productOptions).allSatisfy { productOption ->
            assertThat(productOption.productSignalFields).isEqualTo(SIGNAL_FIELDS)
            assertThat(productOption.faireOptionPreorderDates).isNull()
        }
    }

    @Test
    fun `reads each existing option's Faire preorder dates from the Faire option`() {
        val input = PreorderDateResolverInputBuilder.buildFromExistingProductOptions(
            signalFields = SIGNAL_FIELDS,
            faireOptionsByPosProductOptionId = mapOf(
                SECOND_OPTION_ID to InternalProductOption(orderabilityType = OrderabilityType.PREORDER),
                THIRD_OPTION_ID to InternalProductOption(orderabilityType = OrderabilityType.IMMEDIATE),
            ),
            preorderDateSettings = PreorderDateSettings(
                brandPreorderKeywords = PreorderKeywords.of(listOf()),
                missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft,
                orderDeadlineRule = PreorderOrderDeadlineRule.NO_DEADLINE,
            ),
            brandLocale = BRAND_LOCALE,
        )

        assertThat(input.productOptions.map { it.posProductOptionId to it.faireOptionPreorderDates }).containsExactly(
            SECOND_OPTION_ID to FaireOptionPreorderDates(shipWindow = null, orderDeadline = null),
            THIRD_OPTION_ID to null,
        )
    }

    @Test
    fun `has no options when no option is a preorder`() {
        assertThat(buildFromNewProductOptions(setOf()).productOptions).isEmpty()
    }

    @Test
    fun `takes the date settings and the locale as given`() {
        val brandPreorderKeywords = PreorderKeywords.of(listOf("pre-order", "presale"))
        val missingShipWindowFallback = PreorderMissingShipWindowFallback.DefaultShipWindow(
            startDaysAfterBecomingPreorder = 14,
            windowDays = 7,
        )
        val orderDeadlineRule = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 10)

        val input = buildFromNewProductOptions(
            preorderPosProductOptionIds = setOf(FIRST_OPTION_ID),
            preorderDateSettings = PreorderDateSettings(
                brandPreorderKeywords = brandPreorderKeywords,
                missingShipWindowFallback = missingShipWindowFallback,
                orderDeadlineRule = orderDeadlineRule,
            ),
        )

        assertThat(input.brandPreorderKeywords).isEqualTo(brandPreorderKeywords)
        assertThat(input.missingShipWindowFallback).isEqualTo(missingShipWindowFallback)
        assertThat(input.orderDeadlineRule).isEqualTo(orderDeadlineRule)
        assertThat(input.brandLocale).isEqualTo(BRAND_LOCALE)
    }

    private fun buildFromNewProductOptions(
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
        preorderDateSettings: PreorderDateSettings = PreorderDateSettings(
            brandPreorderKeywords = PreorderKeywords.of(listOf()),
            missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            orderDeadlineRule = PreorderOrderDeadlineRule.NO_DEADLINE,
        ),
    ): PreorderDateResolverInput {
        return PreorderDateResolverInputBuilder.buildFromNewProductOptions(
            signalFields = SIGNAL_FIELDS,
            preorderPosProductOptionIds = preorderPosProductOptionIds,
            preorderDateSettings = preorderDateSettings,
            brandLocale = BRAND_LOCALE,
        )
    }
}
