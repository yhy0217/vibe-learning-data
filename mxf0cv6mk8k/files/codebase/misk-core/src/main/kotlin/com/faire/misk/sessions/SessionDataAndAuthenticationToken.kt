package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.session.SessionData

/**
 * Data container for both the actual SessionData and the signed
 * authentication token (cookie/jwt) to possibly return to the client.
 */
class SessionDataAndAuthenticationToken(
    val sessionData: SessionData,
    val authenticationToken: RedactedString?,
)
