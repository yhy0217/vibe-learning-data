package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.proto.GrpcCatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.jobqueue.JobRequiresOptInForTest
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
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class CatalogsGetProductOptionsLocalizedDataTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private val httpClient = OkHttpClient()

    private lateinit var brand: BrandEvent
    private lateinit var catalogsRPCServiceClient: GrpcCatalogsRPCServiceClient

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        catalogsRPCServiceClient = buildGrpcClient(httpClient)
    }

    @Test
    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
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

        with(
            catalogsRPCServiceClient.GetProductOptionsLocalizedData().executeBlocking(
                InternalGetProductOptionsLocalizedDataRequest(
                    productOptionTokens = listOf(option.token!!),
                    version = 0,
                ),
            ),
        ) {
            assertThat(productOptionLocalizedData.getValue(option.token!!).variationFields)
                .containsExactlyInAnyOrderElementsOf(expected)
            assertThat(version).isEqualTo(0L)
        }

        // version mismatch, no response
        with(
            catalogsRPCServiceClient.GetProductOptionsLocalizedData().executeBlocking(
                InternalGetProductOptionsLocalizedDataRequest(
                    productOptionTokens = listOf(option.token!!),
                    version = 1,
                ),
            ),
        ) {
            assertThat(productOptionLocalizedData).isEmpty()
            assertThat(version).isNull()
        }
    }

    private fun buildGrpcClient(httpClient: OkHttpClient): GrpcCatalogsRPCServiceClient =
        GrpcCatalogsRPCServiceClient(
            GrpcClient.Builder()
                .client(httpClient)
                .baseUrl(jettyService.httpServerUrl)
                .build(),
        )
}
