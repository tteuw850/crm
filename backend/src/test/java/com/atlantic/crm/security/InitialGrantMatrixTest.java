package com.atlantic.crm.security;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.atlantic.crm.routing.RoutingTechnicalAccess;
import static org.junit.jupiter.api.Assertions.*;

/** Export a review-only capability matrix from the actual role ceilings, never seed or connect to a DB. */
class InitialGrantMatrixTest {
 record Row(String code,String profile,String scope,String dependency,String approval,String initialProposal){}
 static final List<String> ROLES=List.of("MASTER","SUPERVISOR","SELLER_INTERNAL","SELLER_EXTERNAL");
 static final Set<String> LEGACY_CAMPAIGN=Set.of("campaign.assign","campaign.lead.link","campaign.lead.read");
 static final Set<String> READ_PENDING=Set.of("channel.read","channel.personal.access","conversation.read","message.read","attachment.read","conversation.claim");
 static String dep(String cap){
  if(cap.equals("customer.purchase.read"))return "A109 + A220 FAKE; provider real pending";
  if(cap.equals("sale.read"))return "A328 confirmed sale port; synthetic only";
  if(cap.startsWith("identity."))return "I-MVP-01/02; identity and team constraints";
  if(cap.startsWith("session."))return "A104/A108; active user and own session";
  if(cap.startsWith("equipment."))return "A112/A311; customer scope; persisted capability; official schema pending";
  if(cap.startsWith("customer."))return "A109; portfolio and team; official schema";
  if(cap.startsWith("opportunity."))return "A118/A320; customer and assignee scope";
  if(cap.startsWith("task."))return "A122/A323; resource scope and assignee";
  if(cap.startsWith("visit."))return "A326; customer and overlap constraints";
  if(cap.startsWith("aftersales."))return "A121/A328; confirmed sale and customer";
  if(cap.startsWith("importcsv.")||cap.startsWith("lead."))return "A113/A312; scoped manual assignment/classification; official schema pending";
  if(cap.startsWith("campaign.")||cap.startsWith("reports."))return "A114/A332; explicit audience and won opportunity links";
  if(cap.startsWith("notice."))return "A324; explicit audience";
  if(cap.startsWith("routing.")||cap.startsWith("alert.")||cap.equals("conversation.assign"))return "A215-A217; team and eligible internal seller; scheduler OFF";
  if(Set.of("message.send","attachment.create").contains(cap))return "A210; accepted own assignment; specific personal channel; persisted capability; official schema pending";
  if(AttendancePermissions.CAPABILITIES.contains(cap))return "A203-A206/A209/A313; approved attendance; persisted capability, channel and content scope; official schema pending";
  if(cap.startsWith("channel.")||cap.startsWith("conversation.")||cap.startsWith("message.")||cap.startsWith("attachment.")||cap.startsWith("realtime."))return "A203-A206/A209/A313; explicit channel and content decision";
  return "Existing candidate contract; no new grant";
 }
 static List<Row> rows()throws Exception{
  var rows=new ArrayList<Row>();var recognized=new TreeSet<>(OperationalCatalog.recognized());
  for(String cap:recognized)for(String role:ROLES){
   if(AttendancePermissions.CAPABILITIES.contains(cap)){
    var scope=AttendancePermissions.ceiling(role,cap);
    rows.add(new Row(cap,role,scope.map(Enum::name).orElse("NONE"),dep(cap),
      scope.isPresent()?"ATTENDANCE_SCOPE_APPROVED":"DENIED_BY_APPROVED_ATTENDANCE_CEILING",
      scope.isPresent()?"AFTER_DEPENDENCIES_ONLY":"NO"));
    continue;
   }
   var scope=CommercialPermissions.ceiling(role,cap);
   boolean allowed=OperationalCatalog.allowed(role,cap);
   String actualScope=scope.map(Enum::name).orElse(allowed?(OperationalCatalog.SELF.contains(cap)?"OWN":"GLOBAL"):"NONE");
   String status="DENIED_BY_APPROVED_CEILING",proposal="NO";
   if(allowed){
    if(LEGACY_CAMPAIGN.contains(cap)){status="LEGACY_CANDIDATE_NOT_INITIAL";proposal="HOLD";}
    else if(OperationalCatalog.ADMIN.contains(cap)||OperationalCatalog.SELF.contains(cap)){status="EXISTING_IDENTITY_CEILING_PRESERVED";proposal="REVIEW_EXISTING_ONLY";}
    else if(cap.equals("sale.read")||cap.equals("lead.create")||cap.equals("lead.queue.read")||cap.equals("conversation.assign")||cap.equals("routing.participate")||cap.equals("reports.team.read")){
     status="APPROVED_SCOPE_DEPENDENCY";proposal="AFTER_DEPENDENCIES_ONLY";
    }else{status="COMMERCIAL_SCOPE_APPROVED";proposal="PROPOSE_AFTER_SCHEMA_REVIEW";}
   }
   rows.add(new Row(cap,role,actualScope,dep(cap),status,proposal));
  }
  // Source is the pre-existing candidate table, not a new role mapping.
  var original=Files.readAllLines(Path.of("..","docs","business-rules","PERMISSIONS.md"),StandardCharsets.UTF_8);
  for(String line:original){
   if(!line.startsWith("| "))continue;
   String[] p=line.split("\\|",-1);
   if(p.length!=7)continue;
   String cap=p[1].trim();if(!cap.matches("[a-z]+(?:\\.[a-z_]+)+"))continue;
   if(AttendancePermissions.CAPABILITIES.contains(cap))continue;
   for(int i=0;i<ROLES.size();i++){
    String role=ROLES.get(i),candidate=p[i+2].trim();
    if(recognized.contains(cap)&&OperationalCatalog.allowed(role,cap))continue;
    if(recognized.contains(cap)&&!candidate.contains("*"))continue;
    boolean denied=candidate.equals("\u2014")||candidate.equals("N")||candidate.equals("-");
    // Previously superseded ceilings remain denied, even if earlier proposal was broader.
    String status=denied?"DENIED_NO_GRANT":READ_PENDING.contains(cap)?"PENDING_EXPLICIT_ATTENDANCE_DECISION":"DEFERRED_CANDIDATE_NOT_INITIAL";
    if(recognized.contains(cap)){
      // Additional historical proposal is informational, never an extra grant.
      if(cap.equals("identity.team.read")||cap.equals("identity.seller.read")){
       rows.removeIf(r->r.code().equals(cap)&&r.profile().equals(role));
       rows.add(new Row(cap,role,"NONE",dep(cap),"CURRENT_CEILING_DENIES_HISTORICAL_PROPOSAL","NO"));
      }
      continue;
    }
    rows.add(new Row(cap,role,denied?"NONE":"PENDING("+candidate+")",dep(cap),status,"NO"));
   }
  }
  for(String cap:new TreeSet<>(RoutingTechnicalAccess.CAPABILITIES))
   rows.add(new Row(cap,RoutingTechnicalAccess.IDENTITY,"AUTHORIZED_TEAMS",dep(cap),"TECHNICAL_ARCHITECTURE_APPROVED_PERSISTENCE_PENDING","NO"));
  rows.sort(Comparator.comparing(Row::code).thenComparing(Row::profile));return List.copyOf(rows);
 }
 static String csv(String v){return "\""+v.replace("\"","\"\"")+"\"";}
 @Test void exportCompleteMatrixWithNoImplicitGrants()throws Exception{
  var rows=rows();assertEquals(rows.size(),rows.stream().map(r->r.code()+"|"+r.profile()).distinct().count());
  for(String cap:OperationalCatalog.recognized())for(String role:ROLES){
   Row r=rows.stream().filter(x->x.code().equals(cap)&&x.profile().equals(role)).findFirst().orElseThrow();
   assertEquals(OperationalCatalog.allowed(role,cap),!r.scope().equals("NONE"));
   assertFalse(OperationalCatalog.effective(role,cap,Set.of(),1));
  }
  assertTrue(rows.stream().filter(r->r.code().equals("external.real.enable")||r.code().equals("broadcast.send")).allMatch(r->r.initialProposal().equals("NO")));
  assertEquals(32,rows.stream().filter(r->AttendancePermissions.CAPABILITIES.contains(r.code())).count());
  assertEquals(29,rows.stream().filter(r->r.approval().equals("ATTENDANCE_SCOPE_APPROVED")).count());
  assertFalse(rows.stream().anyMatch(r->r.approval().equals("PENDING_EXPLICIT_ATTENDANCE_DECISION")));
  assertEquals(2,rows.stream().filter(r->r.profile().equals("routing-worker")).count());
  assertTrue(rows.stream().filter(r->r.profile().equals("routing-worker")).allMatch(r->r.initialProposal().equals("NO")));
  var lines=new ArrayList<String>();lines.add("capability,profile,scope,dependency,approval,initial_proposal");
  for(var r:rows)lines.add(String.join(",",csv(r.code()),csv(r.profile()),csv(r.scope()),csv(r.dependency()),csv(r.approval()),csv(r.initialProposal())));
  Files.write(Path.of("target","V7-CAPABILITIES.csv"),lines,StandardCharsets.UTF_8);
  System.out.println("V7_MATRIX_ROWS "+rows.size()+" HUMAN_CODES "+rows.stream().filter(r->!r.profile().equals("routing-worker")).map(Row::code).distinct().count());
 }
}

