package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry

/**
 * Provides authorization for endpoints annotated with [CIAndPRBotAccess].
 *
 * Grants access to CI automation (FAIRE_CI) and PR bot services (pr-bot, slack-bot, github-bot, etc.).
 */
class SandboxServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CIAndPRBotAccess>(
                services = listOf("FAIRE_CI") + PRBotServiceAuthModule.BOT_SERVICES,
            ),
        )
    }
}
