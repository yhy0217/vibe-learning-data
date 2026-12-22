package com.faire.misk.authentication

/**
 * Annotation to authenticate PR-Bot and related bot services (slack-bot, github-bot, cron-bot, jira-bot, mcp-bot)
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class PRBotAccess
