# CRM routing continuation - 2026-11-30
Branch dev/crm-single-chat-20261130, baseline 122620a435d1ba65be456c17461cedf83d69ce50.
A216 calendar: existing algorithm correct. Added fixed-date regression Friday 2026-12-04 17:58, synthetic Monday holiday 2026-12-07, deadline Tuesday 2026-12-08 08:03 Sao Paulo (11:03 UTC); 3 minutes remain during holiday, 1 second at 08:02:59, zero at deadline. 13/13 calendar tests.
A215-A217: new persistent routing lifecycle, JDBC store, coordinator, bounded worker, real A204 repository bridge (isolated, explicit Authority), fixture DDL, 19 coordinator PostgreSQL tests and 7 A204 bridge PostgreSQL tests. Rotation, locks, duplicate prevention, persisted deadline and attempts, verified accepted-human response, escalation and scoped alert. Worker restart/recovery tested by recreating object with same durable database, not a production process restart. No scheduler or A205 hook wired; actual production authorization/schema and initial ingress/reconciliation remain pending. Candidate policies and limitations in routing-lifecycle-candidate.md.
A324: reviewed current backend and proposed REST contract, specific permissions, security and frontend plan in notices-api-proposal.md. No frontend implementation because contract not approved. No grants changed.
A220: reviewed isolated simulation, added sanitization of visibility failures and two tests; 16/16 tests passed. Ready for isolated review; real integration remains pending. See A220-REVIEW.md.
Final targeted Maven execution exec_e6575a291d884bfb698e156bad44f48d: BUILD SUCCESS; 128 tests, 0 failures, 0 errors, 0 skipped; finished 2026-11-30 12:25:13, duration 1:40. 29 newly added tests in this cycle (1 calendar, 19 coordinator, 7 bridge, 2 Bling); earlier executions overlap, do not add totals. Historical full 327-test suite not rerun. Earlier test compilation error: missing throws Exception on concurrent test; corrected test signature, then 42 and 51 tests passed in intermediate executions. One wait timeout recovered by same execution ID. Existing compiler warnings in unrelated modules. 
Testcontainers PostgreSQL 17 alpine, dynamic ports: conversation_a204_test 62515, routing_domain_test 54823, message_a205_test 64198, notice_a324_test 64556, routing_a215_a217_test 61064. Synthetic users/grants and fixture-only schema. No operational DB, original agent worktree, Multi Agents state, commit, push, merge or deploy. No previous rejected operations repeated. I-MVP-01 V3-V9, A209, A313 previous restrictions preserved. Code is local/untracked on independent branch.


## Surefire XML summary
com.atlantic.crm.bling.FakeBlingPurchaseLookupTest: 16 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.conversation.ConversationPostgresTest: 13 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.conversation.ConversationRoutingDomainPostgresTest: 7 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.conversation.ConversationTransitionsTest: 5 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.customer.CustomerUnitTest: 6 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.identity.IdentityUnitTest: 6 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.message.MessagePostgresTest: 14 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.message.MessageStatesTest: 5 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.notice.NoticePostgresTest: 11 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.routing.BusinessCalendarTest: 13 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.routing.RoutingCoordinatorPostgresTest: 19 tests, 0 failures, 0 errors, 0 skipped
com.atlantic.crm.routing.RoutingSelectorTest: 13 tests, 0 failures, 0 errors, 0 skipped

## Local untracked source hashes
DD18AA605765BD80767AFF8FEA0BED92FC5A0033905D358B634817901D45DC6A backend/src/main/java/com/atlantic/crm/bling/FakeBlingPurchaseLookup.java
D4F0D4828142BC37E79A950BA486BCA458FBB86C40FA5628ED4B7DA18DC3146C backend/src/main/java/com/atlantic/crm/bling/LastPurchaseService.java
107DA3CDEDABDBAE42ED8520EBF6905E9BEA346653864C20C2472699CA19E07E backend/src/main/java/com/atlantic/crm/bling/PurchaseLookup.java
67271DCACA257FC59BE2BC4FE09DD4ACFECB8711C0AA66C7409C270CAB3AD514 backend/src/main/java/com/atlantic/crm/conversation/ConversationRoutingDomain.java
44D9AA7DE691206356C7E99A94093A46578AFA4F2A58AAC8669D0292AA897C30 backend/src/main/java/com/atlantic/crm/notice/JdbcNoticeStore.java
E704D47E1718E71320E11D095C3D3A66165148A0FB52F655E0694EA605F87103 backend/src/main/java/com/atlantic/crm/notice/NoticeModel.java
ECFACDC721325888071F7B94B32029CFFD5A713CECFC2A14549225C76213B2D8 backend/src/main/java/com/atlantic/crm/notice/NoticeService.java
0E4DFA0D7694968F9562298CD6FDFC6D6292D4B20D85090381DF369C0838E481 backend/src/main/java/com/atlantic/crm/routing/BusinessCalendar.java
00CD3EFC0128862D63D63BC0FDCB8D636C3B97AB905432D77E88D7C41BC457ED backend/src/main/java/com/atlantic/crm/routing/JdbcRoutingStore.java
BDF5FE79D6AD5900D9C094CC27E0FE719A02DB96F1E00B8AF26388E167CDC5AD backend/src/main/java/com/atlantic/crm/routing/RoutingCoordinator.java
3273CBBCB69FB46EBFF91938AB47D47528C511E211A7097684474088D0C7C9E9 backend/src/main/java/com/atlantic/crm/routing/RoutingLifecycle.java
15449C7F8DBE6E0528308F665FDA3777CE6D61A6CFFE88B7852871B8F55FB06C backend/src/main/java/com/atlantic/crm/routing/RoutingSelector.java
CE6F618EF8497ECAA008ED96D192D674D6955ACB2126D746B6239EA4D035E07C backend/src/main/java/com/atlantic/crm/routing/RoutingWorker.java
01D60C6671618EA23DA32E3371BF83BB62AD8DE1C54616513F6B4FA19FF8785D backend/src/test/java/com/atlantic/crm/bling/FakeBlingPurchaseLookupTest.java
6EE0B7683A7C5C5F065E7D3ADDB187EE7213F47987C46E5F9E68E9727F1F7B0E backend/src/test/java/com/atlantic/crm/conversation/ConversationRoutingDomainPostgresTest.java
9249968DEEEA631462E672387D2B2E4FDE3983B9D2FF6E40ADE8809A67935E73 backend/src/test/java/com/atlantic/crm/notice/NoticePostgresTest.java
1147E69D5B652C2BF40938759BA84FFAF2CF27C7DC5984C12909B3A0D528C8E1 backend/src/test/java/com/atlantic/crm/routing/BusinessCalendarTest.java
3D56F7C678F18DDFE962B90033E5EB9B6D5CE995ECC704225593B9E40D6993AA backend/src/test/java/com/atlantic/crm/routing/RoutingCoordinatorPostgresTest.java
26EB95BA94BF447E17E645B161B652C31D4538760DC4A67AD6BC82CB34A23E70 backend/src/test/java/com/atlantic/crm/routing/RoutingSelectorTest.java
CC1299CD32DEB4C8CEC22F9D4BDCB92E453E641F7DF305D288B3528FEDA463FA backend/src/test/resources/routing/routing-test-schema.sql
186FF39E8152880B8BA7114F10858D454FF46541B611AD35F7DD91C0F58FC3F8 docs/contracts/bling-fake.md
1F3441724B70C8F01FEA4CADC5657A81C975A8264B3CEBCAD911BBD2CB58629D docs/contracts/business-calendar.md
FCB28D656356BDA3A7C45B94CBE6FD91D7C2B2657D717EF09446D5A13F86866E docs/contracts/notices-api-proposal.md
411BFD70A9A99081EA8783300BCEF0DF20B977356D492B20A01C2F3EEE20378B docs/contracts/notices-candidate.md
A26FFB2DCDE6520DE7E904F7DD4339A794AD8F8C478E271C9BB973FE1789E8BA docs/contracts/routing-lifecycle-candidate.md
3A1B13835401E635D51E9A87831A67A5F997504C4C90A3998F8E1FC440B773FC docs/contracts/routing-selection.md
227A4EC94A8FB832C83251B8078954A276CF70528BA3F8176D0AD3EA97BA53AB docs/qa/2026-11-30-routing-continuation/A220-REVIEW.md
519569F8306E66A176A2398EC273D43C7EE2522E1CB2D3FC41EC646FEF9A9980 docs/qa/2026-11-30-single-chat-development/REPORT.md
All known test containers absent from docker ps -a after final run.
