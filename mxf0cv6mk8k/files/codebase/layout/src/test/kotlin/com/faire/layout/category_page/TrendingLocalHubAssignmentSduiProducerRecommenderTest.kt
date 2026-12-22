package com.faire.layout.category_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ViewLayoutPlacement
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class TrendingLocalHubAssignmentSduiProducerRecommenderTest {
    private val recommender = TrendingLocalHubAssignmentSduiProducerRecommender()

    @ParameterizedTest
    @ValueSource(strings = ["trending_products", "local"])
    fun `produces a no-op carrier when a hub C1 is viewed`(pathIdentifier: String) {
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = pathIdentifier))

        val data = recommender.produces(context)

        assertThat(data).isNotNull()
        assertThat(data!!.type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
        assertThat(data.recommenderClassName).isEqualTo(TrendingLocalHubAssignmentSduiProducerRecommender::class.simpleName)
    }

    @ParameterizedTest
    @ValueSource(strings = ["trending_products", "local"])
    fun `produces a no-op carrier for TOP placement`(pathIdentifier: String) {
        val context = newContext(
            CategoryPageLayoutRequest(pathIdentifier = pathIdentifier, viewLayoutPlacement = ViewLayoutPlacement.TOP),
        )

        assertThat(recommender.produces(context)).isNotNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["trending_products", "local"])
    fun `produces nothing for FPS placement`(pathIdentifier: String) {
        val context = newContext(
            CategoryPageLayoutRequest(pathIdentifier = pathIdentifier, viewLayoutPlacement = ViewLayoutPlacement.FPS),
        )

        assertThat(recommender.produces(context)).isNull()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "trending_products|home_living",
            "trending_products|home_living|candles",
            "local|women",
            "local|women|apparel",
            "home_living",
        ],
    )
    fun `produces nothing for descendant or unrelated paths`(pathIdentifier: String) {
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = pathIdentifier))

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when the request has no path identifier`() {
        val context = newContext(CategoryPageLayoutRequest())

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing without a retailer`() {
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = "local"), retailerToken = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `convert builds an invisible spacer that assigns the experiment setting on view`() {
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = "trending_products"))

        val components = recommender.convert(
            context = context,
            data = TrendingLocalHubAssignmentData(),
            batch = mockk<TileBatch>(),
        )

        val component = components.single()
        assertThat(component.spacerComponent).isNotNull()
        assertThat(component.loggingData?.componentName).isEqualTo("TRENDING_LOCAL_C2_C3_ASSIGNMENT")
        assertThat(component.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = "TRENDING_LOCAL_C2_C3_VISIBILITY_261117")),
        )
    }

    private fun newContext(
        request: CategoryPageLayoutRequest,
        retailerToken: Token<RETAILER>? = "ret_test".toToken(),
    ): TestLayoutCompilerContext {
        val context = TestLayoutCompilerContext(retailerTokenOptional = retailerToken)
        context.setRequest(request)
        return context
    }

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext()
}
