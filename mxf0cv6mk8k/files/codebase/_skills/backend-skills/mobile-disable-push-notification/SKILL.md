---
name: mobile-disable-push-notification
description: Add configuration flags to disable mobile push notifications for handler classes. Use when the user asks to disable or gate a mobile push notification behind a feature flag.
paths:
  - backend/backend-*/**/*Notification*Handler*.kt
  - backend/backend-mobile/backend-mobile-settings/**/MobilePushNotificationSetting*.kt
metadata:
  id: 3ebca732-147e-45b7-8919-983f1f7cf083
  version: 3
  product_area: PUSH_NOTIFICATIONS
---

$ARGUMENTS

Before starting implementation, always confirm the following with the user:

1. **Handler class name(s)**: The exact name(s) of the `NotificationHandler` subclass(es) to update.
2. **Setting**: Should a new setting be created, or should an existing `MobilePushNotificationSetting` be reused?
   - If reusing an existing setting, confirm the exact constant name from `MobilePushNotificationSetting` at the call site
   - If creating a new one, the name will be derived from the handler's `PushNotificationType` enum value

Once confirmed, proceed with:

1. **Configure Setting (Skip if using existing setting)**

   If no existing setting was specified, create `ENABLE_{NOTIFICATION_TYPE}_PUSH_NOTIFICATIONS` setting in:
   `backend/backend-mobile/backend-mobile-settings/src/main/kotlin/com/faire/push_notifications/MobilePushNotificationSetting.kt`

   Derive `{NOTIFICATION_TYPE}` from the `PushNotificationType` enum value
   passed into the handler's `SendNowNotificationHandler` constructor.

   Follow this pattern:

   ```kotlin
   val ENABLE_{NOTIFICATION_TYPE}_PUSH_NOTIFICATIONS: ConfigurationSetting<Boolean, Unit> by configuration(
       identifierType = SettingIdentifierType.NoIdentifier,
       docs = """
           Feature toggle to enable/disable {NOTIFICATION_TYPE} push notifications. When disabled,
           {description of what happens when disabled}.
       """.trimIndent(),
       defaultValue = false,
       defaultTestValue = false,
       productArea = PUSH_NOTIFICATIONS,
   )
   ```

   And add configuration binding in:
   `backend/backend-mobile/backend-mobile-settings/src/settingsValues/kotlin/com/faire/push_notifications/MobilePushNotificationSettingConfigurationModule.kt`

   ```kotlin
   setting(MobilePushNotificationSetting.ENABLE_{NOTIFICATION_TYPE}_PUSH_NOTIFICATIONS) {
     staging { singleValue { false } }
     production { singleValue { false } }
   }
   ```

2. **Update Notification Handlers**

   For each handler class specified, modify to check the configuration flag:

   - Add import: `import com.faire.push_notifications.MobilePushNotificationSetting`
   - Add configuration check at the beginning of the `schedule` method,
     returning null silently without logging.
     Use the inherited `settings` property from the base `NotificationHandler` class:

   ```kotlin
   override fun schedule(
       session: ReadSession,
       dbRetailer: DbRetailer,
       schedulerTaskUniqueId: String,
   ): ScheduledNotificationData? {
     if (!settings.get(MobilePushNotificationSetting.{SETTING_NAME})) {
       return null
     }

     // existing logic continues...
   }
   ```

3. **Update Tests**

   For each handler's corresponding test file:

   - Add import: `import com.faire.push_notifications.MobilePushNotificationSetting`
   - Enable the setting in the `@Before` setup method:

   ```kotlin
   @Before
   fun setup() {
     // existing setup...
     settingsMutator.writeSingleValue(MobilePushNotificationSetting.{SETTING_NAME}, true)
   }
   ```

   - Add test for disabled behavior:

   ```kotlin
   @Test
   @RunJobs
   fun `notification is not sent when feature gate is disabled`() {
     settingsMutator.writeSingleValue(MobilePushNotificationSetting.{SETTING_NAME}, false)
     // Setup test data (retailer, brands, etc.)

     val scheduledData = schedule(retailer)

     assertThat(scheduledData).isNull()
   }
   ```

4. **Verify Implementation**

   ```bash
   bazel build //backend/backend-mobile/...   # see run-bazel
   bazel test //backend/backend-mobile/... --test_filter=".*{HandlerClassName}Test"   # see run-bazel
   ```
