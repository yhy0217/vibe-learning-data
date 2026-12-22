package com.faire.carts

import com.faire.carts.actions.AcknowledgeBrandCartNudgeShownAction
import com.faire.carts.actions.BatchUpdateCartItemSelectedAction
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.actions.CreateFaireSourceCartReviewAction
import com.faire.carts.actions.FilterBrandsInActiveCartAction
import com.faire.carts.actions.GetAbandonedBrandCartNudgeAction
import com.faire.carts.actions.GetAbandonedCartNudgeActionV3
import com.faire.carts.actions.GetBrandCartsAction
import com.faire.carts.actions.GetBrandsInCartAction
import com.faire.carts.actions.GetCartSummaryAction
import com.faire.carts.actions.GetCartTokenAction
import com.faire.carts.actions.GetCartV2Action
import com.faire.carts.actions.GetCheckoutSummaryAction
import com.faire.carts.actions.GetFaireSourceCartSummaryAction
import com.faire.carts.actions.GetItemInventoryAction
import com.faire.carts.actions.GetLeanCartAction
import com.faire.carts.actions.UpdateCartV2Action
import com.faire.carts.proto.GrpcCartsServiceClient
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.web.WebActionHandlerTester
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.actions.NotFoundAction
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsWebActionsTest {
    @MiskTestModule
    private val module = ReusableModules.combine(TestCartsAppModule(), WebActionHandlerTester.Module)

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @Test
    fun `API methods should go to the correct handlers`() {
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123"))
            .isEqualTo(GetCartV2Action::apiGetCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("PUT", "/api/v2/carts/c_123"))
            .isEqualTo(UpdateCartV2Action::apiUpdateCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("PATCH", "/api/v2/cart_items/selected"))
            .isEqualTo(BatchUpdateCartItemSelectedAction::apiBatchUpdateCartItemsSelected.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/abandoned-brand-cart-nudge"))
            .isEqualTo(GetAbandonedBrandCartNudgeAction::apiGetAbandonedBrandCartNudgeRequest.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v3/carts/c_123/abandoned-brand-cart-nudge"))
            .isEqualTo(GetAbandonedCartNudgeActionV3::apiGetAbandonedBrandCartNudgeV3.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/v2/carts/c_123/brand-cart-nudge-shown"))
            .isEqualTo(AcknowledgeBrandCartNudgeShownAction::apiAcknowledgeBrandCartNudgeShown.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/item-inventory"))
            .isEqualTo(GetItemInventoryAction::apiGetItemInventory.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/brands"))
            .isEqualTo(GetBrandsInCartAction::getBrandsInCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/brands/in-cart"))
            .isEqualTo(FilterBrandsInActiveCartAction::filterBrandsInActiveCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/brand-carts"))
            .isEqualTo(GetBrandCartsAction::getBrandCarts.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/cart/token"))
            .isEqualTo(GetCartTokenAction::getCartToken.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/summary"))
            .isEqualTo(GetCartSummaryAction::getCartSummary.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/checkout-summary"))
            .isEqualTo(GetCheckoutSummaryAction::getCheckoutSummary.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/v2/carts/faire-source-cart/summary"))
            .isEqualTo(GetFaireSourceCartSummaryAction::getFaireSourceCartSummary.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/v2/carts/faire-source-review"))
            .isEqualTo(CreateFaireSourceCartReviewAction::createFaireSourceCartReview.javaMethod)

        // Cart-token-scoped paths are still in backend.
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/v2/carts/c_123/summary"))
            .isEqualTo(NotFoundAction::notFound.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/checkout-summary"))
            .isEqualTo(NotFoundAction::notFound.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/fbf-benefits-cart"))
            .isEqualTo(NotFoundAction::notFound.javaMethod)
    }

    @Test
    fun `API methods support protobuf response type`() {
        val headers = Headers.headersOf(
            "Accept",
            APPLICATION_PROTOBUF,
        )

        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123", headers))
            .isEqualTo(GetCartV2Action::apiGetCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("PUT", "/api/v2/carts/c_123", headers))
            .isEqualTo(UpdateCartV2Action::apiUpdateCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/abandoned-brand-cart-nudge", headers))
            .isEqualTo(GetAbandonedBrandCartNudgeAction::apiGetAbandonedBrandCartNudgeRequest.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v3/carts/c_123/abandoned-brand-cart-nudge", headers))
            .isEqualTo(GetAbandonedCartNudgeActionV3::apiGetAbandonedBrandCartNudgeV3.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/v2/carts/c_123/brand-cart-nudge-shown", headers))
            .isEqualTo(AcknowledgeBrandCartNudgeShownAction::apiAcknowledgeBrandCartNudgeShown.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/item-inventory", headers))
            .isEqualTo(GetItemInventoryAction::apiGetItemInventory.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/c_123/brands", headers))
            .isEqualTo(GetBrandsInCartAction::getBrandsInCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/v2/carts/summary", headers))
            .isEqualTo(GetCartSummaryAction::getCartSummary.javaMethod)
    }

    @Test
    fun `GRPC methods go to their handlers`() {
        val grpcClient = GrpcCartsServiceClient(webActionHandlerTester.buildGrpcClient())

        assertThat(webActionHandlerTester.handlerFor(grpcClient.GetLeanCart()))
            .isEqualTo(GetLeanCartAction::GetLeanCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor(grpcClient.CreateCart()))
            .isEqualTo(CreateCartAction::CreateCart.javaMethod)
        assertThat(webActionHandlerTester.handlerFor(grpcClient.GetCartSummary()))
            .isEqualTo(GetCartSummaryAction::GetCartSummary.javaMethod)
        assertThat(webActionHandlerTester.handlerFor(grpcClient.GetFaireSourceCartSummary()))
            .isEqualTo(GetFaireSourceCartSummaryAction::GetFaireSourceCartSummary.javaMethod)
        assertThat(webActionHandlerTester.handlerFor(grpcClient.GetCheckoutSummary()))
            .isEqualTo(GetCheckoutSummaryAction::GetCheckoutSummary.javaMethod)
    }
}
