package com.atlantic.crm.auth;

import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;

/** Single-process candidate. HMAC account keys; bounded storage and concurrent KDF work. */
public final class AuthRateLimiter {
    private record Bucket(long window,int count) {}
    private final Clock clock;
    private final byte[] key;
    private final Map<String,Bucket> buckets=new HashMap<>();
    private final Semaphore kdf=new Semaphore(4,true);
    private final int accountLimit,peerLimit,globalLimit,capacity;
    private final long windowSeconds;
    public AuthRateLimiter(Clock clock,byte[] key) { this(clock,key,5,60,120,10000,900); }
    AuthRateLimiter(Clock clock,byte[] key,int accountLimit,int peerLimit,int globalLimit,int capacity,long windowSeconds) {
        this.clock=Objects.requireNonNull(clock);
        if(key==null||key.length<32||accountLimit<1||peerLimit<1||globalLimit<1||capacity<3||windowSeconds<1)
            throw new IllegalArgumentException("Invalid rate-limit policy");
        this.key=key.clone(); this.accountLimit=accountLimit; this.peerLimit=peerLimit;
        this.globalLimit=globalLimit; this.capacity=capacity; this.windowSeconds=windowSeconds;
    }
    private String key(String type,String value) { return type+AuthSecrets.fingerprint(AuthSecrets.mac(key,type+"|"+value)); }
    synchronized void login(String email,String peer) {
        consume(List.of(key("account",email),key("peer",peer),"global"),List.of(accountLimit,peerLimit,globalLimit));
    }
    synchronized void csrf(String peer) {
        consume(List.of(key("csrf-peer",peer),"csrf-global"),List.of(peerLimit,globalLimit));
    }
    private void consume(List<String> keys,List<Integer> limits) {
        long now=clock.instant().getEpochSecond(), window=Math.floorDiv(now,windowSeconds);
        long retry=windowSeconds-Math.floorMod(now,windowSeconds);
        buckets.entrySet().removeIf(e->e.getValue().window()!=window);
        int newKeys=0;
        for(int i=0;i<keys.size();i++) {
            Bucket b=buckets.get(keys.get(i));
            if(b==null) newKeys++;
            else if(b.count()>=limits.get(i)) throw AuthException.limited(retry);
        }
        if(buckets.size()+newKeys>capacity) throw AuthException.limited(retry);
        for(String k:keys) { Bucket b=buckets.get(k); buckets.put(k,new Bucket(window,b==null?1:b.count()+1)); }
    }
    <T> T expensive(java.util.function.Supplier<T> work) {
        if(!kdf.tryAcquire()) throw AuthException.limited(1);
        try { return work.get(); } finally { kdf.release(); }
    }
}
