package com.faire.carts

import com.faire.proto.carts.CartItemV2

/** A cart item counts as selected unless it was explicitly unselected. */
internal fun CartItemV2.isSelected(): Boolean = selected != false
