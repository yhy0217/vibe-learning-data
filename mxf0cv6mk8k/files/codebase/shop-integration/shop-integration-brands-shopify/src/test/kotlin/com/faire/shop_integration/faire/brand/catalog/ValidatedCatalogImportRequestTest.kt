package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.isBadRequest
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.retailers.internal_service.DoesTaxonomyTypeExistResponse
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_SELECTION_TYPE_UNKNOWN
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val VALID_TAXONOMY_TYPE_TOKEN = "tt_valid"
private const val NON_EXISTENT_TAXONOMY_TYPE_TOKEN = "tt_non_existent"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ValidatedCatalogImportRequestTest {

    private val brandFaireInternalClient: BrandFaireInternalClient = mockk {
        every { doesTaxonomyTypeExist(VALID_TAXONOMY_TYPE_TOKEN) } returns
            DoesTaxonomyTypeExistResponse(doesTaxonomyTypeExist = true)
        every { doesTaxonomyTypeExist(NON_EXISTENT_TAXONOMY_TYPE_TOKEN) } returns
            DoesTaxonomyTypeExistResponse(doesTaxonomyTypeExist = false)
    }

    private val factory: ValidatedCatalogImportRequest.Factory = Guice.createInjector(
        object : KAbstractModule() {
            override fun configure() {
                bind<BrandFaireInternalClient>().toInstance(brandFaireInternalClient)
            }
        },
    ).getInstance(ValidatedCatalogImportRequest.Factory::class.java)

    @Test
    fun `throws error on invalid retail_price_conversion_setting`() {
        val request = validRequest(productSelectionType = PRODUCT_TAGS, productTags = listOf("tag"))

        assertThatThrownBy {
            factory.fromRequest(request.copy(retail_price_conversion_setting = null))
        }.isBadRequest("retail_price_conversion_setting must be specified")

        assertThatThrownBy {
            factory.fromRequest(
                request.copy(retail_price_conversion_setting = PriceConversionSetting(percentage = -420)),
            )
        }.isBadRequest("retail_price_conversion_setting.percentage must be positive")
    }

    @Test
    fun `throws error on invalid wholesale_price_conversion_setting`() {
        val request = validRequest(productSelectionType = PRODUCT_TAGS, productTags = listOf("tag"))

        assertThatThrownBy {
            factory.fromRequest(request.copy(wholesale_price_conversion_setting = null))
        }.isBadRequest("wholesale_price_conversion_setting must be specified")

        assertThatThrownBy {
            factory.fromRequest(
                request.copy(wholesale_price_conversion_setting = PriceConversionSetting(percentage = -420)),
            )
        }.isBadRequest("wholesale_price_conversion_setting.percentage must be positive")
    }

    @Test
    fun `throws error on non-existent taxonomy type token`() {
        val request = validRequest(
            productSelectionType = PRODUCT_TAGS,
            productTags = listOf("tag"),
            defaultTaxonomyTypeToken = NON_EXISTENT_TAXONOMY_TYPE_TOKEN,
        )

        assertThatThrownBy { factory.fromRequest(request) }.isBadRequest("Taxonomy type must exist")
    }

    @Test
    fun `resolves a valid taxonomy type token`() {
        val request = validRequest(
            productSelectionType = PRODUCT_TAGS,
            productTags = listOf("tag"),
            defaultTaxonomyTypeToken = VALID_TAXONOMY_TYPE_TOKEN,
        )

        val result = factory.fromRequest(request)

        assertThat(result.baseImportParameters.defaultTaxonomyTypeToken)
            .isEqualTo(VALID_TAXONOMY_TYPE_TOKEN.toToken<TAXONOMY_TYPE>())
    }

    @Test
    fun `throws error on non-positive default case size and allows case size of 1 or null`() {
        val request = validRequest(productSelectionType = PRODUCT_TAGS, productTags = listOf("tag"))

        assertThatThrownBy {
            factory.fromRequest(request.copy(default_case_size = 0))
        }.isBadRequest("Default case size must be positive integer")

        assertThat(factory.fromRequest(request.copy(default_case_size = null)).baseImportParameters.defaultCaseSize)
            .isNull()
        assertThat(factory.fromRequest(request.copy(default_case_size = 1)).baseImportParameters.defaultCaseSize)
            .isEqualTo(1)
    }

    @Test
    fun `rejects a default minimum order quantity outside 1 to the cap and allows null or a value in range`() {
        val request = validRequest(productSelectionType = PRODUCT_TAGS, productTags = listOf("tag"))
        val message = "Default minimum order quantity must be between 1 and ${ImportQuantityLimits.MAX_UNITS}"

        assertThatThrownBy {
            factory.fromRequest(request.copy(defaultMinOrderQuantity = 0))
        }.isBadRequest(message)
        assertThatThrownBy {
            factory.fromRequest(request.copy(defaultMinOrderQuantity = ImportQuantityLimits.MAX_UNITS + 1L))
        }.isBadRequest(message)

        assertThat(
            factory.fromRequest(request.copy(defaultMinOrderQuantity = null)).baseImportParameters.defaultMinOrderQuantity,
        ).isNull()
        assertThat(
            factory.fromRequest(
                request.copy(defaultMinOrderQuantity = ImportQuantityLimits.MAX_UNITS.toLong()),
            ).baseImportParameters.defaultMinOrderQuantity,
        ).isEqualTo(ImportQuantityLimits.MAX_UNITS.toLong())
    }

    @Test
    fun `throw error if productSelectionType is invalid`() {
        assertThatThrownBy {
            factory.fromRequest(
                BrandCatalogImport(
                    productSelectionType = null,
                    productCreationLifecycleState = DRAFT,
                    retail_price_conversion_setting = PriceConversionSetting(percentage = 50),
                    wholesale_price_conversion_setting = PriceConversionSetting(percentage = 50),
                ),
            )
        }.isBadRequest("Must specify product selection type")

        assertThatThrownBy {
            factory.fromRequest(
                validRequest(productSelectionType = PRODUCT_SELECTION_TYPE_UNKNOWN),
            )
        }.isBadRequest("Invalid catalog import product selection type PRODUCT_SELECTION_TYPE_UNKNOWN")
    }

    @Test
    fun `throw error if passing product ids or variant ids to PRODUCT_TAGS type import`() {
        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_TAGS,
                    productTags = listOf("tag"),
                    productIds = listOf("product_id"),
                ),
            )
        }.isBadRequest("Cannot import products for both tags and Ids")

        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_TAGS,
                    productTags = listOf("tag"),
                    productVariantIds = listOf("1"),
                ),
            )
        }.isBadRequest("Cannot import products for both tags and variant Ids")
    }

    @Test
    fun `throw error if passing product tags or variant ids to PRODUCT_IDS type import`() {
        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_IDS,
                    productTags = listOf("tag"),
                    productIds = listOf("product_id"),
                ),
            )
        }.isBadRequest("Cannot import products for both tags and Ids")

        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_IDS,
                    productIds = listOf("1"),
                    productVariantIds = listOf("12"),
                ),
            )
        }.isBadRequest("Cannot import products for both product Ids and variant Ids")
    }

    @Test
    fun `throw error if passing product tags or product ids to PRODUCT_VARIANT_IDS type import`() {
        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_VARIANT_IDS,
                    productVariantIds = listOf("1"),
                    productTags = listOf("tag"),
                ),
            )
        }.isBadRequest("Cannot import products for both variant Ids and tags")

        assertThatThrownBy {
            factory.fromRequest(
                validRequest(
                    productSelectionType = PRODUCT_VARIANT_IDS,
                    productVariantIds = listOf("1"),
                    productIds = listOf("product_id"),
                ),
            )
        }.isBadRequest("Cannot import products for both variant Ids and product Ids")
    }

    @Test
    fun `throw error if passing product_tags or product_ids or variant_ids to ALL_PRODUCTS type import`() {
        assertThatThrownBy {
            factory.fromRequest(validRequest(productSelectionType = ALL_PRODUCTS, productTags = listOf("tag")))
        }.isBadRequest("Cannot import products for product tags only")

        assertThatThrownBy {
            factory.fromRequest(validRequest(productSelectionType = ALL_PRODUCTS, productIds = listOf("product_id")))
        }.isBadRequest("Cannot import products for product Ids only")

        assertThatThrownBy {
            factory.fromRequest(validRequest(productSelectionType = ALL_PRODUCTS, productVariantIds = listOf("1")))
        }.isBadRequest("Cannot import products for both all products and variant Ids")
    }

    @Test
    fun `productCreationLifecycleState must be specified`() {
        assertThatThrownBy {
            factory.fromRequest(
                BrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = null),
            )
        }.isBadRequest("Must specify product creation lifecycle state")
    }

    @Test
    fun `does not limit the number of product ids that can be requested`() {
        val productIds = MutableList(101) { it.toString() }

        val result = factory.fromRequest(
            validRequest(productSelectionType = PRODUCT_IDS, productIds = productIds),
        ) as ValidatedCatalogImportRequest.ProductIds

        assertThat(result.productIds).hasSize(101)
    }

    private fun validRequest(
        productSelectionType: BrandCatalogImport.ProductSelectionType,
        productTags: List<String> = listOf(),
        productIds: List<String> = listOf(),
        productVariantIds: List<String> = listOf(),
        defaultTaxonomyTypeToken: String? = null,
    ): BrandCatalogImport {
        return BrandCatalogImport(
            productSelectionType = productSelectionType,
            productCreationLifecycleState = DRAFT,
            product_tags = productTags,
            productIds = productIds,
            productVariantIds = productVariantIds,
            retail_price_conversion_setting = PriceConversionSetting(percentage = 420),
            wholesale_price_conversion_setting = PriceConversionSetting(percentage = 80),
            default_taxonomy_type_token = defaultTaxonomyTypeToken,
        )
    }
}
