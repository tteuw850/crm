Recovered exec_145c95cb17ff05ceb6d46239d0f6ceba: 16/16 BUILD SUCCESS.
First combined run exec_ccd68ece31f97f3f135caf8995167fcc: 38 tests, 37 passed, 1 failure, zero errors/skips. Expected 403 got 404 at CommercialHttpPostgresTest.java:166. Opportunity 16/16, task historical 17/17, 4/5 real HTTP.
TypeScript global exit 0 exec_c6d7c32cdbabddf21684c48f79454c0d. Target frontend 20/20 including 4 new client/BFF tests; Next complete build exit0 exec_f4cc8e97cf0a2065a9b62bc6e84471d5, routes /opportunities and /tasks.
Task supervisor cross-team assignment correctly returns 404, corrected expectation without changing authorization.
Retest exec_6632fd325b1493beb97231bed44ee79c: real HTTP 5/5 passed; expanded browser IT failed on loss confirmation line 56 after create and two moves; six previous browser checks passed. No new end-to-end approval. Replaced native confirm with in-page confirmation (hypothesis focus/revalidation; not yet proven).
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 1 anonymous route denied'.
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 2 login form -> BFF -> real session'.
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 3 master customer listing and fake last purchase'.
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 4 notice form publish and history via real BFF'.
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 5 external portfolio and notice permissions'.
Corrupted channel by directly writing to native stream in forked JVM 1. Stream 'PASS 6 direct forbidden history request'.
Second Next build after in-page confirmations exit0 exec_bd99926f0b58cf183bc96aa9954ce2e9. Last subsequent small fix: edit sends only changed fields to prevent overwriting unchanged estimated amount after JSON number display. Final tsc targeted below; build not rerun for this small fix. No full post-change regression. A312/A326/A328/A332/routing not modified in this cycle. No new task formally closed or publication.
Stage policy permits any distinct approved stage; initial explicit choice; unknown non-null loss reason denied pending code list; master create derives destination team, reassignment remains within team. No production migrations.
backend/src/main/java/com/atlantic/crm/opportunity/ApprovedOpportunityPolicy.java 979778276959AEACEC075CAE081B2E88BE3DFB6A09BEB463D5DEC7B9100C0288
backend/src/main/java/com/atlantic/crm/task/ApprovedTaskPolicy.java 709CA83E7A3BCBD391118C1B21D39551668DC9F982D67C2B15774D99EE220C2A
backend/src/main/java/com/atlantic/crm/security/CommercialAssigneesController.java B02D5D6DD7834A4AEBEEEF84EDAD18C7905827569715585C2F387511154BCB2A
backend/src/main/java/com/atlantic/crm/security/CommercialConfig.java 09FDCB058E57186027B90D97035547A6E679AFB1E6441D21498796FDA5FA7CE3
backend/src/main/java/com/atlantic/crm/security/ResourceSecurityConfig.java 5A641623E1D10D435C6694A33215C77855DBF7EFA38001E0B56833397F005E3B
backend/src/main/java/com/atlantic/crm/shared/JdbcIdentityAudit.java BEC2CF71DF7DDEF30FEA3B64219C2E0FDCA5B598F659AF06A1E1977FE7560230
backend/src/main/java/com/atlantic/crm/shared/JdbcIdempotency.java 8B1FA1F7B68E3540AD7621BE59BD30B685902835A82A1606750423BFF3BF6EC8
backend/src/main/java/com/atlantic/crm/opportunity/JdbcOpportunityRepository.java 0BCA1A31DA9E16BD4C3239495A3E82BF4B9F04D3C0955A95CE740909947304AC
backend/src/main/java/com/atlantic/crm/opportunity/OpportunityService.java 04975D099CF1006EADA1033FF5EE9EC20E59995B3B6DE779E62ADECD0CB92008
backend/src/main/java/com/atlantic/crm/task/TaskService.java 536BA35BA9EDE61E0E3CEBC20151C2E4CD565905CB14535516AC6F9850093324
backend/src/test/java/com/atlantic/crm/security/CommercialHttpPostgresTest.java 7B531E353B7187D6BD288329E7C7653BEB7AC9F60E7B7B119EA0CE274CAC88C7
backend/src/test/java/com/atlantic/crm/security/CommercialBrowserIT.java 8CE470C7AECE5FDA0E5ADEFD6F614DFE568E596216DE0A7D02CD6AA789ED7571
frontend/lib/api/commercial-bff.ts D9E5CCD707ADFCA0C857DF4FD57958BE730CBF17F078BAB3727008C0A20294C2
frontend/app/api/v1/[...segments]/route.ts E7C57AC0C7E32EB084C549A38369651491DFE0CCA882ACFE072A706509EF583E
frontend/features/shell/navigation.ts FD2C5F2D92C7804640ABB345681B0065BEDFCEBCF7E882C4C915537DF41A8FF4
frontend/features/permissions/permissions.ts 9034D7FAA1981B27C28EEBB2256DDA5F819BD921D352C27FC7050FBC9F903DC1
frontend/components/atlantic-shell/AtlanticShell.tsx 3C5B9C26F8903EED04C43FAC19B03FDDA0364F9394992FC58E3D609A69C70899
frontend/features/commercial-live/work-client.ts 617B6377F478091E0792091F48D46F636AE1778061B750EF9251BCD743E2C072
frontend/features/commercial-live/work-client.test.mjs B50209923D186503E98485801BE3963AB30467A701134838A3B5DB423CCCC6D0
frontend/features/commercial-live/work-ui.tsx 9B42569AD4D35CDF938698C9EF5181BF5B76EFB6768D10CA02E1CDF4B1ABDAB8
frontend/features/commercial-live/OpportunitiesPage.tsx 21FBABF58A6C7ADCC2091938231636B492FB198A3EECA5B3F8F8406ADDD79510
frontend/features/commercial-live/TasksPage.tsx 5230D28C34135CE49AB034394DDE174D21BBA28D521366197E19DF5658E8A55C
frontend/features/commercial-live/browser-e2e.mjs 3396E72F8D6CD9BE9A33A613DE404A71FCE07E7AE16EAC450F880702722FFBCA
frontend/app/(crm)/opportunities/page.tsx 87787E19764806E5C84C83CB1784A1DB9FCC8C04309E879C763B4A98F4E92571
frontend/app/(crm)/tasks/page.tsx DDC22028E746AFCA5BA3A41EA42012F8924CFAFE3E6FB69B8EC30588C9378914
docs/contracts/opportunity.md 54E64E6394BB212DDFB8E38C7E75849D8486C13CC185BF26209785FAF6A2D65B
docs/contracts/task.md D84097F07A8B41ADDCEFCB97EDE2A29BF3A5D174E7880D824FEFB4E98D70B6F5
Final typecheck and 4/4 work client tests exit0 exec_19bd39aab0e7ab4044b0ffb710b87bd9. Build after final changed-fields patch pending. Re-run E2E after inline confirmation on rebuilt frontend; no test cancelled. Both HEADs still at base. No operational DB or official migration.
