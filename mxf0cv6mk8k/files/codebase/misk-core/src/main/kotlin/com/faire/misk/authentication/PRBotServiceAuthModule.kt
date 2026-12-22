package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import misk.security.authz.AccessAnnotationEntry

/**
 * Provides PR-Bot and related bot services authorization through annotations.
 */
class PRBotServiceAuthModule : KAbstractModule() {
    override fun configure() {
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<PRBotAccess>(services = BOT_SERVICES),
        )
    }

    companion object {
        val BOT_SERVICES = listOf(
            "cron-bot",
            "github-bot",
            "jira-bot",
            "mcp-bot",
            "pr-bot",
            "slack-bot",
        )
    }
}
