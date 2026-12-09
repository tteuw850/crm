# Full regression and commercial frontend — 2026-11-30
Branch dev/crm-single-chat-20261130; baseline 122620a435d1ba65be456c17461cedf83d69ce50. Conventional CodeBridge only.
Initial clean test: 406 tests, 405 passed, 0 assertion failures, 1 infrastructure error, 0 skipped; 41 suites. Error A108HttpPostgresTest.realHttpLoginMeIdentityAndFallback: JDBC BindException Address already in use. Initial XML SHA256 summary in BACKEND-INITIAL.md. Retest without any backend changes: exec_b8e43b08992b5820132a2f979be737f5, A108 18/18, BUILD SUCCESS, 58.248s, finished 12:44:06. Combined coverage 406/406 (327 historic + 79 new), not a single clean test success. Existing compiler deprecation/unchecked and Mockito agent warnings; intentional audit failure log in security tests. No operational database access.
Frontend dependencies installed offline frozen lockfile ignore-scripts, 152 packages reused; no dependency upgrades. Six isolated React previews and model functions: A320, A324, A323, A312, A328, A332. TypeScript isolated compilation and 17 Node tests including static render, zero failures. No real API, routes, menu, grants, browser persistence, scheduler or production build. No browser E2E. A326 blocked by missing contract, specific notes created. A220 review and integration handoff created; fake adapter ready for isolated consumer review, real integration not approved. Consolidated matrix proposed, original v0.2 preserved; no commercial grants enabled. Notice API remains candidate, frontend only synthetic. No production homologation or formal task closure. Prior I-MVP-01 V3-V9, A209, A313 restrictions preserved.

## Final XML totals (combined executions)
Tests 406; failures 0; errors 0; skipped 0
com.atlantic.crm.aftersales.AfterSalesPostgresTest: 16/0/0/0 SHA256 73025A3DE5ADEC04460610EC3F0154CA47E3AD6C3AB8BB9FB7ED69D4268121F3
com.atlantic.crm.aftersales.AfterSalesUnitTest: 6/0/0/0 SHA256 0693A1B2A77CFC9F46BEB075971865472D6212E6099AAB3A9BF7A2D0254DA929
com.atlantic.crm.attachment.AttachmentPostgresTest: 14/0/0/0 SHA256 8D0A692D981A4226EA262736DF70EE0B79C147B565380261B8850F266C708E04
com.atlantic.crm.attachment.AttachmentValidationTest: 5/0/0/0 SHA256 88F56571D157B04221B6376485309EA6352FCC0E177EC95C61C36FA02A1140BD
com.atlantic.crm.auth.AuthLoginPostgresTest: 6/0/0/0 SHA256 DBF1BF5F10C15425D3857581AE1AC5231EFCD7BBBC836B9324C7DA058406015A
com.atlantic.crm.auth.AuthSessionPostgresTest: 13/0/0/0 SHA256 2BD3A76B9B68E3C765F89918285822003E473CA12CD187A112D9E7B862DCC774
com.atlantic.crm.auth.AuthUnitTest: 8/0/0/0 SHA256 FA832F64FD7E1FDD4F49EA6831D5FCD6A56ABB01EAFC5D904FEFE145F8BD6AE9
com.atlantic.crm.auth.SessionMutationFacadeTest: 3/0/0/0 SHA256 2B45E8BDDA6ADD5095B208010A74498561AD83E628EA7E29536C846F877DBABA
com.atlantic.crm.bling.FakeBlingPurchaseLookupTest: 16/0/0/0 SHA256 1707C05951A3F1A2EF7B44F57D526727B33C1CA18739CA42D9ABDC2DC5B039ED
com.atlantic.crm.bootstrap.BootstrapIntegrationTest: 7/0/0/0 SHA256 84F6F0DA878FA1BA6176DCB5675E74F35F812E9A1DB2B360D1A525B9CC10318B
com.atlantic.crm.campaign.CampaignPostgresTest: 14/0/0/0 SHA256 21CF1CDAA1CB019803930E5EF6BE09E4CA79DE3DF78A16518D4C50EC236116CD
com.atlantic.crm.campaign.CampaignUnitTest: 5/0/0/0 SHA256 792AAFB0A8B2D94B2A98C17265616A3791DF523D925D8FE05BFA3624EAE5A7A7
com.atlantic.crm.channel.ChannelAdapterTest: 6/0/0/0 SHA256 0F84DA6B39ED5F0A98EA156110398CDA4772ADA3FD9BE8DFCA8D822C1EE83E08
com.atlantic.crm.channel.ChannelPostgresTest: 11/0/0/0 SHA256 38EAE961B82A455684CD25C2DB316A29991FE8C9E73873CA74CA1BB9C15378AC
com.atlantic.crm.conversation.ConversationPostgresTest: 13/0/0/0 SHA256 7CA30E38373470E4B54D65E8F60F638BFC6988D4D2CB8393A032A03F38C4AC94
com.atlantic.crm.conversation.ConversationRoutingDomainPostgresTest: 7/0/0/0 SHA256 ED69D2DE9E32310300EE518D0D6500E4E1FF4841556842FB65D93111CF592677
com.atlantic.crm.conversation.ConversationTransitionsTest: 5/0/0/0 SHA256 873AAD8493EFF178EC3A4DB002A2BF9EECCB0751C4ABA037994194DFEFF99982
com.atlantic.crm.customer.CustomerPostgresTest: 14/0/0/0 SHA256 60B5CAE53942085CA963D61F9ECF0337338FA1BA6183B0C79619D86E289606B9
com.atlantic.crm.customer.CustomerUnitTest: 6/0/0/0 SHA256 0C91CC0D535DEDC0DA921E94937C7F9825F64736C213F422BF41F699BEE38749
com.atlantic.crm.equipment.EquipmentPostgresTest: 10/0/0/0 SHA256 309219F2A19DE5CAA686EA99E095D49187656E0A296764614E0E6FB481B6E1E6
com.atlantic.crm.equipment.EquipmentServiceTest: 9/0/0/0 SHA256 0B815C443412F9155A4A7B58B883AB1F6A087A960CFFCC4F091E818E313A2480
com.atlantic.crm.equipment.EquipmentUnitTest: 5/0/0/0 SHA256 2229F0DB71F89F6941AFE5897E794EFE21B54FC99ABB2B4E12EC8C51375D505B
com.atlantic.crm.identity.IdentityPostgresTest: 18/0/0/0 SHA256 E9D9F430B754E29E4968EE5E4BC327A6B389C770DC6A32049E85C0FFDF17A097
com.atlantic.crm.identity.IdentityUnitTest: 6/0/0/0 SHA256 3EE1BCAE781AC2C4DB5AFBF72B1262CA4F4283D1F208E0A74891A0B6D7523AED
com.atlantic.crm.importcsv.ImportPostgresTest: 15/0/0/0 SHA256 A42956340196B08463F7B162114946DED1A88DAD9D5C64A6F16280B78DACE7F1
com.atlantic.crm.importcsv.ImportUnitTest: 6/0/0/0 SHA256 71D2D90E4948A470981A37A22626D54C457B66AA19252F5E50E96EA5AAFDFECF
com.atlantic.crm.lead.LeadPostgresTest: 11/0/0/0 SHA256 AA05E61C004C576E38B5F72F71AFAA8E789F5781C2764CC2C2F6238E8AA02549
com.atlantic.crm.lead.LeadUnitTest: 5/0/0/0 SHA256 CAB9EDF0C7CDD41D55D6BB2D1628F65DD99CD948069884D20652C7633F32DB3F
com.atlantic.crm.message.MessagePostgresTest: 14/0/0/0 SHA256 B168507F73AD5281B5F4C87A38114C2E0439167DD7F30E4AFFC9E6C7B7E0F3D5
com.atlantic.crm.message.MessageStatesTest: 5/0/0/0 SHA256 CD1665F997F106EFD64A88AF1241C05ADF038EE6D48C52BD29C028B1AEE2CCCF
com.atlantic.crm.notice.NoticePostgresTest: 11/0/0/0 SHA256 B4598D11F65A957BE7E2569722CD7AA4A64A09C5FCF5AF2516CA5811659CFFF5
com.atlantic.crm.opportunity.OpportunityPostgresTest: 11/0/0/0 SHA256 7DEBEBCCB8BDBBCA6741224BE3EDB115CE101FBE8C3995475483CE54FAC7DF94
com.atlantic.crm.opportunity.OpportunityUnitTest: 5/0/0/0 SHA256 46D7DFE3DDEF593411078C84EB23D27DA147224E195BA696815CD96E250E6134
com.atlantic.crm.proposal.ProposalPostgresTest: 14/0/0/0 SHA256 018DF650C83745C965643EE75C264BFCF5A6EFE8C4FB39875874FDB35DA2E2DD
com.atlantic.crm.proposal.ProposalUnitTest: 6/0/0/0 SHA256 7800939B87408CB348EDA2AD781EA262168B793B0E15B6AE31FF0194A399BA30
com.atlantic.crm.routing.BusinessCalendarTest: 13/0/0/0 SHA256 1AC5F4148743CC1B93D9F7385A37C338AE2FC98560906801133DC59EFA16A0D4
com.atlantic.crm.routing.RoutingCoordinatorPostgresTest: 19/0/0/0 SHA256 D5707D9A5EE72AF40B2EA8E3007932BD97846577628F843FCCD0207B95AAE155
com.atlantic.crm.routing.RoutingSelectorTest: 13/0/0/0 SHA256 D1500743BFE4599BF4550A213A024630A54E9B74446DF1D5C1D49757596D72DD
com.atlantic.crm.security.A108HttpPostgresTest: 18/0/0/0 SHA256 8F9662FFA8ADDF5E936A0084B0E354E05D48410AB60D5B10CB712FCC23E93122
com.atlantic.crm.task.TaskPostgresTest: 12/0/0/0 SHA256 54502FED004D5A8BEDF634CE96A9B571174A8078432D1165FDFEBC426ABA58F6
com.atlantic.crm.task.TaskUnitTest: 5/0/0/0 SHA256 960276EE71FE6C16E543C1A8A3ACB8CC2C9A391F6A38370B2DB1848CEA72F31D

## Final checks
Global frontend pnpm typecheck exit 0; isolated TS compilation and 17 Node/static render tests exit 0. No Next build or browser E2E.
Known Testcontainers IDs absent from docker ps -a. Main and dev HEAD unchanged; no tracked diff.
LeadService confirms exact lead.classify, lead.state.change, lead.customer.link codes.
Current Bling source reread: visibility denial/error sanitization, no provider request or production wiring.

## Deliverable hashes
F6BA2C40A2FC089ED6F5604179C1F1AFB1E70C2E28AC2365F9A77983246E81FF frontend\features\commercial-preview\commercial.test.mjs
D354BFE38F9B374F03F73F0CDE1B172D317B8ECDD2585A9A24FA0ABE93BCB790 frontend\features\commercial-preview\CommercialPreviews.tsx
1607B0273FCE66EFAFA6253EA43FBDE7FBE37A08FC8D6573EBE4821CB1233AE6 frontend\features\commercial-preview\model.ts
446E3D39929DF0760A89B92F7397B755E5860332D8496DECF8BA10BE9BCBE3C8 frontend\features\commercial-preview\README.md
B56B509F3BDA60F123A98B2FB3AB5E66A50EC25474D95AF40A45295E6D6229DD frontend\features\commercial-preview\tsconfig.json
764706C1433A3280140376217EF840BD4419473D50010D2264767599B99D336E docs\contracts\commercial-permissions-consolidated.md
495227F85602DADF230E72097375DBE4333CE5B8BE43B75A937ECF6D142661EF docs\contracts\visits-candidate-notes.md
5496B0D34BD4446A6F9399AE7DF7171D1D316C52B244A05A2CDA5883E622396C docs\qa\2026-11-30-full-regression-commercial\A220-INTEGRATION.md
