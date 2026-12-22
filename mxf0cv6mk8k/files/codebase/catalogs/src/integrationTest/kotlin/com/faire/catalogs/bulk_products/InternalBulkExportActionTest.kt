package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.ExternalServiceName.BRAZE
import com.faire.core.session.ExternalServiceName.WORKATO
import com.faire.misk.TestEndpointInvoker
import com.faire.product.ProductBuilder
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Response
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Workato Test Mug"
private const val WORKATO_SECRET = "secret-workato-token"
private const val BRAZE_SECRET = "secret-braze-token"
private const val EXTERNAL_SERVICE_HEADER = "X-IF-EXTERNAL-SERVICE"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InternalBulkExportActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        secretConfigVars.overrideSecret(BackendSecretConfigKey.WORKATO_WEBHOOK_SECRET, WORKATO_SECRET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    fun `workato downloads the brand catalog as an xlsx attachment`() {
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, true, brandUser.brandToken)
        productBuilderProvider.get().setName(PRODUCT_NAME).build(brandUser.brand)

        export("$WORKATO=$WORKATO_SECRET").use { response ->
            with(response) {
                assertThat(code).isEqualTo(200)
                assertThat(header("Content-Disposition")).isEqualTo("attachment; filename=\"faire-products.xlsx\"")
            }
            XSSFWorkbook(response.body.byteStream()).use { workbook ->
                val formatter = DataFormatter()
                val productSheetValues = workbook.getSheet("Products").flatMap { row ->
                    row.map { formatter.formatCellValue(it) }
                }
                assertThat(productSheetValues).contains(PRODUCT_NAME)
            }
        }
    }

    @Test
    fun `returns not found when workato bulk imports are disabled for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, false, brandUser.brandToken)

        export("$WORKATO=$WORKATO_SECRET").use { response ->
            assertThat(response.code).isEqualTo(404)
        }
    }

    @Test
    fun `rejects another external service even with valid credentials`() {
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, true, brandUser.brandToken)
        secretConfigVars.overrideSecret(BackendSecretConfigKey.BRAZE_API_WEBHOOK_SECRET, BRAZE_SECRET)

        export("$BRAZE=$BRAZE_SECRET").use { response ->
            assertThat(response.code).isEqualTo(403)
        }
    }

    private fun export(credentials: String): Response {
        return endpointInvoker.get(
            path = "/api/catalogs/internal/bulk-imports/brands/${brandUser.brandToken}/export",
            sessionHeaderValue = null,
            headers = httpHeadersOf(EXTERNAL_SERVICE_HEADER to credentials),
        )
    }
}
