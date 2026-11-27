package com.atlantic.crm.equipment;
import com.atlantic.crm.customer.CustomerPolicy;
import com.atlantic.crm.identity.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentPolicy.Operation;
class EquipmentServiceTest {
    final UUID user=UUID.randomUUID(),team=UUID.randomUUID(),customer=UUID.randomUUID(),item=UUID.randomUUID();
    final Clock clock=Clock.fixed(Instant.parse("2026-11-27T16:00:00Z"),ZoneOffset.UTC);
    final JdbcEquipmentRepository repo=mock(JdbcEquipmentRepository.class);
    final IdentityPorts.Sessions sessions=mock(IdentityPorts.Sessions.class);
    final CustomerPolicy customers=mock(CustomerPolicy.class);
    final EquipmentPolicy policy=mock(EquipmentPolicy.class);
    final RegistrationReceipts receipts=mock(RegistrationReceipts.class);
    final IdentityPorts.Audit audit=mock(IdentityPorts.Audit.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    final JdbcEquipmentRepository.Access access=new JdbcEquipmentRepository.Access(user,0,"SELLER_INTERNAL",CustomerPolicy.Scope.OWN,team,Set.of("customer.read","customer.update"));
    EquipmentService service;
    @BeforeEach void setup(){
        when(manager.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        when(sessions.current()).thenReturn(new IdentityPorts.Principal(user,0));
        when(repo.access(user,0)).thenReturn(access);
        service=new EquipmentService(repo,sessions,customers,policy,receipts,audit,
            new IdentityCursor(new byte[32]),JsonMapper.builder().build(),clock,manager);
    }
    void readAllowed(){
        when(customers.approved(access.role(),"customer.read",access.scope())).thenReturn(true);
        when(policy.approved(access.role(),access.scope(),Operation.READ)).thenReturn(true);
    }
    void writeAllowed(){
        readAllowed();
        when(customers.approved(access.role(),"customer.update",access.scope())).thenReturn(true);
        when(policy.approved(access.role(),access.scope(),Operation.REGISTER)).thenReturn(true);
    }
    @Test void deniesImplicitAccessAndNeverQueriesItems(){
        assertThat(assertThrows(IdentityException.class,()->service.get(item)).status()).isEqualTo(404);
        assertThat(assertThrows(IdentityException.class,()->service.search(new Filter(customer,null,null,10,null))).status()).isEqualTo(403);
        verify(repo,never()).get(any(),any(),anyBoolean());
        verify(audit,times(2)).deniedOrFailed(any());
    }
    @Test void cannotRegisterAgainstInvisibleCustomer(){
        writeAllowed();
        doThrow(EquipmentErrors.missing()).when(repo).requireCustomer(access,customer,true);
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(404);
        verifyNoInteractions(receipts);
    }
    @Test void readDoesNotGrantRegistration(){
        readAllowed();
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(403);
        verifyNoInteractions(receipts);
    }
    @Test void registrationNormalizesAndAuditsInEffect(){
        writeAllowed();
        var normalized=new Register(customer,"Model","Sn-01");
        when(repo.insert(normalized,clock.instant())).thenReturn(item);
        when(repo.get(access,item,true)).thenReturn(new View(item,customer,"Model","Sn-01",clock.instant()));
        when(receipts.execute(eq(user),eq("r1"),anyString(),eq(clock.instant()),any()))
            .thenAnswer(i->((java.util.function.Supplier<UUID>)i.getArgument(4)).get());
        assertThat(service.register(new Register(customer," Model "," Sn-01 "),"r1")).isEqualTo(item);
        verify(repo).insert(normalized,clock.instant());
        verify(audit).success(argThat(e->item.equals(e.targetId())&&e.protectedMetadata().isEmpty()));
    }
    @Test void replayRechecksCurrentVisibility(){
        writeAllowed();
        when(receipts.execute(eq(user),eq("r1"),anyString(),eq(clock.instant()),any())).thenReturn(item);
        when(repo.get(access,item,true)).thenThrow(EquipmentErrors.missing());
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(404);
        verify(repo,never()).insert(any(),any());
        verify(audit,never()).success(any());
    }
    @Test void cursorBoundToPrincipalAndFilters(){
        readAllowed();
        var first=new View(item,customer,"Model","Sn",clock.instant());
        var second=new View(UUID.randomUUID(),customer,"Model","Other",clock.instant());
        when(repo.search(eq(access),any(),isNull())).thenReturn(List.of(first,second));
        var page=service.search(new Filter(customer,null,null,1,null));
        assertThat(page.items()).containsExactly(first);
        assertThat(page.nextCursor()).isNotBlank();
        assertThat(assertThrows(IdentityException.class,()->service.search(new Filter(customer,"Different",null,1,page.nextCursor()))).status()).isEqualTo(400);
    }
    @Test void lostSessionAfterLockPreventsReplayAndMutation(){
        writeAllowed();
        when(sessions.current()).thenReturn(new IdentityPorts.Principal(user,0),null);
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(401);
        verify(repo).lockIdentity(user);
        verify(repo,never()).access(any(),anyLong());
        verifyNoInteractions(receipts);
    }
    @Test void persistedCapabilityCannotBeReplacedByCandidatePolicy(){
        writeAllowed();
        var readOnly=new JdbcEquipmentRepository.Access(user,0,access.role(),access.scope(),team,Set.of("customer.read"));
        when(repo.access(user,0)).thenReturn(readOnly);
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(403);
        verifyNoInteractions(receipts);
    }
    @Test void conflictFromReceiptDoesNotCreateOrAuditSuccess(){
        writeAllowed();
        when(receipts.execute(eq(user),eq("r1"),anyString(),eq(clock.instant()),any())).thenThrow(EquipmentErrors.conflict("IDEMPOTENCY_CONFLICT"));
        assertThat(assertThrows(IdentityException.class,()->service.register(new Register(customer,"Model",null),"r1")).status()).isEqualTo(409);
        verify(repo,never()).insert(any(),any());
        verify(audit,never()).success(any());
        verify(audit).deniedOrFailed(argThat(e->e.targetId()==null&&"IDEMPOTENCY_CONFLICT".equals(e.reasonCode())));
    }
}
