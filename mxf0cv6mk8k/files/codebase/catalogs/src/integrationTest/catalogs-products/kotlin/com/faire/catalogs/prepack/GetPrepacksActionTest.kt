package com.faire.catalogs.prepack

import com.faire.api.isGrpcException
import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcNotFound
import com.faire.api.isStatus
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val BACKEND_CALLER = "backend"
private const val UNAUTHORIZED_CALLER = "carts"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class GetPrepacksActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
        FaireAuthModule(),
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var prepack1: ProductCollection
    private lateinit var prepack2: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester

        product = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .addVariations("Size", "XS", "S", "M", "L", "XL")
            .setUnitMultiplier(1L)
            .build(brand)

        val prePackAResult = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–XL")
            .setSizeVariations(mapOf("XS" to 0, "S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        prepack1 = prePackAResult.second

        val prePackBResult = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack B: XS–L")
            .setSizeVariations(mapOf("XS" to 1, "S" to 2, "M" to 2, "L" to 1, "XL" to 0))
            .build(brandUser)
        prepack2 = prePackBResult.second
    }

    @Test
    fun `fetching specific prepack returns only the requested one`() {
        val request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = product.token,
            prepackToken = prepack2.token,
        )
        val response = getPrepacks(request)

        assertThat(response.prepacks).hasSize(1)
        assertThat(response.prepacks.single().token).isEqualTo(prepack2.token)
    }

    @Test
    fun `fetching by product returns all for the product`() {
        val request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = product.token,
        )
        val response = getPrepacks(request)

        assertThat(response.prepacks).hasSize(2)
        assertThat(response.prepacks.map { it.token })
            .containsExactlyInAnyOrder(prepack1.token, prepack2.token)
    }

    @ParameterizedTest
    @ValueSource(strings = ["backend", "backend-worker", "shipping", "shipping-worker"])
    fun `allows backend and shipping services to call GetPrepacks`(callerService: String) {
        val request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = product.token,
        )

        val response = getPrepacks(request, callerService = callerService)

        assertThat(response.prepacks.map { it.token })
            .containsExactlyInAnyOrder(prepack1.token, prepack2.token)
    }

    @Test
    fun `rejects unauthorized service calling GetPrepacks`() {
        val request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = product.token,
        )

        assertThatThrownBy { getPrepacks(request, callerService = UNAUTHORIZED_CALLER) }
            .isGrpcException()
            .isStatus(GrpcStatus.PERMISSION_DENIED)
    }

    @Test
    fun `empty if specific prepack does not exist on product`() {
        val otherProduct = productBuilderProvider.get().build(brand)

        val request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = otherProduct.token,
            prepackToken = prepack1.token,
        )
        val response = getPrepacks(request)

        assertThat(response.prepacks).isEmpty()
    }

    @Test
    fun `request must be completely specified`() {
        var request = GetPrepacksRequest(
            productToken = product.token,
        )
        assertThatThrownBy { getPrepacks(request) }
            .isGrpcInvalidArgument()

        request = GetPrepacksRequest(
            brandToken = brand.token.id,
        )
        assertThatThrownBy { getPrepacks(request) }
            .isGrpcInvalidArgument()

        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().build(brand = otherBrand)
        request = GetPrepacksRequest(
            brandToken = brand.token.id,
            productToken = otherBrandProduct.token,
        )
        assertThatThrownBy { getPrepacks(request) }
            .isGrpcNotFound()
    }

    private fun getPrepacks(
        request: GetPrepacksRequest,
        callerService: String = BACKEND_CALLER,
    ): GetPrepacksResponse {
        val call = catalogsRPCServiceClient.GetPrepacks()
        call.requestMetadata = mapOf(InternalServicesUtils.SERVICE_HEADER to callerService)
        return call.executeBlocking(request)
    }
}
