package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.common.tokenType
import com.faire.layout.BrandForEnrichment
import com.faire.layout.LayoutElementTokenType
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.LayoutElement

interface LayoutElementRecommenderDataInterface :
    RecommenderData,
    RecommenderDataWithPlatform,
    RecommenderDataWithPriority,
    RecommenderDataWithSecondaryIdentifier,
    RecommenderDataWithCTALink {
    val layoutElement: LayoutElement
    val layoutElementIdentifier: String?
    val layoutElementRecommenderClassName: String?

    override val identifier: String?
        get() = layoutElementIdentifier

    override val onClickEventName: String?
        get() = layoutElement.onClickEventName

    override val recommenderClassName: String?
        get() = layoutElementRecommenderClassName

    override val platform: ComponentPlatform?
        get() = layoutElement.platform?.toComponentPlatform()

    override val priority: Long?
        get() = layoutElement.priority

    override val type: ComponentType?
        get() = layoutElement.type?.toComponentType()

    override val placement: LayoutElement.Placement?
        get() = layoutElement.placement

    override val secondaryIdentifier: String?
        get() = layoutElement.categoryPageIdentifier

    override val ctaLink: String?
        get() = layoutElement.ctaLink

    override fun withRecommenderClassName(name: String): RecommenderData =
        copy(layoutElement = layoutElement.copy(recommenderClassName = name)).applyRecommenderClassName(name)
}

data class LayoutElementRecommenderData(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
) : LayoutElementRecommenderDataInterface

data class LayoutElementRecommenderDataWithProductTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
    override val showVerticalImagery: Boolean? = layoutElement.showVerticalImagery,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithProductTiles {

    override val recoveryKeys: List<ProductForEnrichment> = layoutElement.rpcProducts
        .filter { it.token != null }
        .map { ProductForEnrichment.fromProto(it) }
        .ifEmpty {
            layoutElement.tokens
                .filter { it.tokenType() == PRODUCT }
                .map { ProductForEnrichment(token = it.toToken()) }
        }
}

data class LayoutElementRecommenderDataWithBrandTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithBrandTiles {

    override val recoveryKeys: List<BrandForEnrichment> =
        layoutElement.tokens
            .filter { it.tokenType() == BRAND }
            .map { BrandForEnrichment(token = it.toToken()) }
}

data class LayoutElementRecommenderDataWithFlashSaleTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithFlashSaleTiles {

    override val recoveryKeys: List<Token<TokenType.FLASH_SALE>> =
        layoutElement.tokens
            .filter { it.tokenType() == TokenType.FLASH_SALE }
            .map { it.toToken() }
}

data class LayoutElementRecommenderDataWithInsightTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithInsightTiles {

    override val recoveryKeys: List<Token<TokenType.RETAILER_BRAND_INSIGHT>> =
        layoutElement.tokens
            .filter { it.tokenType() == TokenType.RETAILER_BRAND_INSIGHT }
            .map { it.toToken() }
}

data class LayoutElementRecommenderDataWithCategoryTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithCategoryTiles {

    override val recoveryKeys: List<String> = layoutElement.tokens
    override val textColor: String? = layoutElement.mainTextColor
}

data class LayoutElementRecommenderDataWithImageFanTiles(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String?,
    override val layoutElementRecommenderClassName: String?,
    override val categoryPageIdentifier: String?,
) : LayoutElementRecommenderDataInterface,
    RecommenderDataWithImageFanTiles {

    override val recoveryKeys: List<String> = layoutElement.tokens
}

fun LayoutElement.toLayoutElementRecommenderData(): LayoutElementRecommenderDataInterface {
    val tokenType = if (this.rpcProducts.isNotEmpty()) LayoutElementTokenType.PRODUCT else this.getTokenType()
    return when (tokenType) {
        LayoutElementTokenType.PRODUCT ->
            LayoutElementRecommenderDataWithProductTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
            )
        LayoutElementTokenType.BRAND ->
            LayoutElementRecommenderDataWithBrandTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
            )
        LayoutElementTokenType.FLASH_SALE ->
            LayoutElementRecommenderDataWithFlashSaleTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
            )
        LayoutElementTokenType.RETAILER_BRAND_INSIGHT ->
            LayoutElementRecommenderDataWithInsightTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
            )
        LayoutElementTokenType.CATEGORY ->
            LayoutElementRecommenderDataWithCategoryTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
            )
        LayoutElementTokenType.IMAGE_FAN ->
            LayoutElementRecommenderDataWithImageFanTiles(
                layoutElement = this,
                layoutElementIdentifier = identifier,
                layoutElementRecommenderClassName = recommenderClassName,
                categoryPageIdentifier = this.categoryPageIdentifier,
            )
        null -> LayoutElementRecommenderData(
            layoutElement = this,
            layoutElementIdentifier = identifier,
            layoutElementRecommenderClassName = recommenderClassName,
        )
    }
}

fun LayoutElementRecommenderDataInterface.copy(layoutElement: LayoutElement): LayoutElementRecommenderDataInterface {
    return when (this) {
        is LayoutElementRecommenderData -> this.copy(layoutElement = layoutElement)
        is LayoutElementRecommenderDataWithProductTiles -> this.copy(
            layoutElement = layoutElement,
            showVerticalImagery = layoutElement.showVerticalImagery,
        )
        is LayoutElementRecommenderDataWithBrandTiles -> this.copy(layoutElement = layoutElement)
        is LayoutElementRecommenderDataWithCategoryTiles -> this.copy(layoutElement = layoutElement)
        is LayoutElementRecommenderDataWithInsightTiles -> this.copy(layoutElement = layoutElement)
        is LayoutElementRecommenderDataWithImageFanTiles -> this.copy(layoutElement = layoutElement)
        is LayoutElementRecommenderDataWithFlashSaleTiles -> this.copy(layoutElement = layoutElement)
        else -> throw IllegalArgumentException("Unsupported LayoutElementRecommenderDataInterface type: ${this::class}")
    }
}

fun LayoutElementRecommenderDataInterface.copyWithRecoveryKey(context: LayoutCompilerContext): LayoutElementRecommenderDataInterface {
    return when (this) {
        is LayoutElementRecommenderDataWithProductTiles -> this.copy(
            layoutElement = this.layoutElement.withProducts(context.getEffectiveRecoveryKeys(this)),
        )
        is LayoutElementRecommenderDataWithBrandTiles -> this.copy(
            layoutElement = this.layoutElement.copy(
                tokens = effectiveBrandTokens(context).map {
                    it.id
                },
            ),
        )
        is LayoutElementRecommenderDataWithFlashSaleTiles -> this.copy(
            layoutElement = this.layoutElement.copy(
                tokens = context.getEffectiveRecoveryKeys(this).map {
                    it.id
                },
            ),
        )
        is LayoutElementRecommenderDataWithCategoryTiles -> this.copy(
            layoutElement = this.layoutElement.copy(tokens = context.getEffectiveRecoveryKeys(this)),
        )
        is LayoutElementRecommenderDataWithInsightTiles -> this.copy(
            layoutElement = this.layoutElement.copy(
                tokens = context.getEffectiveRecoveryKeys(this).map {
                    it.id
                },
            ),
        )
        is LayoutElementRecommenderDataWithImageFanTiles -> this.copy(
            layoutElement = this.layoutElement.copy(tokens = context.getEffectiveRecoveryKeys(this)),
        )
        else -> this
    }
}

internal fun LayoutElement.withProducts(products: List<ProductForEnrichment>): LayoutElement = copy(
    rpcProducts = products.map { it.toProto() },
    tokens = products.map { it.token.id },
)
