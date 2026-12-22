package com.faire.catalogs.products.actions

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getStyleGroupName
import com.faire.core.protos.getStyleName
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class InternalProductOptionsLocalizedDataApiTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `triple variation including size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("fabric", "wool"),
                    ProductVariation("fabric", "silk"),
                    ProductVariation("color", "firefly"),
                    ProductVariation("color", "periwinkle"),
                    ProductVariation("size", "xs"),
                    ProductVariation("size", "xl"),
                ),
            )
            .build(brand)

        val option = product.options.single { it.getStyleName() == "firefly, wool" && it.getStyleGroupName() == "xs" }

        val response = catalogsRPCServiceClient.GetProductOptionsLocalizedData().executeBlocking(
            InternalGetProductOptionsLocalizedDataRequest(
                productToken = product.token!!,
                productOptionTokens = listOf(option.token!!),
                version = 0,
            ),
        )

        val expected = listOf(
            InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.LocaleKeyVariationFieldsPair(
                localeKey = LocaleKey.GERMAN.toProto(),
                variationFields = InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.VariationFields(
                    styleName = "de:firefly, de:wool",
                    styleGroupName = "de:xs",
                ),
            ),
            InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.LocaleKeyVariationFieldsPair(
                localeKey = LocaleKey.ENGLISH.toProto(),
                variationFields = InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.VariationFields(
                    styleName = "firefly, wool",
                    styleGroupName = "xs",
                ),
            ),
            InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.LocaleKeyVariationFieldsPair(
                localeKey = LocaleKey.FRENCH.toProto(),
                variationFields = InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.VariationFields(
                    styleName = "fr:firefly, fr:wool",
                    styleGroupName = "fr:xs",
                ),
            ),
        )

        // referencing data from ProductOptionVariationFieldsByLocaleTest
        with(response) {
            assertThat(productOptionLocalizedData.getValue(option.token!!).variationFields)
                .containsExactlyInAnyOrderElementsOf(expected)
            assertThat(version).isEqualTo(0L)
        }

        // version mismatch, no response
        val noResponse = catalogsRPCServiceClient.GetProductOptionsLocalizedData().executeBlocking(
            InternalGetProductOptionsLocalizedDataRequest(
                productToken = product.token!!,
                productOptionTokens = listOf(option.token!!),
                version = 1,
            ),
        )
        with(noResponse) {
            assertThat(productOptionLocalizedData).isEmpty()
            assertThat(version).isNull()
        }

        // version not sent, return the current version
        val currentVersionResponse = catalogsRPCServiceClient.GetProductOptionsLocalizedData().executeBlocking(
            InternalGetProductOptionsLocalizedDataRequest(
                productToken = product.token!!,
                productOptionTokens = listOf(option.token!!),
            ),
        )

        with(currentVersionResponse) {
            assertThat(productOptionLocalizedData.getValue(option.token!!).variationFields)
                .containsExactlyInAnyOrderElementsOf(expected)
            assertThat(version).isEqualTo(0L)
        }
    }
}
