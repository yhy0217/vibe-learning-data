package com.faire.product_based_collections

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RetailerProductBasedCollectionPromo
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionEnrichmentHelperTest {
    private lateinit var stringTranslator: StringTranslator
    private lateinit var dateFormatter: DateFormatter

    @BeforeEach
    fun setup() {
        stringTranslator = mockk(relaxed = true)
        dateFormatter = mockk(relaxed = true)
        // Stub the no-arg overload first; the `cart.ships` call passes a vararg of formatted dates and
        // resolves to the (key, vararg formatArgs) overload, so we stub that with a permissive matcher.
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers { firstArg<String>() }
        every { stringTranslator.get("product.multiple_ship_dates") } returns "Multiple ship dates"
        every { stringTranslator.get("product_based_collections.edit.product_multiple_sku.value") } returns "Multiple"
    }

    @Test
    fun `getSku returns null when numberOfOptions is null`() {
        val result = ProductBasedCollectionEnrichmentHelper.getSku(
            numberOfOptions = null,
            firstForSaleOption = ProductOption(brandCode = "abc"),
            stringTranslator = stringTranslator,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getSku returns null when numberOfOptions is zero`() {
        val result = ProductBasedCollectionEnrichmentHelper.getSku(
            numberOfOptions = 0L,
            firstForSaleOption = ProductOption(brandCode = "abc"),
            stringTranslator = stringTranslator,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getSku returns option's brandCode when there is exactly one option`() {
        val result = ProductBasedCollectionEnrichmentHelper.getSku(
            numberOfOptions = 1L,
            firstForSaleOption = ProductOption(brandCode = "single-sku"),
            stringTranslator = stringTranslator,
        )
        assertThat(result).isEqualTo("single-sku")
    }

    @Test
    fun `getSku returns null when there is one option but option is null`() {
        val result = ProductBasedCollectionEnrichmentHelper.getSku(
            numberOfOptions = 1L,
            firstForSaleOption = null,
            stringTranslator = stringTranslator,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getSku returns Multiple translation when there are multiple options`() {
        val result = ProductBasedCollectionEnrichmentHelper.getSku(
            numberOfOptions = 3L,
            firstForSaleOption = ProductOption(brandCode = "small-sku"),
            stringTranslator = stringTranslator,
        )
        assertThat(result).isEqualTo("Multiple")
    }

    @Test
    fun `getExpectedShippingDate returns null when product is null`() {
        val result = ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate(
            product = null,
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getExpectedShippingDate returns null when product is not preorderable`() {
        val product = Product(preorderable = false)
        val result = ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate(
            product = product,
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getExpectedShippingDate returns multiple ship dates label when product hasMixedShipDates`() {
        val product = Product(preorderable = true, hasMixedShipDates = true)
        val result = ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate(
            product = product,
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
        assertThat(result).isEqualTo("Multiple ship dates")
    }

    @Test
    fun `getExpectedShippingDate returns null when preorderable product has no shipping window`() {
        // No expectedShipDate set => getExpectedShippingWindow() returns null.
        val product = Product(preorderable = true, hasMixedShipDates = false, expectedShipDate = null)
        val result = ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate(
            product = product,
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `getExpectedShippingDate goes through the cart_ships translation when the preorderable product has a shipping window`() {
        every { dateFormatter.formatDateRange(any(), any()) } returns "Jan 1 - Jan 7"
        val product = Product(
            preorderable = true,
            hasMixedShipDates = false,
            expectedShipDate = 1_700_000_000_000L,
            expectedShipWindowDays = 7L,
        )
        val result = ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate(
            product = product,
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
        // The vararg-mock returns the key, so we just verify the helper hit the cart.ships branch.
        assertThat(result).isEqualTo("cart.ships")
    }

    @Test
    fun `getPbcImage prefers the active display promo image over the collection image`() {
        val displayImage = Image(url = "https://cdn.faire.com/display.jpg")
        val collectionImage = Image(url = "https://cdn.faire.com/collection.jpg")
        val displayPromo = RetailerProductBasedCollectionPromo(
            freeDisplayProduct = RetailerProductBasedCollectionPromo.DisplayProduct(
                metadata = DisplayProductMetadata(image = displayImage),
            ),
        )
        val result = ProductBasedCollectionEnrichmentHelper.getPbcImage(
            productBasedCollectionImage = collectionImage,
            activeDisplayPromo = displayPromo,
        )
        assertThat(result).isEqualTo(displayImage)
    }

    @Test
    fun `getPbcImage falls back to collection image when there is no active display promo`() {
        val collectionImage = Image(url = "https://cdn.faire.com/collection.jpg")
        val result = ProductBasedCollectionEnrichmentHelper.getPbcImage(
            productBasedCollectionImage = collectionImage,
            activeDisplayPromo = null,
        )
        assertThat(result).isEqualTo(collectionImage)
    }

    @Test
    fun `getPbcImage falls back to collection image when display promo has no display product image`() {
        val collectionImage = Image(url = "https://cdn.faire.com/collection.jpg")
        val displayPromoWithoutImage = RetailerProductBasedCollectionPromo(
            freeDisplayProduct = RetailerProductBasedCollectionPromo.DisplayProduct(
                metadata = DisplayProductMetadata(image = null),
            ),
        )
        val result = ProductBasedCollectionEnrichmentHelper.getPbcImage(
            productBasedCollectionImage = collectionImage,
            activeDisplayPromo = displayPromoWithoutImage,
        )
        assertThat(result).isEqualTo(collectionImage)
    }

    @Test
    fun `getPbcImage returns null when both inputs are absent`() {
        val result = ProductBasedCollectionEnrichmentHelper.getPbcImage(
            productBasedCollectionImage = null,
            activeDisplayPromo = null,
        )
        assertThat(result).isNull()
    }
}
