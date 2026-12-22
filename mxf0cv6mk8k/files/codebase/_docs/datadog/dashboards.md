# Datadog Dashboards Reference

These 4 dashboards are UI-managed in Datadog (not defined as Terraform JSON in `Faire/platform-configs`). Code-defined Datadog monitors and metric tag configs from `Faire/platform-configs` are already copied under `_repos/platform-configs/`.

| Dashboard | ID | URL |
| --- | --- | --- |
| Fulfillment Native Integration Dashboard | `hr7-3zc-u3e` | https://app.datadoghq.com/dashboard/hr7-3zc-u3e/fulfillment-native-integration |
| Events Dashboard | `gsu-das-xw4` | https://faire.datadoghq.com/dashboard/gsu-das-xw4/events |
| Kafka Event Streaming Dashboard | `haf-tpi-dj7` | https://faire.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming |
| SQS Job Queue Dashboard | `uaw-9e2-9py` | https://faire.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue |

## Exporting Dashboard JSON via Code

Once `DD_API_KEY` and `DD_APP_KEY` are exported in your shell, run:

```bash
for id in hr7-3zc-u3e gsu-das-xw4 haf-tpi-dj7 uaw-9e2-9py; do
  curl -fsSL "https://api.datadoghq.com/api/v1/dashboard/${id}" \
    -H "DD-API-KEY: ${DD_API_KEY}" \
    -H "DD-APPLICATION-KEY: ${DD_APP_KEY}" \
    -o "_docs/datadog/${id}.json"
done
```

Alternatively, open any dashboard in the browser and click **Settings (gear icon) → Export dashboard JSON**.
