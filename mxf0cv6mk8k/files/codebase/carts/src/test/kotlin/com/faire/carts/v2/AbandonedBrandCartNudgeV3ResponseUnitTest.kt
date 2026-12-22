package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response.BrandCartNudge.BrandCartPromoState
import com.faire.proto.data.Image
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NUDGE_REQUEST_ID = "nudge_request_id"

@TagProductArea(ProductArea.CART)
internal class AbandonedBrandCartNudgeV3ResponseUnitTest {

    @Test
    fun `null nudge maps to empty v3 response`() {
        assertThat((null as AbandonedCartNudge?).toAbandonedBrandCartNudgeV3Response())
            .isEqualTo(GetAbandonedBrandCartNudgeV3Response())
    }

    @Test
    fun `brand cart nudge maps promo state from number of promos`() {
        assertThat(brandCartNudge(numberOfPromos = 0).toAbandonedBrandCartNudgeV3Response().brandCartNudge!!.promoState)
            .isEqualTo(BrandCartPromoState.NO_PROMO)
        assertThat(brandCartNudge(numberOfPromos = 1).toAbandonedBrandCartNudgeV3Response().brandCartNudge!!.promoState)
            .isEqualTo(BrandCartPromoState.SINGLE_PROMO)
        assertThat(brandCartNudge(numberOfPromos = 2).toAbandonedBrandCartNudgeV3Response().brandCartNudge!!.promoState)
            .isEqualTo(BrandCartPromoState.MULTIPLE_PROMOS)
    }

    @Test
    fun `brand cart nudge maps fields to v3 response`() {
        val brandToken = Token.generate<BRAND>()
        val nudge = brandCartNudge(
            brandToken = brandToken.id,
            brandName = "Brand A",
            promotionDescription = "10% off",
            showTopShopBadge = true,
            isFaireSource = true,
            faireSourceLabel = FaireSourceLabelProvider.generateFaireSourceLabel(),
            title = "Keep shopping this brand?",
            nudgeTitle = "Above minimum",
            insiderLabel = InformationMessage(text = "Free shipping"),
            shouldShowVerticalImagery = true,
            nudgeRequestId = NUDGE_REQUEST_ID,
        )

        val response = nudge.toAbandonedBrandCartNudgeV3Response()
        with(response) {
            assertThat(title).isEqualTo("Keep shopping this brand?")
            assertThat(insiderInformationMessages).isEmpty()
            assertThat(nudgeRequestId).isEqualTo(NUDGE_REQUEST_ID)
        }
        with(response.brandCartNudge!!) {
            assertThat(this.brandToken).isEqualTo(brandToken.id)
            assertThat(name).isEqualTo("Brand A")
            assertThat(promotionDescription).isEqualTo("10% off")
            assertThat(showTopShopBadge).isTrue()
            assertThat(isFaireSource).isTrue()
            assertThat(faireSourceLabel).isEqualTo(FaireSourceLabelProvider.generateFaireSourceLabel())
            assertThat(title).isEqualTo("Above minimum")
            assertThat(insiderLabel!!.text).isEqualTo("Free shipping")
            assertThat(shouldShowVerticalImagery).isTrue()
        }
    }

    @Test
    fun `faire source cart nudge maps to v3 response`() {
        val nudge = AbandonedFaireSourceCartNudge(
            name = "Faire Source",
            total = moneyOf(100_00L, "USD"),
            minimum = moneyOf(50_00L, "USD"),
            amountBelowMinimum = moneyOf(-50_00L, "USD"),
            cartItemImages = listOf(Image(url = "https://example.com/image.jpg")),
            cartSize = 3,
            insiderLabelV2 = InsiderLabel(text = "Free shipping unlocked"),
            title = "Keep shopping",
            nudgeRequestId = NUDGE_REQUEST_ID,
        )

        with(nudge.toAbandonedBrandCartNudgeV3Response()) {
            assertThat(brandCartNudge).isNull()
            assertThat(nudgeRequestId).isEqualTo(NUDGE_REQUEST_ID)
            val faireSourceNudge = faireSourceCartNudge!!
            assertThat(faireSourceNudge.name).isEqualTo("Faire Source")
            assertThat(faireSourceNudge.cartSize).isEqualTo(3)
            assertThat(faireSourceNudge.insiderLabelV2!!.text).isEqualTo("Free shipping unlocked")
            assertThat(faireSourceNudge.title).isEqualTo("Keep shopping")
        }
    }

    private fun brandCartNudge(
        brandToken: String = Token.generate<BRAND>().id,
        brandName: String = "Test Brand",
        promotionDescription: String? = null,
        showTopShopBadge: Boolean = false,
        numberOfPromos: Int = 0,
        isFaireSource: Boolean = false,
        faireSourceLabel: InformationMessage? = null,
        title: String? = null,
        nudgeTitle: String = "Nudge title",
        insiderLabel: InformationMessage? = null,
        shouldShowVerticalImagery: Boolean = false,
        nudgeRequestId: String? = null,
    ): AbandonedBrandCartNudge {
        return AbandonedBrandCartNudge(
            brandToken = brandToken,
            brandName = brandName,
            brandCartTotal = moneyOf(100_00L, "USD"),
            brandMinimum = moneyOf(50_00L, "USD"),
            amountBelowMinimum = moneyOf(-50_00L, "USD"),
            brandCartSize = 1,
            promotionDescription = promotionDescription,
            brandCartItemImages = listOf(),
            brandAvatarImage = null,
            showInsiderLabel = insiderLabel != null,
            insiderLabel = insiderLabel,
            showTopShopBadge = showTopShopBadge,
            numberOfPromos = numberOfPromos,
            isFaireSource = isFaireSource,
            faireSourceLabel = faireSourceLabel,
            title = title,
            nudgeTitle = nudgeTitle,
            insiderInformationMessages = listOf(),
            shouldShowVerticalImagery = shouldShowVerticalImagery,
            featuredShipmentLabel = null,
            nudgeRequestId = nudgeRequestId,
        )
    }
}
