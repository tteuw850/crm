# CRM Atlantic Drones - single-chat resumption audit
Date: 2026-11-30. Read-only project verification, followed by this new documentation artifact only.
Root: D:/CRM-Atlantic-Dev-20261130
Branch: dev/crm-single-chat-20261130
HEAD: 122620a435d1ba65be456c17461cedf83d69ce50
CodeBridge 2.0.12-prealpha, CBMCP/1 READY. Conventional PowerShell execution; no Multi Agents.

## Preserved baseline
Initial porcelain status: 46 modified, 3 deleted, 74 untracked entries. These are pre-existing changes; do not reset, stash, clean or discard them.
Both demo containers still running: crm-atlantic-demo-6fbe7b9a0630 and crm-atlantic-demo-9694b9d2202d.
Existing atlantic-crm-postgres healthy; no access or migration to its database.
Live smoke: backend http://127.0.0.1:8181/actuator/health HTTP 200; frontend http://localhost:3000/login HTTP 200; BFF GET http://localhost:3000/api/v1/auth/csrf HTTP 200. Only statuses recorded; no login, session creation or token output. Port 8081 is not the demo listener.
The running demo uses the target test classpath (Start-Demo.ps1, LocalCommercialDemo), so no Maven compile/clean was run against it.
Stack declarations: Java 21, Spring Boot 4.1.3, Next ^16.4.2, TypeScript ^6.0.3, PostgreSQL 17; no changes.

## Evidence recovery
All seven named regularization files inspected: REPORT.md, BLOCKERS-SUPPORT.md, V7-CAPABILITIES.csv (all 366 rows), V7-ATTENDANCE-PENDING.csv (24 rows), backup.json, restore-validation.json, SHA256.txt.
All 35 SHA256 entries verified against the current checkout. Nine regularization XML suites parsed: 68 tests, 0 failures/errors/skips.
Earlier operational-homologation BACKEND-FULL-SUITES.csv: 42 suites, 422 tests, 0 failures/errors/skips. Current target contains 48 XML suites summing to 426 tests, 0 failures/errors/skips; mixed-run artifacts, not a new full regression. Do not add these totals or claim a fresh test execution.
Existing demo.dump (95,283 bytes) independently hashed: 2E5193E778F8BC39C08484C30EEF1D561787C4F54085C6A711C816E6B08E264F.
Restore report records 32 tables, matched source counts, zero restored sessions, four ACTIVE demo identities and cleanup PASS. Restoration was not rerun.
Latest prior CodeBridge checkpoint was stale relative to the finalized homologation and regularization reports. RAG isolated CRM index: 2 documents, 61 chunks; both hits had SHA_MATCH but no branch/commit metadata and did not establish migration reservations. No reindex or publication.
Read relevant identity, auth, authorization, architecture, approved commercial decisions, operational gate and tests. Historical Git document search and prior-session recovery did not recover the original per-version reservation source. A102 M-ID groups explicitly are not Flyway versions. Do not promote candidate schema or earlier summaries to original approval.

## Phase 1 P0 - reconciliation
Only V1, V2 and V6 are in backend/src/main/resources/db/migration.
V1__identity_core.sql C50F18DDDAC2CB1C6A1FCEB0CF43D0570D6BB2F512AE0B902573A3C4E56EEFAE
V2__identity_links.sql 19A0CBE420F7863CFF2B30B7766CE7117548E2884E15E37CDC7D0E7E78F70CC3
V6__idempotency.sql 9C1A8C741CE20D56E2B3884D0E672DD7D928FC091F2D12D7AF6542228681CEA4
All three match approved recorded hashes. V6MigrationTest verifies only partial chain 1/2/6 in a disposable PG17 container, not operational completeness.
V3: blocked historically; teams/team_members/seller_profiles absent as official DDL. Lexical scan found 18/17/12 Java files referencing these respectively, including identity, customer, routing and commercial repositories. V3 and first Master command had previous tool security rejection documented in BLOCKERS-SUPPORT.md. Do not replay, rename, use another executor or workaround.
V4: reservation held; AuthSessionEntity and JdbcAuthRepository reference sessions. Preserve sequence.
V5: pending audit/bootstrap; JdbcIdentityAudit and JdbcRoutingTechnicalAudit reference audit_events; identity_bootstrap is required by the gate. No official DDL or bootstrap CLI verified.
V7: prepared matrix, not a seed. 366 unique capability/profile pairs; 91 codes per each of four human roles plus two technical rows. 24 explicit pending attendance pairs exactly match the pending CSV; no technical routing.due.* grant to humans. Keep pending and dependency-only entries out of operational grants.
V8: customers requires identity/team/portfolio schema reconciliation. V9: remains dependent on V8 and identity; exact original reservation source not recovered.
LocalOperationalDatabase requires db/operational-approved.sha256 BEFORE JDBC and verifies the pinned V1/V2/V6 hashes, all V1-V9 versions and exact resource set. Manifest absent. Default operational flags off, Flyway off, clean-disabled true, SQL init never. Do not synthesize manifest or enable operational startup.
Older OPERATIONAL-READINESS-20261130.md describes a prior snapshot with V1/V2 external only; current directory supersedes that factual snapshot, not its security constraints.

## Handoff and limitations
The received user instruction ends mid-sentence at 'Preservar integralmente V1, V2 e V6, incluindo'. No assumptions about omitted requirements.
No business code, migrations, contracts, grants, existing reports, database, demo container or versions changed. No commit/push/merge/deploy. No real provider, no scheduler activation. No fresh Maven regression; avoid touching the active demo classpath and target backup. Two read-only command attempts reported nonzero exit from no-match search/CSV aggregation; corrected by subsequent independent reads.
Next: recover original reservation evidence and complete user requirements; obtain supported resolution of prior V3/bootstrap blocks; review six pending attendance capabilities explicitly; then authorized schema work in a fresh isolated PG17 database, preserve V1/V2/V6 bytes and compare all original evidence before publishing any approved migration manifest. Keep operational gate closed until approved dependencies and bootstrap are independently verified.
