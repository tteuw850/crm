package com.atlantic.crm.aftersales;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
/** Explicit laboratory-only registry. Never consults a real provider or interprets WON as a sale. */
public final class SyntheticSaleReference implements SaleReference {
 private final JdbcTemplate j;
 public SyntheticSaleReference(JdbcTemplate j){this.j=Objects.requireNonNull(j);}
 private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive()||!TransactionSynchronizationManager.hasResource(j.getDataSource()))throw AfterSalesErrors.unavailable();}
 public boolean confirmed(Query q,boolean lock){
  tx();if(q==null||q.saleId()==null||q.customerId()==null||q.ownerId()==null||q.teamId()==null)return false;
  if(q.scope()!=AfterSalesModel.Scope.GLOBAL&&!Objects.equals(q.actorTeam(),q.teamId())||q.scope()==AfterSalesModel.Scope.OWN&&!Objects.equals(q.actor(),q.ownerId()))return false;
  return j.queryForList("select id from synthetic_confirmed_sales where id=? and customer_id=? and owner_id=? and team_id=? and confirmed and (?::text is null or order_reference=?)"+(lock?" for update":""),UUID.class,q.saleId(),q.customerId(),q.ownerId(),q.teamId(),q.orderReference(),q.orderReference()).size()==1;
 }
}

