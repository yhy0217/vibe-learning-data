# E2E Culprit Finder Slack Channels

The single place the culprit-finder skills get a Slack channel ID from. Skills name a channel by its
key; read and post by the ID in this table, never by the channel name.

When a channel is renamed or replaced, change its row here and nothing else.

| Key                 | Channel ID    | Slack name                           | Use                                                  |
| ------------------- | ------------- | ------------------------------------ | ---------------------------------------------------- |
| `infra-escalation`  | `C02P92ME0J2` | `#dev-help` (formerly `#ci-help`)    | Escalating CI and E2E infrastructure problems        |
| `pagerduty-alerts`  | `C0CH16J26M6` | `#platform-validation-oncall-alerts` | PagerDuty incidents for E2E pipelines and sandboxes  |
| `e2e-notifications` | `C0CH62UQGNT` | `#e2e-notifications`                 | Fairey's main E2E regression and recovery posts      |
| `e2e-testing`       | `CH3KE9W73`   | `#e2e-testing`                       | E2E questions and Fairey's auto-revert announcements |
