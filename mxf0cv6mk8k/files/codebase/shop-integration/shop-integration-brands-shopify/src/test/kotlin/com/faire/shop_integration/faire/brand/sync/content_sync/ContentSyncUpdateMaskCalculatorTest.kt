package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.shop_integration.converters.ShopifyGtinConversion
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ContentSyncUpdateMaskCalculatorTest {
    private val calculator = ContentSyncUpdateMaskCalculator(NonImageContentSyncValidator())

    private val brandLinkToken: Token<RETAILER_POS_BRAND_LINK> = Token.generate()
    private val productToken: Token<PRODUCT> = Token.generate()
    private val optionToken: Token<PRODUCT_OPTION> = Token.generate()
    private val posOptionId: Id<DbPosProductOption> = Id.generate()

    @Test
    fun `shouldPushOptionLevelFields returns true when pushAllContent is true and an option-level field is enabled`() {
        val result = calculator.shouldPushOptionLevelFields(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            fields = null,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `shouldPushOptionLevelFields returns false when pushAllContent is true but no option-level field is enabled`() {
        val result = calculator.shouldPushOptionLevelFields(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
            fields = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldPushOptionLevelFields returns false when the field scope excludes every enabled option-level field`() {
        val result = calculator.shouldPushOptionLevelFields(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            fields = setOf(ContentSyncField.NAME),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldPushOptionLevelFields treats a null changeSet like pushAllContent`() {
        val result = calculator.shouldPushOptionLevelFields(
            pushAllContent = false,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true),
            fields = null,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `shouldPushOptionLevelFields defers to the validator when a changeSet is present`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        val result = calculator.shouldPushOptionLevelFields(
            pushAllContent = false,
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            fields = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `includes name in the update mask when name changed and enabled`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactly("name")
    }

    @Test
    fun `excludes name from the update mask when name changed but disabled`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
            PropertyChange.Scalar(DbPosProduct::description, oldValue = "Old Description", newValue = "New Description"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushDescriptions = true),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactly("description")
    }

    @Test
    fun `includes both name and description when both changed and enabled`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
            PropertyChange.Scalar(DbPosProduct::description, oldValue = "Old Description", newValue = "New Description"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushDescriptions = true),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactlyInAnyOrder("name", "description")
    }

    @Test
    fun `includes madeInCountry when country of origin changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::countryOfOrigin, oldValue = "US", newValue = "CA"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushCountryOfOrigin = true),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactly("madeInCountry")
    }

    @Test
    fun `respects the field scope even when the setting is enabled and the field changed`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
            PropertyChange.Scalar(DbPosProduct::description, oldValue = "Old Description", newValue = "New Description"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushDescriptions = true),
            fields = setOf(ContentSyncField.DESCRIPTION),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactly("description")
    }

    @Test
    fun `includes fields when pushAllContent is true regardless of changeSet`() {
        val request = buildRequest(
            changeSet = null,
            pushAllContent = true,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
        )

        assertThat(request.product!!.updateMask!!.paths).containsExactly("name")
    }

    @Test
    fun `throws SkipJobException when no fields end up in the update mask`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        assertThatThrownBy {
            buildRequest(
                changeSet = changeSet,
                contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
                fields = setOf(ContentSyncField.DESCRIPTION),
            )
        }
            .isInstanceOf(SkipJobException::class.java)
            .hasMessage("No content fields to push after applying field scope")
    }

    @Test
    fun `includes brandCode in the option mask when sku changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("brandCode")
    }

    @Test
    fun `includes gtin in the option mask when upc changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::upc, oldValue = "111111111111", newValue = "222222222222"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushUpc = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("gtin")
    }

    @Test
    fun `excludes gtin from the option mask when the upc is an invalid gtin`() {
        val optionChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(DbPosProductOption::upc, oldValue = "111111111111", newValue = "123")
        }
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name")
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(updated = mapOf(posOptionId to optionChangeSet)),
            )
        }

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushUpc = true),
            shouldSyncOptionLevelFields = true,
            invalidGtinsByProductOptionToken = mapOf(
                optionToken to ShopifyGtinConversion.Invalid(
                    rawUpc = "123",
                    validationError = GlobalTradeItemNumber.ValidationError.INCORRECT_LENGTH,
                ),
            ),
        )

        // The option still has no other content changes, so with gtin excluded the option mask is empty
        // and the option itself is dropped from the request entirely.
        assertThat(request.product!!.options).isEmpty()
        assertThat(request.product!!.updateMask!!.paths).containsExactly("name")
    }

    @Test
    fun `includes tariffCode when harmonized system code changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::harmonized_system_code, oldValue = "1234.56", newValue = "7890.12"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushHarmonizedSystemCode = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("tariffCode")
    }

    @Test
    fun `includes measurements when mass changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::mass, oldValue = 1.0, newValue = 2.5),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("measurements")
    }

    @Test
    fun `includes measurements when mass unit changed and enabled`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::mass_unit, oldValue = "GRAMS", newValue = "KILOGRAMS"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("measurements")
    }

    @Test
    fun `excludes measurements but keeps other option fields when the option is missing on Faire`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
            PropertyChange.Scalar(DbPosProductOption::mass, oldValue = 1.0, newValue = 2.0),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true, pushWeight = true),
            shouldSyncOptionLevelFields = true,
            existingFaireMeasurementsByOptionToken = mapOf(),
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("brandCode")
    }

    @Test
    fun `excludes the option entirely when weight is its only field and it is missing on Faire`() {
        val request = buildRequest(
            changeSet = null,
            pushAllContent = true,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushWeight = true),
            shouldSyncOptionLevelFields = true,
            existingFaireMeasurementsByOptionToken = mapOf(),
        )

        assertThat(request.product!!.options).isEmpty()
        assertThat(request.product!!.updateMask!!.paths).containsExactly("name")
    }

    @Test
    fun `shouldPushWeight is true for pushAllContent when weight is enabled and in scope`() {
        val result = calculator.shouldPushWeight(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true),
            fields = setOf(ContentSyncField.WEIGHT),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `shouldPushWeight is false when weight is outside the field scope`() {
        val result = calculator.shouldPushWeight(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true, pushSku = true),
            fields = setOf(ContentSyncField.SKU),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldPushWeight is false when weight sync is disabled`() {
        val result = calculator.shouldPushWeight(
            pushAllContent = true,
            changeSet = null,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            fields = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldPushWeight is false when only non-weight option fields changed`() {
        val result = calculator.shouldPushWeight(
            pushAllContent = false,
            changeSet = optionsChangeSet(
                PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
            ),
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true, pushWeight = true),
            fields = null,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `shouldPushWeight is true when mass unit changed`() {
        val result = calculator.shouldPushWeight(
            pushAllContent = false,
            changeSet = optionsChangeSet(
                PropertyChange.Scalar(DbPosProductOption::mass_unit, oldValue = "GRAMS", newValue = "KILOGRAMS"),
            ),
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushWeight = true),
            fields = null,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `excludes an option with no relevant changes when pushAllContent is false`() {
        val changeSet = productChangeSet(
            PropertyChange.Scalar(DbPosProduct::name, oldValue = "Old Name", newValue = "New Name"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushSku = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options).isEmpty()
    }

    @Test
    fun `includes an option with pushAllContent true even without any changeSet`() {
        val request = buildRequest(
            changeSet = null,
            pushAllContent = true,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.options.single().updateMask!!.paths).containsExactly("brandCode")
    }

    @Test
    fun `excludes an option that has no matching pos product option`() {
        val unmatchedOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        val request = buildRequest(
            changeSet = null,
            pushAllContent = true,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushSku = true),
            shouldSyncOptionLevelFields = true,
            productOptionTokenToPosOptionId = mapOf(),
            options = listOf(BrandProductOptionUpdate(token = unmatchedOptionToken.id)),
        )

        assertThat(request.product!!.options).isEmpty()
        assertThat(request.product!!.updateMask!!.paths).containsExactly("name")
    }

    @Test
    fun `adds the options path to the product update mask when any option has updates`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
            shouldSyncOptionLevelFields = true,
        )

        assertThat(request.product!!.updateMask!!.paths).contains("options")
    }

    @Test
    fun `does not build option masks when shouldSyncOptionLevelFields is false`() {
        val changeSet = optionsChangeSet(
            PropertyChange.Scalar(DbPosProductOption::sku, oldValue = "OLD-SKU", newValue = "NEW-SKU"),
        )

        val request = buildRequest(
            changeSet = changeSet,
            pushAllContent = true,
            contentSyncSettings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true, pushSku = true),
            shouldSyncOptionLevelFields = false,
        )

        assertThat(request.product!!.options).isEmpty()
        assertThat(request.product!!.updateMask!!.paths).doesNotContain("options")
    }

    private fun productChangeSet(vararg changes: PropertyChange): ChangeSet {
        return MutableChangeSet().apply {
            for (change in changes) { this += change }
        }
    }

    private fun optionsChangeSet(vararg optionChanges: PropertyChange): ChangeSet {
        val optionChangeSet = MutableChangeSet().apply {
            for (optionChange in optionChanges) { this += optionChange }
        }
        return MutableChangeSet().apply {
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(updated = mapOf(posOptionId to optionChangeSet)),
            )
        }
    }

    private fun buildRequest(
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        pushAllContent: Boolean = false,
        fields: Set<ContentSyncField>? = null,
        shouldSyncOptionLevelFields: Boolean = false,
        productOptionTokenToPosOptionId: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>> = mapOf(optionToken to posOptionId),
        invalidGtinsByProductOptionToken: Map<Token<PRODUCT_OPTION>, ShopifyGtinConversion.Invalid> = mapOf(),
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements> =
            mapOf(optionToken to Measurements()),
        options: List<BrandProductOptionUpdate> = listOf(BrandProductOptionUpdate(token = optionToken.id)),
    ) = calculator.buildUpdateRequest(
        brandLinkToken = brandLinkToken,
        brandProductUpdateWithoutFieldMask = BrandProductUpdate(
            token = productToken.id,
            options = options,
        ),
        productOptionTokenToPosOptionId = productOptionTokenToPosOptionId,
        invalidGtinsByProductOptionToken = invalidGtinsByProductOptionToken,
        existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
        shouldSyncOptionLevelFields = shouldSyncOptionLevelFields,
        pushAllContent = pushAllContent,
        changeSet = changeSet,
        contentSyncSettings = contentSyncSettings,
        fields = fields,
    )
}
