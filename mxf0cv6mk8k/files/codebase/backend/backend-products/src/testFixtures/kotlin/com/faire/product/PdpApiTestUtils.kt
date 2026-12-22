package com.faire.product

import com.faire.proto.badges.BadgeList
import com.faire.proto.data.ActionableAlertNotice
import com.faire.proto.data.Brand
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductsResponse
import com.faire.proto.video.ListProductVideosResponse

/** Test utility to convert from the lean product page response into the old structure to facilitate test coverage */
object PdpApiTestUtils {
    fun convertLeanPdpProtoToProductsProto(leanResponse: ProductPageResponse): ProductsResponse {
        val productToken = leanResponse.product!!.token!!
        val product = Product(
            token = productToken,
            brandToken = leanResponse.brand?.token,
            name = leanResponse.product?.name?.translated,
            description = leanResponse.product?.details?.description?.translated,
            originalLocaleId = leanResponse.product?.details?.description?.originalLocaleId,
            options = leanResponse.product?.options?.map { it.value } ?: listOf(),
            state = leanResponse.product?.state,
            boardTokens = leanResponse.product?.boardTokens ?: listOf(),
            images = leanResponse.product?.visuals?.images ?: listOf(),
            orderByDate = leanResponse.product?.purchaseInformation?.orderByDate,
            unitMultiplier = leanResponse.product?.purchaseInformation?.unitMultiplier,
            testerPrice = leanResponse.product?.purchaseInformation?.testerPrice,
            testerPriceCents = leanResponse.product?.purchaseInformation?.testerPrice?.amountCents,
            testerPromoPrice = leanResponse.product?.purchaseInformation?.testerPromoPrice,
            minOrderQuantity = leanResponse.product?.purchaseInformation?.minOrderQuantity,
            perStyleMinOrderQuantity = leanResponse.product?.purchaseInformation?.perStyleMinOrderQuantity,
            productOrderabilityCounts = leanResponse.product?.purchaseInformation?.productOrderabilityCounts,
            nonReturnableReasonData = leanResponse.product?.purchaseInformation?.nonReturnableReasonData,
            styleGroups = leanResponse.product?.purchaseInformation?.styleGroups ?: mapOf(),
            variationMap = leanResponse.product?.purchaseInformation?.variationMap,
            customizations = leanResponse.product?.purchaseInformation?.customizations ?: listOf(),
            isHighSellThrough = leanResponse.product?.purchaseInformation?.isHighSellThrough,
            makerBestSeller = leanResponse.product?.purchaseInformation?.makerBestSeller,
            isNew = leanResponse.product?.purchaseInformation?.isNew,
            isHighlightedProductForPromotionalEvent = leanResponse.product?.isHighlightedProductForPromotionalEvent,
            preorderable = leanResponse.product?.purchaseInformation?.isPreorderable,
            allowSalesWhenOutOfStock = leanResponse.product?.purchaseInformation?.allowSalesWhenOutOfStock,
            taxonomyType = leanResponse.product?.details?.taxonomyType,
            expectedShipDate = leanResponse.product?.shippingInformation?.expectedShipDate,
            expectedShipWindowDays = leanResponse.product?.shippingInformation?.expectedShipWindowDays,
            hasMixedShipDates = leanResponse.product?.shippingInformation?.hasMixedShipDates,
            maxOptionWholesalePrice = leanResponse.product?.purchaseInformation?.maxOptionWholesalePrice,
            maxOptionRetailPrice = leanResponse.product?.purchaseInformation?.maxOptionRetailPrice,
            wholesalePriceCents = leanResponse.product?.purchaseInformation?.maxOptionWholesalePrice?.amountCents,
            retailPriceCents = leanResponse.product?.purchaseInformation?.maxOptionRetailPrice?.amountCents,
            isApparel = leanResponse.brand?.isApparel,
            nonReturnableReason = leanResponse.product?.purchaseInformation?.nonReturnableReasonData?.nonReturnableReason,
            hasPrePacksAvailable = leanResponse.product?.purchaseInformation?.hasPrePacksAvailable,
        )

        val brand = Brand(
            token = leanResponse.brand?.token,
            name = leanResponse.brand?.name,
            minimumOrderAmount = leanResponse.brand?.minimumOrderAmount,
            freeShippingReason = leanResponse.brand?.freeShippingReason,
            profileImage = leanResponse.brand?.profileImage,
            squaredImage = leanResponse.brand?.squaredImage,
            publishedProductsCount = leanResponse.brand?.publishedProductsCount,
            lowerBoundLeadTimeDays = leanResponse.brand?.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = leanResponse.brand?.upperBoundLeadTimeDays,
            shippingTimeLowerBoundDays = leanResponse.brand?.shippingTimeLowerBoundDays,
            shippingTimeUpperBoundDays = leanResponse.brand?.shippingTimeUpperBoundDays,
            isTopShop = leanResponse.brand?.isTopShop,
            active = leanResponse.brand?.active,
            isApparel = leanResponse.brand?.isApparel,
            activePromoCollections = leanResponse.brand?.activePromoCollections ?: listOf(),
        )

        return ProductsResponse(
            products = mapOf(productToken to product),
            brands = brand.token?.let { mapOf(it to brand) } ?: mapOf(),
            productName = leanResponse.product?.name,
            productDescription = leanResponse.product?.details?.description,
            isFoodAndBeverage = leanResponse.product?.isFoodAndBeverage,
            brandSampleProgram = leanResponse.product?.brandSampleProgram,
            badges = leanResponse.product?.token?.let { token ->
                mapOf(token to BadgeList(leanResponse.product?.visuals?.badges ?: listOf()))
            } ?: mapOf(),
            productVideoResponse = ListProductVideosResponse(leanResponse.product?.visuals?.videos ?: listOf()),
            productAttributeTags = leanResponse.product?.details?.attributeTags ?: listOf(),
            productOptionMeasurements = leanResponse.product?.details?.productOptionMeasurements ?: mapOf(),
            infoTexts = leanResponse.product?.messages?.infoTexts ?: listOf(),
            productDisclaimers = leanResponse.product?.messages?.disclaimers?.let { disclaimers ->
                mapOf(
                    productToken to
                        ProductsResponse.ProductDisclaimers(
                            listOfNotNull(disclaimers.firstOrNull { it.type == Disclaimer.Type.REGION_RESTRICTION }),
                        ),
                )
            } ?: mapOf(),
            productNotice = leanResponse.product?.messages?.disclaimers
                ?.firstOrNull { it.type == Disclaimer.Type.FACE_MASK }
                ?.let { notice -> ActionableAlertNotice(title = notice.title, body = notice.message) },
            productMadeIn = leanResponse.product?.details?.madeIn,
            importShipmentInfo = leanResponse.product?.purchaseInformation?.importShipmentInfo,
            isMidPricePointBrandApparelProduct = leanResponse.product?.purchaseInformation
                ?.isMidPricePointBrandApparelProduct,
            showVerticalImage = leanResponse.product?.visuals?.showVerticalImage,
        )
    }
}
