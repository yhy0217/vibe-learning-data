package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.web.NonMutatingForShopifyImpersonation
import com.faire.writemode.WriteMode
import misk.web.Delete
import misk.web.Patch
import misk.web.Post
import misk.web.Put
import kotlin.reflect.KFunction
import kotlin.reflect.full.hasAnnotation

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal object ShopifyImpersonationWriteGate {
    fun isMutatingFunction(function: KFunction<*>): Boolean {
        if (function.hasAnnotation<NonMutatingForShopifyImpersonation>()) {
            return false
        }

        return function.hasAnnotation<Post>()
            || function.hasAnnotation<Put>()
            || function.hasAnnotation<Patch>()
            || function.hasAnnotation<Delete>()
    }

    fun shouldBlock(impersonationWriteMode: WriteMode, isMutatingAction: Boolean): Boolean {
        return isMutatingAction && impersonationWriteMode != WriteMode.WRITE_MODE_RW
    }
}
