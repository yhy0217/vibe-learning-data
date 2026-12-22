// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

package com.faire.product.wire.response_filters

import com.faire.core.wire.WireFilterDisabler

/**
 * An extension of the [WireFilterDisabler] interface to support multiple implementations of this
 * disabler.
 */
internal interface ProductPageMiniShopWireFilterDisabler : WireFilterDisabler
