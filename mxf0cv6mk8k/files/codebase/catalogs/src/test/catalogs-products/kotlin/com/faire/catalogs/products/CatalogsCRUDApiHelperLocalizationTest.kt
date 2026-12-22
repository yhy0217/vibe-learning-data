package com.faire.catalogs.products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.catalogs.products.service.ProductCreateResult
import com.faire.catalogs.products.service.ProductUpdateResult
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocalizationKeyIndex
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.Localizer
import com.faire.persistence.Transactor
import com.faire.product.ProductBrandOwnershipResult
import com.faire.product.ProductCreationSource
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.LocalizationDataSetting
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_product"
private const val BRAND_TOKEN = "b_brand"

@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsCRUDApiHelperLocalizationTest {
    private val message = Product(token = PRODUCT_TOKEN, name = "first pass name")
    private val nonLocalized = Product(token = PRODUCT_TOKEN, name = "raw name")
    private val localized = Product(token = PRODUCT_TOKEN, name = "graph name")
    private val productWithPredictedTaxonomy = message.copy(taxonomyType = TaxonomyType(token = "tt_predicted"))
    private val searchIndexData = SearchIndexSupplementalData(
        untranslatedProductName = "",
        optionData = mapOf(),
        isSearchable = true,
    )
    private val source = ProductCreationSource(
        createdBy = null,
        createdByUserToken = null,
        createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
    ).toProto()
    private val index = ProductLocalizationKeyIndex(
        rootToken = PRODUCT_TOKEN.toToken<PRODUCT>(),
        entries = LocalizationKeyIndexEntries(stringIds = mapOf()),
    )

    private val localizerCalls = mutableListOf<Triple<Product, Product, LocalizationKeyIndex>>()
    private val productLocalizer = mockk<Localizer<Product>> {
        every { migratingLocalize(any(), any(), any()) } answers {
            localizerCalls += Triple(firstArg(), secondArg(), thirdArg())
            localized
        }
    }
    private val settings = mockk<Settings> {
        every { get(LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION) } returns true
    }
    private val productWriteService = mockk<ProductWriteService>()
    private val transactor = mockk<Transactor> {
        every { inTransaction() } returns false
    }
    private val productOwnershipChecker = mockk<ProductOwnershipChecker> {
        every { isProductOwnedByBrand(any(), any()) } returns ProductBrandOwnershipResult.OWNED_BY_BRAND
    }
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns null
    }
    private val helper = CatalogsCRUDApiHelper(
        productWriteService = productWriteService,
        transactor = transactor,
        productLifecycleStateService = mockk(),
        prepackManager = mockk(),
        prepackRequestValidator = mockk(),
        brandProductsSearchService = mockk(),
        productDetailConverter = mockk(),
        findEligibleProductApiHelper = mockk(),
        productLocalizer = productLocalizer,
        settings = settings,
        productOwnershipChecker = productOwnershipChecker,
        sessionDataProvider = sessionDataProvider,
        capabilitiesClient = mockk(),
    )

    @Test
    fun `a wired result returns the first pass product`() {
        assertThat(update(WireResult.Wired(message))).isEqualTo(message)
        assertThat(localizerCalls).isEmpty()
    }

    @Test
    fun `a dynamo localized result without an index returns the first pass product`() {
        val wireResult = WireResult.DynamoLocalized(
            message = message,
            nonLocalized = nonLocalized,
            localizationIndex = null,
        )

        assertThat(update(wireResult)).isEqualTo(message)
        assertThat(localizerCalls).isEmpty()
    }

    @Test
    fun `the first pass product is returned without localizing when the lookahead is disabled`() {
        every { settings.get(LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION) } returns false
        val wireResult = WireResult.DynamoLocalized(
            message = message,
            nonLocalized = nonLocalized,
            localizationIndex = index,
        )

        assertThat(update(wireResult)).isEqualTo(message)
        assertThat(localizerCalls).isEmpty()
    }

    @Test
    fun `an indexed dynamo localized result returns the localizer's product`() {
        val wireResult = WireResult.DynamoLocalized(
            message = message,
            nonLocalized = nonLocalized,
            localizationIndex = index,
        )

        assertThat(update(wireResult)).isEqualTo(localized)
        assertThat(localizerCalls).containsExactly(Triple(message, nonLocalized, index))
    }

    @Test
    fun `create returns the post-transaction product when the lookahead is disabled`() {
        every { settings.get(LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION) } returns false
        val wireResult = WireResult.DynamoLocalized(
            message = message,
            nonLocalized = nonLocalized,
            localizationIndex = index,
        )

        assertThat(create(product = productWithPredictedTaxonomy, wireResult = wireResult))
            .isEqualTo(productWithPredictedTaxonomy)
        assertThat(localizerCalls).isEmpty()
    }

    @Test
    fun `create localizes the post-transaction product`() {
        val wireResult = WireResult.DynamoLocalized(
            message = message,
            nonLocalized = nonLocalized,
            localizationIndex = index,
        )

        assertThat(create(product = productWithPredictedTaxonomy, wireResult = wireResult)).isEqualTo(localized)
        assertThat(localizerCalls).containsExactly(Triple(productWithPredictedTaxonomy, nonLocalized, index))
    }

    private fun update(wireResult: WireResult<Product>): Product {
        every { productWriteService.updateProductWithResult(any(), any(), any(), any()) } returns ProductUpdateResult(
            product = wireResult.message,
            wireResult = wireResult,
            searchIndexData = searchIndexData,
        )
        val request = UpdateProductRequest(
            product = BrandProductUpdate(token = PRODUCT_TOKEN, brandToken = BRAND_TOKEN),
            source = source,
        )
        return helper.updateProduct(request).product!!
    }

    private fun create(product: Product, wireResult: WireResult<Product>): Product {
        every { productWriteService.createProductWithResult(any(), any()) } returns ProductCreateResult(
            product = product,
            wireResult = wireResult,
            wasCreated = true,
            searchIndexData = searchIndexData,
        )
        val request = CreateProductRequest(
            product = BrandProductUpdate(brandToken = BRAND_TOKEN),
            source = source,
        )
        return helper.createProduct(request).product!!
    }
}
