package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.service.IndexedProductBuilder
import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType.TEXT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.TaxonomyType
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductBuilderTest {
    private val builder = IndexedProductBuilder()

    @Test
    fun `build maps core fields from wire proto and sidecar`() {
        val product = newProduct()
        val supplemental = newSupplementalData()

        val indexed = builder.build(product, supplemental)

        assertThat(indexed.token).isEqualTo("p_product_1")
        assertThat(indexed.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(indexed.state).isEqualTo(FOR_SALE)
        assertThat(indexed.brandToken).isEqualTo("b_brand_1")
        assertThat(indexed.productCreatedAt).isEqualTo(1000L)
        assertThat(indexed.productUpdatedAt).isEqualTo(2000L)
        assertThat(indexed.expectedShipDate).isEqualTo(3000L)
        assertThat(indexed.name).isEqualTo("Untranslated Product Name")
        assertThat(indexed.taxonomyTypeToken).isEqualTo("tt_taxonomy_1")
        assertThat(indexed.backorderable).isTrue()
        assertThat(indexed.preorderable).isTrue()
        assertThat(indexed.allowSalesWhenOutOfStock).isTrue()
        assertThat(indexed.perStyleMinOrderQuantityV2).isEqualTo(6L)
        assertThat(indexed.hasActiveCustomizations).isTrue()
    }

    @Test
    fun `build fills non-core fields with deterministic defaults`() {
        val indexed = builder.build(newProduct(), newSupplementalData())

        assertThat(indexed.webBridgeImportJobToken).isNull()
        assertThat(indexed.brandProductTags).isEmpty()
        assertThat(indexed.inventoryStatus).isNull()
        assertThat(indexed.isSellingFast).isFalse()
        assertThat(indexed.listingQualityIssues).isEmpty()
        assertThat(indexed.listingQualityRecommendations).isEmpty()
        assertThat(indexed.isBrandBestseller).isFalse()
        assertThat(indexed.productBasedCollectionTokens).isEmpty()
    }

    @Test
    fun `build maps option fields from sidecar untranslated names`() {
        val product = newProduct()
        val supplemental = newSupplementalData()

        val indexed = builder.build(product, supplemental)

        assertThat(indexed.options).hasSize(2)

        val optionA = indexed.options.single { it.token == "po_option_a" }
        assertThat(optionA.name).isEqualTo("Small / Red")
        assertThat(optionA.sku).isEqualTo("SKU-A")
        assertThat(optionA.expectedShipDate).isEqualTo(4000L)
        assertThat(optionA.expectedShipWindowDays).isEqualTo(7)
        assertThat(optionA.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name)

        val optionB = indexed.options.single { it.token == "po_option_b" }
        assertThat(optionB.name).isEqualTo("Large / Blue")
        assertThat(optionB.sku).isNull()
    }

    @Test
    fun `build computes inventory quantities from sidecar`() {
        val supplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(
                "po_a".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "A",
                    onHandQuantity = Quantity.get(10),
                    availableQuantity = Quantity.get(8),
                ),
                "po_b".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "B",
                    onHandQuantity = Quantity.get(5),
                    availableQuantity = Quantity.get(3),
                ),
            ),
            isSearchable = true,
        )

        val indexed = builder.build(minimalProduct(), supplemental)

        assertThat(indexed.totalOnHandQuantity).isEqualTo(15L)
        assertThat(indexed.totalAvailableQuantity).isEqualTo(11L)
    }

    @Test
    fun `build returns null quantities when all options are untracked`() {
        val supplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(
                "po_a".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "A",
                    onHandQuantity = InventoryQuantity.Untracked,
                    availableQuantity = InventoryQuantity.Untracked,
                ),
            ),
            isSearchable = true,
        )

        val indexed = builder.build(minimalProduct(), supplemental)

        assertThat(indexed.totalOnHandQuantity).isNull()
        assertThat(indexed.totalAvailableQuantity).isNull()
    }

    @Test
    fun `build sums tracked quantities and treats untracked as zero`() {
        val supplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(
                "po_a".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "A",
                    onHandQuantity = Quantity.get(10),
                    availableQuantity = Quantity.get(8),
                ),
                "po_b".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "B",
                    onHandQuantity = InventoryQuantity.Untracked,
                    availableQuantity = InventoryQuantity.Untracked,
                ),
            ),
            isSearchable = true,
        )

        val indexed = builder.build(minimalProduct(), supplemental)

        assertThat(indexed.totalOnHandQuantity).isEqualTo(10L)
        assertThat(indexed.totalAvailableQuantity).isEqualTo(8L)
    }

    @Test
    fun `build handles product with no options`() {
        val supplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Empty",
            optionData = mapOf(),
            isSearchable = true,
        )

        val indexed = builder.build(minimalProduct(), supplemental)

        assertThat(indexed.options).isEmpty()
        assertThat(indexed.totalOnHandQuantity).isNull()
        assertThat(indexed.totalAvailableQuantity).isNull()
    }

    @Test
    fun `build derives hasActiveCustomizations from customization active flag`() {
        val productWithInactiveOnly = minimalProduct().copy(
            customizations = listOf(ProductCustomization(type = TEXT, active = false)),
        )
        val productWithActive = minimalProduct().copy(
            customizations = listOf(
                ProductCustomization(type = TEXT, active = false),
                ProductCustomization(type = TEXT, active = true),
            ),
        )
        val emptySupplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(),
            isSearchable = true,
        )

        assertThat(builder.build(productWithInactiveOnly, emptySupplemental).hasActiveCustomizations).isFalse()
        assertThat(builder.build(productWithActive, emptySupplemental).hasActiveCustomizations).isTrue()
    }

    @Test
    fun `build derives hasPreorderOption from option orderability type`() {
        val supplemental = newSupplementalData()
        val immediateProduct = newProduct().copy(preorderable = false)
        val preorderProduct = immediateProduct.copy(
            options = immediateProduct.options.mapIndexed { index, option ->
                if (index == 0) option.copy(orderabilityType = ProductOption.OrderabilityType.PREORDER) else option
            },
        )

        assertThat(builder.build(immediateProduct, supplemental).hasPreorderOption).isFalse()
        with(builder.build(preorderProduct, supplemental)) {
            assertThat(preorderable).isFalse()
            assertThat(hasPreorderOption).isTrue()
        }
    }

    @Test
    fun `build fails loudly when option is missing from sidecar`() {
        val product = minimalProduct().copy(
            options = listOf(
                ProductOption(
                    token = "po_orphan",
                    displayName = "Fallback Name",
                    brandCode = "SKU-X",
                ),
            ),
        )
        val supplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(),
            isSearchable = true,
        )

        assertThatThrownBy { builder.build(product, supplemental) }
            .isInstanceOf(NoSuchElementException::class.java)
    }

    @Test
    fun `build rounds sub-second timestamps to the persisted whole second half up`() {
        val emptySupplemental = SearchIndexSupplementalData(
            untranslatedProductName = "Test",
            optionData = mapOf(),
            isSearchable = true,
        )

        val roundedUp = builder.build(
            minimalProduct().copy(createdAt = 1687L, updatedAt = 2500L),
            emptySupplemental,
        )
        assertThat(roundedUp.productCreatedAt).isEqualTo(2000L)
        assertThat(roundedUp.productUpdatedAt).isEqualTo(3000L)

        val roundedDown = builder.build(
            minimalProduct().copy(createdAt = 4123L, updatedAt = 2499L),
            emptySupplemental,
        )
        assertThat(roundedDown.productCreatedAt).isEqualTo(4000L)
        assertThat(roundedDown.productUpdatedAt).isEqualTo(2000L)
    }

    private fun newProduct(): Product = Product(
        token = "p_product_1",
        lifecycleState = PUBLISHED,
        state = FOR_SALE,
        brandToken = "b_brand_1",
        createdAt = 1000L,
        updatedAt = 2000L,
        expectedShipDate = 3000L,
        taxonomyType = TaxonomyType(token = "tt_taxonomy_1"),
        backorderedUntilDate = 5000L,
        preorderable = true,
        allowSalesWhenOutOfStock = true,
        perStyleMinOrderQuantity = 6L,
        customizations = listOf(ProductCustomization(type = TEXT, active = true)),
        options = listOf(
            ProductOption(
                token = "po_option_a",
                displayName = "Localized A",
                brandCode = "SKU-A",
                expectedShipDate = 4000L,
                expectedShipWindowDays = 7L,
            ),
            ProductOption(
                token = "po_option_b",
                displayName = "Localized B",
            ),
        ),
    )

    private fun newSupplementalData(): SearchIndexSupplementalData = SearchIndexSupplementalData(
        untranslatedProductName = "Untranslated Product Name",
        optionData = mapOf(
            "po_option_a".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                untranslatedName = "Small / Red",
                onHandQuantity = Quantity.get(10),
                availableQuantity = Quantity.get(8),
            ),
            "po_option_b".toToken<PRODUCT_OPTION>() to SearchIndexSupplementalData.OptionData(
                untranslatedName = "Large / Blue",
                onHandQuantity = InventoryQuantity.Untracked,
                availableQuantity = InventoryQuantity.Untracked,
            ),
        ),
        isSearchable = true,
    )

    private fun minimalProduct(): Product = Product(
        token = "p_minimal",
        lifecycleState = PUBLISHED,
        state = FOR_SALE,
        brandToken = "b_brand",
        createdAt = 1000L,
        updatedAt = 2000L,
    )
}
