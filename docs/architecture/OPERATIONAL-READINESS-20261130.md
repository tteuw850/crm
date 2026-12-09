# Operational readiness ? 2026-11-30

Status: local homologation only. The existing demo uses test DDL; it is not an operational database. No Flyway migration was applied or numbered in this cycle.

## Persistence decision

The active branch contains no official migration files in backend/src/main/resources. V1 identity core and V2 identity links are preserved externally in the approved backup; their hashes are recorded in the homologation evidence. V3 is blocked; do not replay, renumber, replace, or infer its contents. V3?V9 reservations remain untouched. Do not infer individual reserved versions from candidate grouping M-ID-01..06.

The generated TABLE-MATRIX.csv lists every detected DDL table, including test-only adapters and the exact source paths. DDL-SOURCES.csv and JDBC-REFERENCES-RAW.csv are lexical inventories (raw SQL references include false positives); CONSTRAINT-SOURCES.txt preserves constraint/index statements for review. The JPA mappings and JDBC shapes are not interchangeable with these fixtures. In particular:

- users/roles/permissions/user_roles/role_permissions: approved V1/V2 backup, not integrated in branch. V2 partial unique active role by user and active role-permission by pair.
- teams/team_members/seller_profiles/sessions/audit_events/idempotency_records: shared prerequisites; test-only shapes. Enforce exactly one active team for each seller, not just unique team/user pair. Audit append-only and separate least-privilege grants. Session hash, expiry, revocation and authz version must match JPA validation.
- identity_bootstrap: documented candidate singleton, no executable implementation verified. Requires one-shot marker, last-Master protection, protected password input, Argon2id, explicit grants and atomic audit; no HTTP bootstrap or seeded password.
- customers/customer_favorites/customer_history: full customer fixture differs from commercial HTTP fixture; reconcile portfolio dedup with lead import and reassignment.
- leads/importcsv_rows/importcsv_portfolio_rows: historic importer ledger vs approved portfolio ledger; reconcile canonical normalization, shared uniqueness and locking across customer/lead writers. No real origin mapping.
- opportunities/opportunity_stage_history/tasks/task_history: FK customer/lead/team/assignee, optimistic versions, terminal outcome constraints, scoped indexes, receipt and audit atomicity.
- commercial_visits/commercial_visit_history: half-open interval and GiST exclusion on active scheduled seller/time, btree_gist extension permission only for migration account; enforce same portfolio and consistent FK.
- aftersales_cases/aftersales_history: confirmed sale and customer relationship, real sale port unavailable; synthetic_confirmed_sales and synthetic_sales laboratory only. Never promote simulated registry to operational sales.
- commercial_campaigns/commercial_campaign_teams/commercial_campaign_opportunities: explicit audience and unique link. Legacy campaigns/campaign_leads candidate is incompatible with approved audience shape; do not activate both.
- internal_notices/internal_notice_teams: scoped audience, validity check, unique actor/command.
- channels/channel_teams/channel_identities/conversations/conversation_episodes/conversation_events/messages/message_events/message_inbound_keys/attachments: separate fixtures require reconciliation with actual A204/A205/A209. No real provider.
- routing_cursors/routing_cycles/routing_attempts/routing_attempt_clocks/routing_alerts/routing_calendar_settings: HTTP fixture contains minimal cycles/alerts; full routing fixture has FK, due index, one active attempt, expiry bound, clock checkpoints. Do not use minimal HTTP DDL as deployment schema.
- equipment/proposals/proposal_items/proposal_revisions/proposal_history: candidate domains and schemas only; no new feature scope.
- *_test_* / test_receipts / equipment_receipts: inspect individually; test doubles are never migrations by default.

## Operational development gate

Current application excludes DataSourceAutoConfiguration; default Flyway=false, clean-disabled=true, SQL init never, ddl-auto none. ResourceSecurityConfig creates JPA validate for identity/auth when API enabled, requires externally supplied DataSource and separate keys. BFF requires exact loopback URL/origin; do not expose it externally. The prior LocalCommercialDemo is the verified disposable startup mechanism (Spring real auth, generated password, temporary PG, synthetic adapters), not operational profile. Stop via scripts/demo/Stop-Demo.ps1 under the same Windows privilege level as the starter.

A prospective local-operational profile is intentionally a fail-closed configuration template. It must not use the existing application-dev.yml fallback pointing to port 5434. No defaults for database credentials, origin keys or Master password. Database endpoint must be a new isolated local database; separate migration role and app role with no DDL; no Flyway clean, no auto SQL init. Do not wire it to test schema or set feature flags automatically. Real startup remains blocked until the reserved migrations and catalog/bootstrap are authorized. Docker template only creates a new local PG with dynamic loopback port and required external secrets. No database is started by this document.

## Authorization and startup

Catalog ceiling is not a grant. Seed only reviewed exact role/capability pairs, no wildcard, no implicit Master grants. Preserve role and team isolation, invalidate sessions when grants change. Initial Master must be explicitly provisioned once after approved schema/catalog, not via LocalCommercialDemo or fixture. Keep worker, provider, legacy campaign and external integrations disabled. Synthetic sales adapter only local laboratory loopback. Health must not disclose DB URLs, tokens or details; readiness only after migration validation and authenticated smoke. Dev startup sequence: verify branch/migration hashes; fresh dedicated container; authorized schema apply via separate role; validate schema; explicit one-time bootstrap; app with least-privilege credentials; BFF fixed origin; authenticated tests. At present stop before migration/bootstrap; use demo instead.

## Calendar capacity

1000 active cycles maximum per atomic calendar edit; query up to 1001 before writes. 1001 or more returns 409 CALENDAR_ACTIVE_CYCLE_LIMIT; no calendar revision, attempt clock, success receipt or success audit changes. No chunked partial success. Resolve backlog using a separately approved bounded maintenance procedure; do not enable scheduler. Active-cycle updates require actual FAKE domain evidence. Identity lock serializes cooperating calendar/assignment/response writers; no claim that unintegrated inbound/worker paths are operational.

## Work status

I-MVP-01: V1/V2 approved backup evidence; V3 blocked and remaining official DDL not integrated. I-MVP-02: composition/auth/receipt/audit local validated, real operational datasource/catalog/bootstrap blocked. I-MVP-03: BFF and commercial routes local, operational HTTPS and unintegrated inbox not complete. A209: historical candidate blocked; no new activity authorized to reproduce rejected operation. A313: historical inbox candidate outside current branch; no publication or worktree alteration. These statuses refer to previous verified handoffs, not a fresh Multi Agents state query.

