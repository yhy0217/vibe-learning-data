# Identifiers and attribution

Backend rows and client events are separate streams. Identifiers are the only thing that lets
analysts and models reconstruct "this component was served here, seen there, clicked, and bought".
Every identifier below exists to support one specific join, so dropping one silently removes a
question the data can answer.

## Contents

- [Per-request: requestId / dataFetchId](#per-request-requestid--datafetchid)
- [Per-candidate: impressionId / dataFetchCandidateId](#per-candidate-impressionid--datafetchcandidateid)
- [Service hops: rootDataFetchId and serviceDataFetchId](#service-hops-rootdatafetchid-and-servicedatafetchid)
- [Pagination: resultSetId and cachedRequestId](#pagination-resultsetid-and-cachedrequestid)
- [Client-owned: surfaceViewId](#client-owned-surfaceviewid)
- [The witness object](#the-witness-object)

## Per-request: requestId / dataFetchId

One ID per backend fetch. The backend generates it — clients never send one — with
`ImpressionsRecorder.generateRequestId()` (or `generateRequestId()` imported from the companion). It
is written on the impression request row and on every impression row from that fetch, and returned to
the client in the response so the client's own events carry it and join back to what was served.

Initialize it once at the start of the HTTP request and propagate it to everything that serves that
request, rather than minting one per call site. Services differ in how they carry it — Search holds
it in a provider so call sites can read it without threading it through every signature. Generate a
new one only when this fetch is the root; reuse the one already flowing otherwise.

## Per-candidate: impressionId / dataFetchCandidateId

One ID per candidate. It appears as `impressionId` on the component sent to the client. On the
impression row the field name depends on the path: product rows carry it as
`ProductImpression.impressionId` (the `impression_id` column), brand rows as
`BrandImpression.dataFetchCandidateId`. All are the same concept seen from different streams.

This is what links a specific component to the click, add-to-cart, or follow that followed it, so
the ID must be on the component in the response _and_ in the recorded row, as the same value.
Neither recorder generates one for you, and where the ID comes from differs by path — the sub-skill
for your path says which call supplies it and what happens when it is missing.

**Generate the ID as early in the serving flow as you reasonably can**, at candidate generation
rather than after ranking. Assign one to every candidate, including candidates that ranking or
filtering later drops: those IDs are what let offline analysis join a candidate back to earlier logs
such as `elasticsearch_candidates`. Generating late breaks those joins.

What matters after that is that the ID stays attached to its candidate through ranking, slotting,
and enrichment, and that the value on the component in the response is the value recorded. So carry
it on the candidate object rather than positionally: an index-keyed map has to be re-keyed on every
filter or reorder, and a filter that forgets slides every ID onto the wrong product.

## Service hops: rootDataFetchId and serviceDataFetchId

When one client-facing fetch fans out into several downstream service calls — one layout request
issuing N search calls is the common example, but nothing limits this to those two services —
two IDs describe the shape. `rootDataFetchId` identifies the client-facing fetch; it is equivalent to
the historical `requestId` in CPI, not to whatever a given service calls its own request ID.
`serviceDataFetchId` identifies one service hop within that fetch. Together they let analysts see
where in the serving pipeline a candidate was added, reordered, or dropped. Pass them through
`storeImpressionRequest` when the fetch fans out to another service; leave them null for a
single-hop fetch. `ImpressionsRecorder.generateServiceRequestId()` mints hop-level IDs. Per-candidate provenance is
recorded alongside these, keyed by impression ID; the sub-skill names the argument.

## Pagination: resultSetId and cachedRequestId

These are related but not interchangeable.

- `cachedRequestId` — says the results came from the big-page cache, and carries the request ID of
  the cache-miss fetch that populated it. Null on a cache miss, non-null on a cache hit.
- `resultSetId` — identifies the paginated result set itself: an opaque hash of the per-hop
  downstream IDs backing the rendered page, computed by `ResultSetIdHasher`. Use it when a single
  result set is assembled from several downstream requests, or from several cache hits, because no
  single `cachedRequestId` identifies such a page.

## Client-owned: surfaceViewId

Groups every client event from one page view, so impressions and the clicks that follow can be
tied together even across several backend fetches. Clients generate and refresh it; the backend
only passes it through when a client sends it on a mutation request (see
`create-event-logging-mutation`). The backend never invents one.

## The witness object

`ImpressionsRecorder.RecordedImpressionRequest` is the return value of `storeImpressionRequest`, and
it carries the identifiers described above so the `record*` calls do not have to be handed them
separately. It exists so that recording candidates requires having recorded the request first — a
convention rather than a type-level guarantee, since the data class is public and constructible, so
obtain it from `storeImpressionRequest` and pass it along.

It is `null` when recording is legitimately skipped: no session, employee impersonation (unless
`SHOULD_RECORD_EMPLOYEE_IMPERSONATING_IMPRESSIONS` is on), or a perf dark read. Pass the null
through; the recorder handles it. It logs `Attempted to record product impressions without an
impression request.` when a caller records impressions with a null witness that should have been
non-null, which is the signal that the `storeImpressionRequest` call is missing or misplaced.
