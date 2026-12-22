package com.faire.catalogs.products.backfill

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.products.backfill.CatalogsRepairProductOptionVariationsBackfill.Parameters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsRepairProductOptionVariationsBackfillParametersTest {
    @Test
    fun `accepts non-blank productTokens when includeAllProducts is false`() {
        assertThatCode {
            Parameters(productTokens = "p_token").requireExclusiveSelection()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts includeAllProducts without productTokens`() {
        assertThatCode {
            Parameters(includeAllProducts = true).requireExclusiveSelection()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects blank productTokens when includeAllProducts is false`() {
        assertThatThrownBy {
            Parameters().requireExclusiveSelection()
        }.isIllegalArgumentException(Parameters.SELECTION_REQUIRED_MESSAGE)
    }

    @Test
    fun `rejects productTokens together with includeAllProducts`() {
        assertThatThrownBy {
            Parameters(productTokens = "p_token", includeAllProducts = true).requireExclusiveSelection()
        }.isIllegalArgumentException(Parameters.SELECTION_REQUIRED_MESSAGE)
    }
}
