# Action templates

## `@Post` variant (caller supplies keys)

```kotlin
package com.faire.flare_host.dynamo

import com.faire.capabilities.AiToolsServiceAccountChecker
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.compass.proto.CompassPdpProductAspectsRequest
import com.faire.compass.proto.CompassPdpProductAspectsResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.flare_host.dynamo.CompassPdpProductAspectsDynamoBackedDataProvider.ProductAspectsRecord
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import com.faire.compass.proto.ProductAspectsRecord as ProductAspectsRecordProto

@TagProductArea(ProductArea.AI_TOOLS)
@Singleton
internal class CompassPdpProductAspectsAction @Inject constructor(
    private val provider: CompassPdpProductAspectsDynamoBackedDataProvider,
    private val aiToolsServiceAccountChecker: AiToolsServiceAccountChecker,
) : WebAction {
    @Post("/api/flare-host/dynamo/compass-pdp-product-aspects")
    @UserSession(allowedRoles = [UserRole.ALL])
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @EndpointPriority(priority = Priority.LOW)
    fun lookup(
        @RequestBody request: CompassPdpProductAspectsRequest,
    ): CompassPdpProductAspectsResponse {
        aiToolsServiceAccountChecker.requireAiTools()
        val keys = request.productTokens.map { it.toToken<PRODUCT>() }
        val results = provider.get(keys)
        return CompassPdpProductAspectsResponse(
            productAspects = results.entries.associate { (token, record) ->
                token.id to record.toProto()
            },
        )
    }

    private fun ProductAspectsRecord.toProto(): ProductAspectsRecordProto = ProductAspectsRecordProto(
        token = token.id,
        c1Category = c1Category,
        oneLineSummary = oneLineSummary,
        aspects = aspects.orEmpty(),
        version = version,
    )
}
```

## No-parameter `@Get` variant (key derived from the session)

When the key comes from the session instead of the request, the action takes no arguments and
there is no request proto. Live example:
`flare-host/src/main/kotlin/com/faire/flare_host/dynamo/RetailerPreviouslyOrderedProductsAction.kt`.

```kotlin
@TagProductArea(ProductArea.AI_TOOLS)
@Singleton
internal class RetailerPreviouslyOrderedProductsAction @Inject constructor(
    private val provider: RetailerPreviouslyOrderedProductsDynamoBackedDataProvider,
    private val aiToolsServiceAccountChecker: AiToolsServiceAccountChecker,
) : WebAction {
    @Get("/api/flare-host/dynamo/retailer-previously-ordered-products")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_VIEW_OWN_REORDERS])
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @EndpointPriority(priority = Priority.LOW)
    @LogRequest
    fun lookup(): RetailerPreviouslyOrderedProductsResponse {
        val retailerToken = aiToolsServiceAccountChecker.requireAiToolsRetailerSession()
        val productTokens = provider.getProductTokens(retailerToken)
        return RetailerPreviouslyOrderedProductsResponse(productTokens = productTokens.map { it.id })
    }
}
```

Note `requireAiToolsRetailerSession` (not `requireAiTools`) — it returns the
delegated retailer token from the session, so the caller cannot name another retailer.
