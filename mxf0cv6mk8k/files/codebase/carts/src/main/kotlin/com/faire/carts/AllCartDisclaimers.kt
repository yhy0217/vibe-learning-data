package com.faire.carts

import com.faire.proto.data.Disclaimer

internal data class AllCartDisclaimers(
    val fullCartDisclaimers: List<Disclaimer>,
    val checkoutDisclaimers: List<Disclaimer>,
)
