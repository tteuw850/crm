# CRM single-chat development cycle - 2026-11-30
Branch: dev/crm-single-chat-20261130
Baseline: 122620a435d1ba65be456c17461cedf83d69ce50
Scope: owner-authorized conventional CodeBridge; no Multi Agents, no commit, push, merge or deploy.
## Deliverables
- A215: routing selection engine, portfolio priority, explicit roster/cursor, active single team, seller eligibility, paused seller exclusion, personal channel scope, preservation of existing assignments. Manual and portfolio selection do not advance cursor (candidate). Channel state/permissions require trusted adapter; no transaction adapter or operational assignment.
- A220: deterministic FAKE Bling lookup, explicit synthetic customer mapping, latest qualifying purchase, duplicate and conflict handling, unavailable/unmapped/no-purchase distinction, read authorization before provider access, sanitized provider exceptions. No external network or credentials. Isolated adapter scope implemented; operational integration not approved.
- A324: isolated JDBC notices service, global/team audience, validity, retained historical rows, explicit MASTER publishing permission, scoped reads, command idempotency, concurrent duplicate protection and atomic audit rollback. PostgreSQL disposable schema only; no public endpoint, real grants or UI.
- A216: independent business calendar primitive (not formal task completion), five business minutes, Monday-Friday 08-18 Sao Paulo, holidays, pause/resume. No attempt persistence, three-attempt escalation or worker.
## Security and blockers
- A215: malformed channel metadata denied; snapshot copies channel teams. Future approved adapter must resolve/lock real authorization and enabled channel, persist roster/cursor and assignment atomically; no implicit role grants. A216 full implementation depends on A215, A217 on durable A216 and idempotent scheduling. No automatic closing.
- A320: A306/A118 published; opportunity.read absent from reviewed frontend capability catalog; stage-code mapping, transition policy, A108 allowlist and real policy adapter pending. No invented codes, metrics or permissions.
- A324: candidate caps/limits and audience policy, schema/identity FKs, real audit integration, frontend and HTTP contract pending.
- A220: complete for isolated simulation; real mapping, status qualification, synchronization and operational authorization pending.
- A323: A306/A322 published; task capabilities/catalog and real composition/allowlist pending. Do not map roles to grants.
- A312: A306/A114 published; import/lead capability recognition and production policy pending. Do not bypass preview, idempotency or explicit scoped grants.
- A326: A109 published; no dedicated visits contract found in tracked docs/contracts; define model, visibility, permitted actions before activation.
- A328: A306/A121 published; SaleReference adapter and aftersales capabilities/allowlist, schema and policy pending.
- A332: A306/A123 published; campaign capabilities/allowlist, attribution/metric policy and production composition pending. No external sends or broadcast.
- Previously rejected operations in I-MVP-01 V3-V9, A209 and A313 remain untouched.
- Initial A324 write call timed out without execution ID; confirmed no files written before proceeding with individually scoped writes. No explicit operation rejection bypassed.
## Test evidence
Final targeted Maven execution: BUILD SUCCESS; 67 tests, 0 failures, 0 errors, 0 skipped. 50 new tests (13 routing, 12 calendar, 14 Bling, 11 notices), 17 existing regressions. Earlier cycles: 23, 31, 36, 65 passed; overlapping counts not additive. Full historical 327-test suite not rerun. No frontend build in this cycle.
Notice tests used postgres:17-alpine Testcontainers, database notice_a324_test, dynamic port 54198; test-only DDL, synthetic authorization and data. No operational database access. Warnings: existing deprecated API/unchecked varargs.
## Next
Review candidate contracts and decide authorization catalog/allowlists and schema reservations; implement A215 transaction adapter in an approved isolated schema, then attempts and worker; advance read-only frontend candidates when capability and API contracts are reconciled. No formal acceptance of partial tasks. Preserve local work pending owner review.


## Surefire XML summary
com.atlantic.crm.bling.FakeBlingPurchaseLookupTest: 14 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.conversation.ConversationTransitionsTest: 5 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.customer.CustomerUnitTest: 6 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.identity.IdentityUnitTest: 6 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.notice.NoticePostgresTest: 11 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.routing.BusinessCalendarTest: 12 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.routing.RoutingSelectorTest: 13 tests, 0 failures, 0 errors, 0 skipped

## Local untracked source hashes
DD18AA605765BD80767AFF8FEA0BED92FC5A0033905D358B634817901D45DC6A backend/src/main/java/com/atlantic/crm/bling/FakeBlingPurchaseLookup.java
3EB9810079E0A45A5F305F0DC823722018CDACC0ED3CD533F487A21685E95D26 backend/src/main/java/com/atlantic/crm/bling/LastPurchaseService.java
107DA3CDEDABDBAE42ED8520EBF6905E9BEA346653864C20C2472699CA19E07E backend/src/main/java/com/atlantic/crm/bling/PurchaseLookup.java
44D9AA7DE691206356C7E99A94093A46578AFA4F2A58AAC8669D0292AA897C30 backend/src/main/java/com/atlantic/crm/notice/JdbcNoticeStore.java
E704D47E1718E71320E11D095C3D3A66165148A0FB52F655E0694EA605F87103 backend/src/main/java/com/atlantic/crm/notice/NoticeModel.java
ECFACDC721325888071F7B94B32029CFFD5A713CECFC2A14549225C76213B2D8 backend/src/main/java/com/atlantic/crm/notice/NoticeService.java
0E4DFA0D7694968F9562298CD6FDFC6D6292D4B20D85090381DF369C0838E481 backend/src/main/java/com/atlantic/crm/routing/BusinessCalendar.java
15449C7F8DBE6E0528308F665FDA3777CE6D61A6CFFE88B7852871B8F55FB06C backend/src/main/java/com/atlantic/crm/routing/RoutingSelector.java
526454CE20D16EF60E797980718BAE0F8DD770A26F29F048EB667F93D1C4D77F backend/src/test/java/com/atlantic/crm/bling/FakeBlingPurchaseLookupTest.java
9249968DEEEA631462E672387D2B2E4FDE3983B9D2FF6E40ADE8809A67935E73 backend/src/test/java/com/atlantic/crm/notice/NoticePostgresTest.java
0463DB03D61E52BB8084D03E4A33B1DBAB42DC80D4E6A7824D822AD40007FF5B backend/src/test/java/com/atlantic/crm/routing/BusinessCalendarTest.java
26EB95BA94BF447E17E645B161B652C31D4538760DC4A67AD6BC82CB34A23E70 backend/src/test/java/com/atlantic/crm/routing/RoutingSelectorTest.java
186FF39E8152880B8BA7114F10858D454FF46541B611AD35F7DD91C0F58FC3F8 docs/contracts/bling-fake.md
1F3441724B70C8F01FEA4CADC5657A81C975A8264B3CEBCAD911BBD2CB58629D docs/contracts/business-calendar.md
411BFD70A9A99081EA8783300BCEF0DF20B977356D492B20A01C2F3EEE20378B docs/contracts/notices-candidate.md
3A1B13835401E635D51E9A87831A67A5F997504C4C90A3998F8E1FC440B773FC docs/contracts/routing-selection.md
