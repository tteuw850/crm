# A216 - Business calendar primitive (isolated)
Sources: owner-approved routing rules (APPROVED-MVP-ROUTING) and ATTENDANCE.
Implements Monday-Friday 08:00-18:00 in America/Sao_Paulo, configured holiday snapshot, no lunch pause, next opening, five business-minute deadline from an effective assignment and remaining business time. Opening inclusive and closing exclusive. No attempt may begin outside business hours.
Calendar inputs are trusted, immutable snapshots, not public configuration endpoints. No automatic assignments, attempt creation, timer persistence, worker, escalation, alerts, external messages, or operational activation. The full A216 depends on an approved A215 transaction adapter and durable attempt schema; concurrent response/expiry and calendar-change policy remain pending. A217 remains dependent on complete A216.


## Commercial approval 2026-11-30
Owner-approved commercial matrix and rules: see docs/contracts/commercial-approved-20261130.md. Earlier conflicting candidate scopes are superseded; no automatic grants or production activation.
