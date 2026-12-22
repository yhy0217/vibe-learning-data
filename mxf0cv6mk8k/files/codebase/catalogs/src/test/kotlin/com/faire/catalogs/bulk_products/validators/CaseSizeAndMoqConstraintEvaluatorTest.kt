package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator.Flavor
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator.SellingMode
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductVariationOptionNames
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CaseSizeAndMoqConstraintEvaluatorTest {
    @Test
    fun `negative open sizing MOQ returns open sizing MOQ error for selling method`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 1,
                minOrderQuantity = -6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_sizing_moq_bigger_than_one")
    }

    @Test
    fun `negative open pack MOQ returns open pack MOQ error before size option error for moq type`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.MOQ_TYPE,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 1,
                minOrderQuantity = -6,
                hasSizeVariation = false,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_pack_moq_bigger_than_one")
    }

    @Test
    fun `open sizing requires size variation`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 1,
                minOrderQuantity = 6,
                hasSizeVariation = false,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_packs_require_size_option")
    }

    @Test
    fun `open sizing and non-default case size are mutually exclusive for selling method`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 6,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_sizing_with_case_size")
    }

    @Test
    fun `open sizing and non-default case size are mutually exclusive for moq type`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.MOQ_TYPE,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 6,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_pack_with_case_quantity")
    }

    @Test
    fun `blank case quantity fails validation for published products sold by the case`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = null,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.case_size_at_least_one")
    }

    @Test
    fun `zero case quantity fails validation for published case packs`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 0,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.case_size_at_least_one")
    }

    @Test
    fun `zero case quantity fails validation for published moq type case packs`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.MOQ_TYPE,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 0,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.case_pack_case_quantity_bigger_than_one")
    }

    @Test
    fun `missing case quantity is allowed for draft products sold by the case`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.DRAFT,
                caseQuantity = null,
                minOrderQuantity = null,
                hasSizeVariation = false,
            ),
        ).isNull()
    }

    @Test
    fun `by the item rejects case size greater than one`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_ITEM,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 6,
                minOrderQuantity = 1,
                hasSizeVariation = false,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.by_the_item_case_size_not_one")
    }

    @Test
    fun `by the item allows case size greater than one for draft products`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_ITEM,
                status = ProductOrOptionStatus.DRAFT,
                caseQuantity = 6,
                minOrderQuantity = 1,
                hasSizeVariation = false,
            ),
        ).isNull()
    }

    @Test
    fun `open sizing with unit multiplier 1 is valid`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 1,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isNull()
    }

    @Test
    fun `open sizing with blank case quantity is valid`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = null,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isNull()
    }

    @Test
    fun `case pack with valid case size is valid`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 6,
                minOrderQuantity = 6,
                hasSizeVariation = true,
            ),
        ).isNull()
    }

    @Test
    fun `negative case pack MOQ is rejected`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.BY_THE_CASE,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 6,
                minOrderQuantity = -1,
                hasSizeVariation = false,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.case_pack_moq_negative")
    }

    @Test
    fun `open sizing MOQ of zero is rejected after the negative check`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.SELLING_METHOD,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = 1,
                minOrderQuantity = 0,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_sizing_moq_bigger_than_one")
    }

    @Test
    fun `open sizing without a minimum order quantity is rejected for moq type`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.errorKey(
                flavor = Flavor.MOQ_TYPE,
                sellingMode = SellingMode.OPEN_SIZING,
                status = ProductOrOptionStatus.PUBLISHED,
                caseQuantity = null,
                minOrderQuantity = null,
                hasSizeVariation = true,
            ),
        ).isEqualTo("xlsx_bulk_uploader.error.open_pack_moq_bigger_than_one")
    }

    @Test
    fun `size option name is recognized as a size variation`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.hasSizeVariation(
                option1Name = "Size",
                option2Name = null,
                option3Name = null,
                productVariationOptionNames = sizeNames("size"),
            ),
        ).isTrue()
    }

    @Test
    fun `non size option name is not a size variation`() {
        assertThat(
            CaseSizeAndMoqConstraintEvaluator.hasSizeVariation(
                option1Name = "Not Size",
                option2Name = null,
                option3Name = null,
                productVariationOptionNames = sizeNames("size"),
            ),
        ).isFalse()
    }

    private fun sizeNames(vararg names: String): ProductVariationOptionNames {
        val prepack = "size|prepack"
        val multipleSize = "size|multiple"
        val prepackMultiple = "size|prepack|multiple"
        val multiplePrepack = "size|multiple|prepack"
        return ProductVariationOptionNames(
            bulkUploaderMultipleOptionSuffix = "|Multiple",
            bulkUploaderSizeOptionName = "size",
            bulkUploaderPrepackOptionName = prepack,
            bulkUploaderMultipleSizeOptionName = multipleSize,
            bulkUploaderPrepackMultiple = prepackMultiple,
            bulkUploaderMultiplePrepack = multiplePrepack,
            reservedOptionNames = setOf(prepack, multipleSize, prepackMultiple, multiplePrepack),
            sizeOptionNames = names.toSet(),
        )
    }
}
