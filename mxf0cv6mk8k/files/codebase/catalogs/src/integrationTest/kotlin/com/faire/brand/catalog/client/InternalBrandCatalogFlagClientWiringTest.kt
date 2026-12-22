package com.faire.brand.catalog.client

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.admin.AdminComment
import com.faire.proto.brand.catalog.CreateBrandCatalogTrustAndSafetyFlagRequest
import com.faire.proto.data.BrandCatalogFlagRequest.Reason.MSRP_PRICING_INCORRECT
import com.google.inject.Injector
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Wiring test for the catalogs-side [InternalBrandCatalogFlagServiceApi] Retrofit client.
 * Boots the catalogs test app and exercises the [FakeInternalBrandCatalogFlagClientModule]
 * binding end-to-end. Lives in catalogs because `:backend:*` excludes `logback-classic`, which
 * misk's `LogLevelExtension` (loaded by `@MiskTest`) needs.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class InternalBrandCatalogFlagClientWiringTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var injector: Injector

    @Inject
    private lateinit var internalBrandCatalogFlagServiceApi: FakeInternalBrandCatalogFlagServiceApi

    @Test
    fun `fake module binds InternalBrandCatalogFlagServiceApi to the fake`() {
        val api = injector.getInstance(InternalBrandCatalogFlagServiceApi::class.java)

        assertThat(api).isInstanceOf(FakeInternalBrandCatalogFlagServiceApi::class.java)
    }

    @Test
    fun `fake records invocations and returns a success response`() {
        val request = CreateBrandCatalogTrustAndSafetyFlagRequest(
            brandToken = "BRND_123",
            flagReason = MSRP_PRICING_INCORRECT,
            flagComment = "#msrp_enforcement_appeal",
            adminCommentReason = AdminComment.Reason.PRICING_PARITY_VIOLATION,
            adminComment = "#msrp_enforcement_appeal on 3 price violations.",
        )

        internalBrandCatalogFlagServiceApi.flagTrustAndSafetyIssue(request).execute()

        assertThat(internalBrandCatalogFlagServiceApi.invocations).hasSize(1)
        assertThat(internalBrandCatalogFlagServiceApi.invocations.single().brandToken)
            .isEqualTo("BRND_123")
    }
}
