package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint.FAIRE_PUSH
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint.SHOPIFY_PULL
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.EnumSource.Mode.EXCLUDE

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportDlqFailurePointResolverTest {

    @ParameterizedTest
    @EnumSource(value = BrandCatalogImportState::class, names = ["CREATED", "STARTED", "PULLING_FROM_SHOPIFY"])
    fun `resolves states before the Faire push to SHOPIFY_PULL`(state: BrandCatalogImportState) {
        assertThat(BrandCatalogImportDlqFailurePointResolver.resolve(state)).isEqualTo(SHOPIFY_PULL)
    }

    @ParameterizedTest
    @EnumSource(value = BrandCatalogImportState::class, names = ["PULLED_FROM_SHOPIFY", "PUSHING_TO_FAIRE"])
    fun `resolves states during the Faire push to FAIRE_PUSH`(state: BrandCatalogImportState) {
        assertThat(BrandCatalogImportDlqFailurePointResolver.resolve(state)).isEqualTo(FAIRE_PUSH)
    }

    @ParameterizedTest
    @EnumSource(
        value = BrandCatalogImportState::class,
        names = ["CREATED", "STARTED", "PULLING_FROM_SHOPIFY", "PULLED_FROM_SHOPIFY", "PUSHING_TO_FAIRE"],
        mode = EXCLUDE,
    )
    fun `resolves terminal and retry states to null`(state: BrandCatalogImportState) {
        assertThat(BrandCatalogImportDlqFailurePointResolver.resolve(state)).isNull()
    }
}
