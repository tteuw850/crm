# A324 - Notices REST/API and permissions proposal (not approved)
Sources: owner-approved APPROVED-MVP-ROUTING.md (Master may publish global/team notices; title/content/validity; expired not current; history retained), notices-candidate.md, API-CONTRACT.md, IDENTITY.md, EVENTS.md and NoticeService. This is a proposed extension, not a change to the approved global catalog or OpenAPI.

## Proposed capabilities
- notice.read: view current notices, scoped to active authorized team memberships; global notices visible only to approved readers.
- notice.publish: create notice; additionally require role MASTER and either notice.publish.global or notice.publish.team. A role name alone is not a grant.
- notice.publish.global: publish GLOBAL audience.
- notice.publish.team: publish TEAMS audience; every target must exist, be active and within approved publisher scope.
- notice.history.read: proposed separate historical read; not part of current service/API; grant and historical scope pending (recommend MASTER only initially).
No permission granted by this document. Supervisor/seller read is subject to explicit approval. No permission for edit/delete, external notifications or automatic publication.

## REST candidate /api/v1
GET /notices?limit=&cursor= : 200 {items,nextCursor}; each item {id,title,content,audience,validFrom,validUntil}; no publisher or other team identifiers. Only validFrom<=serverNow<validUntil and approved audience. Proposed default limit 20, max 100; cursor signed, opaque, bound to actor/authzVersion/active scope/limit and order; reauthorize before each request. Internal UUID cursor is not an HTTP cursor. No count across unauthorized teams.
POST /notices : 201 {id}; JSON {title,content,audience,teamIds,validFrom,validUntil}. audience GLOBAL requires empty teamIds; TEAMS requires nonempty unique IDs; no actor supplied by client; unknown properties and duplicates rejected. Candidate limits title 120, content 4000, targets 10; these match test limits but require approval. Plain text, not HTML; UI escapes content. UTC ISO-8601, max microsecond precision, validUntil>validFrom, no newly expired notices; future start allowed. UI displays America/Sao_Paulo and converts explicit timezone correctly. Start inclusive, end exclusive.
Idempotency-Key required (candidate UUID subset mapped to the existing per-actor internal command UUID; reconcile shared receipt/hash/route contract before controller); reauthorize global/team scope before replay; same command+body original result, divergent body 409. CSRF+Origin and session via A108/BFF same-origin, no browser tokens or raw credentials. 400 malformed, 401 invalid session, 403 unauthorized, 409 conflict, 429 rate limit, 503 dependency unavailable; Problem Details without sensitive information. Audit publication success atomically; denial/failure separately, no content in logs.
History retained but no GET history endpoint until history scope and retention approved. No edit/delete/send routes. Required: approved catalog, role matrix, allowlist, identity resolver, official DDL/FKs, signed cursor, A108 error and receipt composition. Controller/BFF/frontend not started because owner explicitly requested frontend only after contracts are approved.

## Frontend plan after approval
Screen /notices: current notices, loading/empty/error, no data on revoked grants; server-authorized list. Master publication form: GLOBAL/TEAMS conditional fields, only authorized team selector from approved API, plain text, local validity input with timezone preview, server validation, idempotency and CSRF. Do not infer capabilities from role or fabricate teams. Test 401/403, stale permission, scope, future/expired boundaries, duplicate submission, escape of HTML-like text, pagination and build/browser integration.


## Commercial approval 2026-11-30
Owner-approved commercial matrix and rules: see docs/contracts/commercial-approved-20261130.md. Earlier conflicting candidate scopes are superseded; no automatic grants or production activation.
