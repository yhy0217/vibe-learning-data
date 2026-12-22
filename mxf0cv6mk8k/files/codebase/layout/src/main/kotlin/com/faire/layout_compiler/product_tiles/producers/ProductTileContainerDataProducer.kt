package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.toPromotedTypes
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.AdsLegalDisclosureResolver
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class ProductTileContainerDataProducer @Inject internal constructor(
    private val impressionsRecorder: ImpressionsRecorder,
    private val adsLegalDisclosureResolver: AdsLegalDisclosureResolver,
) : Producer {
    @Produces
    fun produces(
        enrichmentInputs: List<ProductContainerEnrichmentInput>,
        productTileDataByToken: Map<Token<PRODUCT>, ProductTileData>,
        sessionData: SessionData,
    ): List<ProductTileContainerData> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        return enrichmentInputs.map { input ->
            ProductTileContainerData(
                containerKey = input.containerKey,
                configuration = input.configuration,
                productArea = input.productArea,
                tiles = containerTiles(input, productTileDataByToken, retailerSessionData),
            )
        }
    }

    private fun containerTiles(
        input: ProductContainerEnrichmentInput,
        productTileDataByToken: Map<Token<PRODUCT>, ProductTileData>,
        retailerSessionData: RetailerSessionData?,
    ): List<ProductTileData> {
        return input.products.mapNotNull { product ->
            val tile = productTileDataByToken[product.token] ?: return@mapNotNull null
            val tileProduct = tile.product ?: return@mapNotNull null
            tile.copy(
                product = tileProduct.copy(
                    impressionId = impressionId(product, tileProduct),
                    isPromoted = product.isPromoted,
                    promotedBy = product.promotedBy.toPromotedTypes(),
                    promotedListingsLegalDisclosure = adsLegalDisclosureResolver.disclosureText(
                        promotedBy = product.promotedBy,
                        retailerSessionData = retailerSessionData,
                    ),
                ),
            )
        }
    }

    private fun impressionId(product: ProductForEnrichment, tileProduct: ProductTileData.Product): String {
        val isAdImpression = Product.PromotedType.ADS in product.promotedBy
        return product.impressionId
            ?: tileProduct.impressionId?.takeIf { ImpressionsRecorder.isAdsImpressionId(it) == isAdImpression }
            ?: impressionsRecorder.generateImpressionId(forAdImpression = isAdImpression)
    }
}
