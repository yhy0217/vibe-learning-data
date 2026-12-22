package com.faire.layout_compiler

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CoreLayoutSetting.HOMEPAGE_IMPROVED_RELEVANCE_SHUFFLING
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.settings.Settings
import jakarta.inject.Inject
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)
private const val MAX_DESCRIPTION_TEXT_LENGTH = 1000

abstract class LayoutElementRecommender : ComponentRecommender<
    LayoutElementRecommenderDataInterface,
    LayoutElementRecommenderDataInterface,
    > {
    @Inject
    private lateinit var genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter

    @Inject
    private lateinit var enricher: LayoutElementEnricher

    @Inject
    lateinit var setting: Settings

    override val config: RecommenderConfig
        get() = RecommenderConfig.DEFAULT.copy(shuffleTokens = true)

    // During deserialization, elements will be cast to this before being cast to concrete implementation
    // using toLayoutElementRecommenderData()
    override fun getRecommenderDataClass(): KClass<out LayoutElementRecommenderDataInterface> = LayoutElementRecommenderData::class

    override fun generate(context: LayoutCalculatorContext, identifier: String): List<LayoutElementRecommenderDataInterface>? {
        val layoutElements = recommend(context, identifier)
        return layoutElements.map { layoutElement ->
            val updatedLayoutElement = layoutElement.copy(
                displayPage = context.displayPage,
                identifier = identifier,
            )
            truncateLongDescriptionText(updatedLayoutElement, identifier).toLayoutElementRecommenderData()
        }
    }

    private fun truncateLongDescriptionText(layoutElement: LayoutElement, identifier: String): LayoutElement {
        val descriptionText = layoutElement.descriptionText
        if (descriptionText.isNullOrEmpty() || descriptionText.length < MAX_DESCRIPTION_TEXT_LENGTH) {
            return layoutElement
        }
        logger.error(
            "CalculatorService le descriptionText too long ${layoutElement.onClickEventName} : $identifier",
        )
        return layoutElement.copy(descriptionText = descriptionText.take(MAX_DESCRIPTION_TEXT_LENGTH))
    }

    override fun update(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
    ): LayoutElementRecommenderDataInterface? {
        val updatedLayoutElement = updateOrRemoveElement(context, data.layoutElement) ?: return null

        val shuffledTokensLayoutElement = maybeShuffleTokensInLayoutElement(updatedLayoutElement, context)

        return shuffledTokensLayoutElement.toLayoutElementRecommenderData()
    }

    abstract fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement>

    open fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        return layoutElement
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
        batch: TileBatch,
    ): List<Component> {
        val shouldEnrich = !batch.isEmpty() &&
            populateTokenBasedLayoutData() &&
            data.layoutElement.tokens.isNotEmpty()

        val enrichedData = if (shouldEnrich) {
            enricher.enrich(context, data, batch)
        } else {
            data
        }

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    enrichedData.layoutElement,
                    context.requestId,
                ).toLegacyComponent(),
            )
        }

        return convertToComponent(context, enrichedData)
    }

    fun convertToComponent(
        context: LayoutCompilerContext,
        data: LayoutElementRecommenderDataInterface,
    ): List<Component> {
        val layoutElement = data.layoutElement
        val navigationTree = context.navigationTree
        val retailerToken = context.retailerTokenOptional
        val requestId = context.requestId

        val processedLayoutElementsOrSduiComponent = if (this is SDUICustomConvertibleRecommender) {
            genericServerDrivenLayoutConverter.convertWithCustomConvertibleRecommender(
                customConvertibleRecommender = this,
                layoutElement = layoutElement,
                navigationTree = navigationTree,
                requestId = requestId,
            ).map { LayoutElementOrSduiComponent(sduiComponent = it) }
        } else {
            listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement))
        }

        return genericServerDrivenLayoutConverter.convertToSduiComponents(
            layoutElementOrSduiComponents = processedLayoutElementsOrSduiComponent,
            requestId = requestId,
            retailerToken = retailerToken,
            navigationTree = navigationTree,
        )
    }

    fun maybeShuffleTokensInLayoutElement(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
    ): LayoutElement {
        return if (
            layoutElement.getRecommenderByContext(context)?.shuffleTokens() == true &&
            context.displayPage != CATEGORY_PAGE
        ) {
            LayoutElementGaussianShuffler.shuffle(
                layoutElement = layoutElement,
                shufflingSetting = setting.get(HOMEPAGE_IMPROVED_RELEVANCE_SHUFFLING),
            )
        } else {
            layoutElement
        }
    }
}
