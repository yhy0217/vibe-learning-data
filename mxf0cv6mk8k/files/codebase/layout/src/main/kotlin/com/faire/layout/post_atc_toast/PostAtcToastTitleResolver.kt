package com.faire.layout.post_atc_toast

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextTextElementConverter
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout.server_driven_ui_page_composers.withComponents
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.SDUIText
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_STRING_KEY = "layout.post_atc_toast.complete_your_cart.title"
private const val FAIRE_SOURCE_TITLE_STRING_KEY = "layout.post_atc_toast.complete_your_cart.faire_source.title"
private const val FAIRE_SOURCE_UNDER_MINIMUM_TITLE_STRING_KEY =
    "layout.post_atc_toast.complete_your_cart.faire_source.under_minimum.title"
private const val ORDER_MINIMUM_ARG = "orderMinimum"

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class PostAtcToastTitleResolver @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) {
    fun title(section: PostAtcToastRecommendationSection): String = when (section) {
        PostAtcToastRecommendationSection.SAME_BRAND -> stringTranslator.get(TITLE_STRING_KEY)
        PostAtcToastRecommendationSection.FAIRE_SOURCE -> stringTranslator.get(FAIRE_SOURCE_TITLE_STRING_KEY)
        PostAtcToastRecommendationSection.FAIRE_SOURCE_UNDER_MINIMUM -> stringTranslator.get(
            FAIRE_SOURCE_UNDER_MINIMUM_TITLE_STRING_KEY,
            mapOf(
                ORDER_MINIMUM_ARG to moneyFormatter.format(
                    money = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(),
                    showCents = NONZERO,
                ),
            ),
        )
    }

    fun faireSourceUnderMinimumVariant(viewLayout: ViewLayout): ViewLayout? {
        val underMinimumTitle = sduiTitle(PostAtcToastRecommendationSection.FAIRE_SOURCE_UNDER_MINIMUM)
        val faireSourceTitles = setOf(sduiTitle(PostAtcToastRecommendationSection.FAIRE_SOURCE), underMinimumTitle)
        fun Component.isFaireSourceGrid(): Boolean = gridComponent?.gridTitle in faireSourceTitles

        if (viewLayout.renderedComponents().none { it.isFaireSourceGrid() }) return null
        return viewLayout.copy(
            content = viewLayout.content.map { section ->
                section.withComponents(
                    section.directComponents().map {
                        if (it.isFaireSourceGrid()) it.withGridTitle(underMinimumTitle) else it
                    },
                )
            },
        )
    }

    private fun sduiTitle(section: PostAtcToastRecommendationSection): SDUIText =
        SDUITextFactory.createSDUIText(content = title(section), type = TITLE_TYPE, decorators = TITLE_DECORATORS)

    private fun Component.withGridTitle(title: SDUIText): Component = copy(
        gridComponent = gridComponent?.copy(
            gridTitle = title,
            title = SDUITextTextElementConverter.toTextElement(title),
        ),
    )

    companion object {
        val TITLE_TYPE = TextStyleType.PARAGRAPH
        val TITLE_DECORATORS = listOf(TextDecorator.EMPHASIS)
    }
}
