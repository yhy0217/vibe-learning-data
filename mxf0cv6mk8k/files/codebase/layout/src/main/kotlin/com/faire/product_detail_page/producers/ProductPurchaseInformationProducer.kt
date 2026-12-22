package com.faire.product_detail_page.producers

import com.faire.core.cache.WireAdapter
import com.faire.core.protos.getUpdatedNonReturnableReasonData
import com.faire.core.protos.isNewProduct
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.pdp.producers.VerifiedPriceBadgeCopyResolver
import com.faire.pdp.producers.VerifiedPriceBadgeGate
import com.faire.pdp.producers.VerifiedPriceBadgeResolver
import com.faire.pdp.producers.VerifiedPriceBadgeResolver.VerifiedPriceBadge
import com.faire.pricing_parity.VerifiedExternalPriceSource
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.IsMidPricePointBrandApparelProduct
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.retailers.SellThroughRate
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Takes Layout's [ProductPageShipsFromInfo], whose `message` is non-null, where the monolith's twin declares it
 * nullable. That is not a behaviour difference: the monolith's nullable field exists for its brand-page method,
 * while both product-page paths build the message from an exhaustive `when` over the duty statuses.
 */
@Singleton
@RunOnRequestThread
internal class ProductPurchaseInformationProducer @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        shipsFromInfo: ProductPageShipsFromInfo,
        @IsMidPricePointBrandApparelProduct isMidPricePointBrandApparelProduct: Boolean,
        sellThroughRate: SellThroughRate?,
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken,
        sessionData: SessionData,
        productCustomizations: ProductCustomizationsProducer.ProductCustomizations,
        maxOptionPrice: ProductMaxOptionPriceProducer.MaxOptionPrice,
        testerPrices: TesterPricesProducer.TesterPrices,
    ): PdpProduct.PurchaseInformation {
        return PdpProduct.PurchaseInformation(
            orderByDate = product.orderByDate,
            unitMultiplier = product.unitMultiplier,
            testerPrice = testerPrices.testerPrice,
            testerPromoPrice = testerPrices.testerPromoPrice,
            testerPrices = product.testerPrices,
            minOrderQuantity = product.minOrderQuantity,
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
            productOrderabilityCounts = product.productOrderabilityCounts,
            nonReturnableReasonData = getNonReturnableReasonData(product),
            styleGroups = product.styleGroups,
            variationMap = product.variationMap,
            customizations = productCustomizations.customizations,
            customizationsV2 = productCustomizations.customizationsV2,
            isHighSellThrough = sellThroughRate?.isHighSellThrough,
            makerBestSeller = product.makerBestSeller,
            isNew = product.isNew ?: product.isNewProduct(clock.currentDateTime()),
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
            importShipmentInfo = shipsFromInfo.message.text,
            isMidPricePointBrandApparelProduct = isMidPricePointBrandApparelProduct,
            maxOptionRetailPrice = maxOptionPrice.retailPrice,
            maxOptionWholesalePrice = maxOptionPrice.wholesalePrice,
            hasPrePacksAvailable = product.hasPrePacksAvailable,
            isPreorderable = product.preorderable,
            verifiedExternalPricesByOptionToken = verifiedExternalPriceProtos(verifiedExternalPrices, sessionData),
        )
    }

    private fun verifiedExternalPriceProtos(
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken,
        sessionData: SessionData,
    ): Map<String, PdpProduct.VerifiedExternalPrice> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return mapOf()
        val visibility = VerifiedPriceBadgeGate.visibilityFor(settings, retailerSessionData)
        if (visibility.showsNothing) {
            return mapOf()
        }

        val stringTranslator = wireAdapter.getStringTranslator()
        return verifiedExternalPrices.verifiedExternalPrices
            .mapNotNull { (optionToken, prices) ->
                val represented = prices.filter {
                    visibility.serverDrivenBadge || VerifiedPriceBadgeGate.affectsLegacyBadge(it.badgeType)
                }
                val badge = VerifiedPriceBadgeResolver.resolve(represented) ?: return@mapNotNull null
                val copy = if (visibility.serverDrivenBadge) {
                    VerifiedPriceBadgeCopyResolver.resolveCopy(badge.isMsrpVerified, badge.isWspVerified, stringTranslator)
                } else {
                    null
                }
                val legacyBadgeType = PdpProduct.VerifiedExternalPrice.BadgeType.VERIFIED_PRICE
                    .takeIf { visibility.legacyBadge && badge.isMsrpVerified }
                if (copy == null && legacyBadgeType == null) {
                    return@mapNotNull null
                }

                optionToken.id to PdpProduct.VerifiedExternalPrice(
                    verifiedAt = badge.verifiedAt.millis,
                    source = badge.source.toProto(),
                    badgeType = legacyBadgeType,
                    badgeIcon = BADGE_ICON.takeIf { copy != null },
                    badgeLabel = copy?.badgeLabel,
                    badgeDescription = copy?.badgeDescription,
                    modalTitle = copy?.modalTitle,
                    modalConfirmationText = copy?.modalConfirmationText,
                    verificationTypes = badge.toVerificationTypes(),
                )
            }
            .toMap()
    }

    private fun getNonReturnableReasonData(
        product: Product,
    ): Product.NonReturnableReasonData? {
        return getUpdatedNonReturnableReasonData(wireAdapter.getStringTranslator(), product.nonReturnableReason)
    }
}

private val BADGE_ICON = FaireIcon(type = FaireIcon.Type.QUALITY)

private fun VerifiedPriceBadge.toVerificationTypes(): List<PdpProduct.VerifiedExternalPrice.VerificationType> =
    listOfNotNull(
        PdpProduct.VerifiedExternalPrice.VerificationType.MSRP.takeIf { isMsrpVerified },
        PdpProduct.VerifiedExternalPrice.VerificationType.WSP.takeIf { isWspVerified },
    )

private fun VerifiedExternalPriceSource.toProto(): PdpProduct.VerifiedExternalPrice.Source = when (this) {
    VerifiedExternalPriceSource.SHOPIFY_INTEGRATED -> PdpProduct.VerifiedExternalPrice.Source.SHOPIFY_INTEGRATED
    VerifiedExternalPriceSource.PRODUCT_UNIVERSE -> PdpProduct.VerifiedExternalPrice.Source.PRODUCT_UNIVERSE
}
