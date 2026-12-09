# Full regression initial run
Execution exec_71d7ffda19461c15821fc56fbcfca5f5
mvnw.cmd -o -B -ntp clean test; BUILD FAILURE exit 1; 7m45s
A108HttpPostgresTest.realHttpLoginMeIdentityAndFallback: CannotGetJdbcConnectionException caused by java.net.BindException Address already in use; no assertion failure.
XML summary: tests=
406
 failures=
0
 errors=
1
 skipped=
0
com.atlantic.crm.aftersales.AfterSalesPostgresTest: tests=16 failures=0 errors=0 skipped=0; XML SHA256=73025A3DE5ADEC04460610EC3F0154CA47E3AD6C3AB8BB9FB7ED69D4268121F3
com.atlantic.crm.aftersales.AfterSalesUnitTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=0693A1B2A77CFC9F46BEB075971865472D6212E6099AAB3A9BF7A2D0254DA929
com.atlantic.crm.attachment.AttachmentPostgresTest: tests=14 failures=0 errors=0 skipped=0; XML SHA256=8D0A692D981A4226EA262736DF70EE0B79C147B565380261B8850F266C708E04
com.atlantic.crm.attachment.AttachmentValidationTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=88F56571D157B04221B6376485309EA6352FCC0E177EC95C61C36FA02A1140BD
com.atlantic.crm.auth.AuthLoginPostgresTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=DBF1BF5F10C15425D3857581AE1AC5231EFCD7BBBC836B9324C7DA058406015A
com.atlantic.crm.auth.AuthSessionPostgresTest: tests=13 failures=0 errors=0 skipped=0; XML SHA256=2BD3A76B9B68E3C765F89918285822003E473CA12CD187A112D9E7B862DCC774
com.atlantic.crm.auth.AuthUnitTest: tests=8 failures=0 errors=0 skipped=0; XML SHA256=FA832F64FD7E1FDD4F49EA6831D5FCD6A56ABB01EAFC5D904FEFE145F8BD6AE9
com.atlantic.crm.auth.SessionMutationFacadeTest: tests=3 failures=0 errors=0 skipped=0; XML SHA256=2B45E8BDDA6ADD5095B208010A74498561AD83E628EA7E29536C846F877DBABA
com.atlantic.crm.bling.FakeBlingPurchaseLookupTest: tests=16 failures=0 errors=0 skipped=0; XML SHA256=1707C05951A3F1A2EF7B44F57D526727B33C1CA18739CA42D9ABDC2DC5B039ED
com.atlantic.crm.bootstrap.BootstrapIntegrationTest: tests=7 failures=0 errors=0 skipped=0; XML SHA256=84F6F0DA878FA1BA6176DCB5675E74F35F812E9A1DB2B360D1A525B9CC10318B
com.atlantic.crm.campaign.CampaignPostgresTest: tests=14 failures=0 errors=0 skipped=0; XML SHA256=21CF1CDAA1CB019803930E5EF6BE09E4CA79DE3DF78A16518D4C50EC236116CD
com.atlantic.crm.campaign.CampaignUnitTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=792AAFB0A8B2D94B2A98C17265616A3791DF523D925D8FE05BFA3624EAE5A7A7
com.atlantic.crm.channel.ChannelAdapterTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=0F84DA6B39ED5F0A98EA156110398CDA4772ADA3FD9BE8DFCA8D822C1EE83E08
com.atlantic.crm.channel.ChannelPostgresTest: tests=11 failures=0 errors=0 skipped=0; XML SHA256=38EAE961B82A455684CD25C2DB316A29991FE8C9E73873CA74CA1BB9C15378AC
com.atlantic.crm.conversation.ConversationPostgresTest: tests=13 failures=0 errors=0 skipped=0; XML SHA256=7CA30E38373470E4B54D65E8F60F638BFC6988D4D2CB8393A032A03F38C4AC94
com.atlantic.crm.conversation.ConversationRoutingDomainPostgresTest: tests=7 failures=0 errors=0 skipped=0; XML SHA256=ED69D2DE9E32310300EE518D0D6500E4E1FF4841556842FB65D93111CF592677
com.atlantic.crm.conversation.ConversationTransitionsTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=873AAD8493EFF178EC3A4DB002A2BF9EECCB0751C4ABA037994194DFEFF99982
com.atlantic.crm.customer.CustomerPostgresTest: tests=14 failures=0 errors=0 skipped=0; XML SHA256=60B5CAE53942085CA963D61F9ECF0337338FA1BA6183B0C79619D86E289606B9
com.atlantic.crm.customer.CustomerUnitTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=0C91CC0D535DEDC0DA921E94937C7F9825F64736C213F422BF41F699BEE38749
com.atlantic.crm.equipment.EquipmentPostgresTest: tests=10 failures=0 errors=0 skipped=0; XML SHA256=309219F2A19DE5CAA686EA99E095D49187656E0A296764614E0E6FB481B6E1E6
com.atlantic.crm.equipment.EquipmentServiceTest: tests=9 failures=0 errors=0 skipped=0; XML SHA256=0B815C443412F9155A4A7B58B883AB1F6A087A960CFFCC4F091E818E313A2480
com.atlantic.crm.equipment.EquipmentUnitTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=2229F0DB71F89F6941AFE5897E794EFE21B54FC99ABB2B4E12EC8C51375D505B
com.atlantic.crm.identity.IdentityPostgresTest: tests=18 failures=0 errors=0 skipped=0; XML SHA256=E9D9F430B754E29E4968EE5E4BC327A6B389C770DC6A32049E85C0FFDF17A097
com.atlantic.crm.identity.IdentityUnitTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=3EE1BCAE781AC2C4DB5AFBF72B1262CA4F4283D1F208E0A74891A0B6D7523AED
com.atlantic.crm.importcsv.ImportPostgresTest: tests=15 failures=0 errors=0 skipped=0; XML SHA256=A42956340196B08463F7B162114946DED1A88DAD9D5C64A6F16280B78DACE7F1
com.atlantic.crm.importcsv.ImportUnitTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=71D2D90E4948A470981A37A22626D54C457B66AA19252F5E50E96EA5AAFDFECF
com.atlantic.crm.lead.LeadPostgresTest: tests=11 failures=0 errors=0 skipped=0; XML SHA256=AA05E61C004C576E38B5F72F71AFAA8E789F5781C2764CC2C2F6238E8AA02549
com.atlantic.crm.lead.LeadUnitTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=CAB9EDF0C7CDD41D55D6BB2D1628F65DD99CD948069884D20652C7633F32DB3F
com.atlantic.crm.message.MessagePostgresTest: tests=14 failures=0 errors=0 skipped=0; XML SHA256=B168507F73AD5281B5F4C87A38114C2E0439167DD7F30E4AFFC9E6C7B7E0F3D5
com.atlantic.crm.message.MessageStatesTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=CD1665F997F106EFD64A88AF1241C05ADF038EE6D48C52BD29C028B1AEE2CCCF
com.atlantic.crm.notice.NoticePostgresTest: tests=11 failures=0 errors=0 skipped=0; XML SHA256=B4598D11F65A957BE7E2569722CD7AA4A64A09C5FCF5AF2516CA5811659CFFF5
com.atlantic.crm.opportunity.OpportunityPostgresTest: tests=11 failures=0 errors=0 skipped=0; XML SHA256=7DEBEBCCB8BDBBCA6741224BE3EDB115CE101FBE8C3995475483CE54FAC7DF94
com.atlantic.crm.opportunity.OpportunityUnitTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=46D7DFE3DDEF593411078C84EB23D27DA147224E195BA696815CD96E250E6134
com.atlantic.crm.proposal.ProposalPostgresTest: tests=14 failures=0 errors=0 skipped=0; XML SHA256=018DF650C83745C965643EE75C264BFCF5A6EFE8C4FB39875874FDB35DA2E2DD
com.atlantic.crm.proposal.ProposalUnitTest: tests=6 failures=0 errors=0 skipped=0; XML SHA256=7800939B87408CB348EDA2AD781EA262168B793B0E15B6AE31FF0194A399BA30
com.atlantic.crm.routing.BusinessCalendarTest: tests=13 failures=0 errors=0 skipped=0; XML SHA256=1AC5F4148743CC1B93D9F7385A37C338AE2FC98560906801133DC59EFA16A0D4
com.atlantic.crm.routing.RoutingCoordinatorPostgresTest: tests=19 failures=0 errors=0 skipped=0; XML SHA256=D5707D9A5EE72AF40B2EA8E3007932BD97846577628F843FCCD0207B95AAE155
com.atlantic.crm.routing.RoutingSelectorTest: tests=13 failures=0 errors=0 skipped=0; XML SHA256=D1500743BFE4599BF4550A213A024630A54E9B74446DF1D5C1D49757596D72DD
com.atlantic.crm.security.A108HttpPostgresTest: tests=18 failures=0 errors=1 skipped=0; XML SHA256=1302CBA03F000D593AF76F0A335832ADA1038B629329B115B272D216CDA855E1
com.atlantic.crm.task.TaskPostgresTest: tests=12 failures=0 errors=0 skipped=0; XML SHA256=54502FED004D5A8BEDF634CE96A9B571174A8078432D1165FDFEBC426ABA58F6
com.atlantic.crm.task.TaskUnitTest: tests=5 failures=0 errors=0 skipped=0; XML SHA256=960276EE71FE6C16E543C1A8A3ACB8CC2C9A391F6A38370B2DB1848CEA72F31D
