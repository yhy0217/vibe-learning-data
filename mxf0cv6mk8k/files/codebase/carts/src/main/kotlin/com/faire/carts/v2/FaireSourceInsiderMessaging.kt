package com.faire.carts.v2

import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel

/** Bundled Insider messaging for the Faire Source cart surface; the [insiderLabel] is derived from the same
 * [InformationMessage] that would otherwise be shown as [insiderInformationMessage]. */
internal data class FaireSourceInsiderMessaging(
    val insiderInformationMessage: InformationMessage?,
    val insiderLabel: InsiderLabel?,
)
