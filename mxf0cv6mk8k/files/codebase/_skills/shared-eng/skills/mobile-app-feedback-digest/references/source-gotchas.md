# Source gotchas

Three things that have already burned people building on `analytics.cx.tickets` and
`analytics.decagon.conversation`. Read this before touching Step 2, Step 4, or Step 5's queries
(`references/queries.md`).

## 1. `analytics.cx.tickets.ds` is a full-history snapshot, not an event date

One partition holds every ticket back to 2017 (~5.8M rows), refreshed daily. Filter `ds = <latest>`
**and** `created_at`. Treating `ds` as a date silently returns either nothing or all of history.

## 2. Bare keyword matching on Zendesk is ≈0% precision

Measured: of 25 retailer tickets matching `%the app%` / `%iphone%` / `%android%`, **≈0 were about the
mobile app**. Email signatures ("Sent from my iPhone", "Sent from Outlook for Android") and the word
"appl**ication**" dominate. That's why Step 5 carries negative filters and why every hit is a
_candidate to be scored_, never a finding. Do not relax the negative filters without re-measuring.

## 3. Decagon `user_device` is always web; guess platform from the prior 30 minutes instead

`metadata:user_device` is populated on ~100% of conversations and its value is **`web` for every
single one**; `widget_location` is always a `faire.com` URL. The in-app assistant is a webview, so
Decagon's own device metadata cannot tell app chats from web. **Never filter Decagon by
`user_device` (or `widget_location`) and call the result app feedback** — scoring on content is still
the only inclusion route.

A **best-guess** platform is available after sampling, without using that metadata. Join
`metadata:retailer_token` → `analytics.production.retailers.token` →
`analytics.canonical.events.user_retailer_id`, restricted to the sampled tokens, in
`[created_at - 30m, created_at)`. Native platform is `app_os` when `app_identifier =
'com.faire.retailer'` (normalize `ios`/`android`/`ipados`); web is `app_identifier = 'web-retailer'`.
Count distinct `user_session_id` per platform. Fill `Platform` only when native sessions **strictly
outnumber** web sessions **and** one native OS has **more than half** of those native sessions.
Tied, mixed, web-primary, no token, or no session → leave untagged. A 24h window is too long: extra
web sessions flip native-majority rows to untagged. The guess is for insight `Platform` and footer
native counts only; it is not in-app-grade truth and must not change who gets scored.

Do not scan `kinesis.events` for this. It carries `retailer_token` + `app_os`, but a 7-day unfiltered
read is too large; the canonical-events path with a token allowlist is the one that fits the digest
window.

SQL: `references/queries.md` Step 4b.
