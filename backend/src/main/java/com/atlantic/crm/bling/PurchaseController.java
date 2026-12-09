package com.atlantic.crm.bling;

import com.atlantic.crm.identity.IdentityException;
import com.atlantic.crm.security.CommercialAccess;
import com.atlantic.crm.shared.ApiProblems;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/customers")
@ConditionalOnProperty(name={"crm.api.enabled","crm.commercial.enabled"},havingValue="true")
public final class PurchaseController {
    private final LastPurchaseService service;
    private final TransactionTemplate tx;
    public PurchaseController(CommercialAccess access,PurchaseLookup adapter,PlatformTransactionManager manager){
        this.service=new LastPurchaseService(id->access.customerVisible(access.resolve(),id,"customer.purchase.read"),adapter);
        this.tx=new TransactionTemplate(manager);
    }
    @GetMapping("/{id}/last-purchase") public ResponseEntity<PurchaseLookup.Result> get(@PathVariable String id){
        UUID customer;
        try{customer=UUID.fromString(id);if(!customer.toString().equalsIgnoreCase(id))throw new IdentityException(400,"INVALID_INPUT");}
        catch(IllegalArgumentException e){throw new IdentityException(400,"INVALID_INPUT");}
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Objects.requireNonNull(tx.execute(s->service.get(customer))));
    }
    @ExceptionHandler(IdentityException.class) public ResponseEntity<ProblemDetail> error(IdentityException e){
        return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ApiProblems.body(e.status(),e.code()));
    }
}

