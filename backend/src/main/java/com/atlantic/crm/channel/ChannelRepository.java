package com.atlantic.crm.channel;

import java.sql.Timestamp;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static com.atlantic.crm.channel.ChannelModel.*;

public final class ChannelRepository {
    private final JdbcTemplate jdbc;
    public ChannelRepository(JdbcTemplate jdbc) { this.jdbc=Objects.requireNonNull(jdbc); }
    private void requireTx() {
        if(!TransactionSynchronizationManager.isActualTransactionActive() ||
           !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource())))
            throw new IllegalStateException("Channel transaction required");
    }
    private Channel row(ResultSet r,int n) throws SQLException {
        UUID id=r.getObject("id",UUID.class);
        return new Channel(id,Kind.valueOf(r.getString("kind")),r.getString("label"),
            Mode.valueOf(r.getString("mode")),State.valueOf(r.getString("state")),
            jdbc.queryForList("select team_id from channel_teams where channel_id=? order by team_id",UUID.class,id),
            r.getObject("owner_user_id",UUID.class),r.getLong("version"),
            r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    }
    Optional<Channel> find(UUID id,boolean lock) {
        requireTx();
        return jdbc.query("select * from channels where id=?"+(lock?" for update":""),this::row,id).stream().findFirst();
    }
    List<Channel> list(ChannelAccess.Scope scope,Kind kind,UUID after,int limit) {
        requireTx();
        if(scope.teamIds().isEmpty())return List.of();
        List<Object> args=new ArrayList<>();
        String teams=placeholders(scope.teamIds().size());
        args.addAll(scope.teamIds());
        String sql="select c.* from channels c where exists(select 1 from channel_teams t where t.channel_id=c.id)"+
            " and not exists(select 1 from channel_teams t where t.channel_id=c.id and t.team_id not in ("+teams+"))";
        if(scope.has("channel.personal.access")&&!scope.personalReadOwners().isEmpty()) {
            sql+=" and (c.kind<>'WHATSAPP_PERSONAL' or c.owner_user_id in ("+placeholders(scope.personalReadOwners().size())+"))";
            args.addAll(scope.personalReadOwners());
        } else sql+=" and c.kind<>'WHATSAPP_PERSONAL'";
        if(kind!=null) { sql+=" and c.kind=?";args.add(kind.name()); }
        if(after!=null) { sql+=" and c.id>?";args.add(after); }
        args.add(limit);
        return jdbc.query(sql+" order by c.id limit ?",this::row,args.toArray());
    }
    private static String placeholders(int n) { return String.join(",",Collections.nCopies(n,"?")); }
    void insert(Channel c) {
        requireTx();
        jdbc.update("insert into channels(id,kind,label,mode,state,owner_user_id,version,created_at,updated_at) values (?,?,?,?,?,?,?,?,?)",
            c.id(),c.kind().name(),c.label(),c.mode().name(),c.state().name(),c.ownerUserId(),c.version(),
            Timestamp.from(c.createdAt()),Timestamp.from(c.updatedAt()));
        replaceTeams(c);
    }
    void update(Channel c) {
        requireTx();
        if(jdbc.update("update channels set label=?,state=?,version=?,updated_at=? where id=? and version=?",
            c.label(),c.state().name(),c.version(),Timestamp.from(c.updatedAt()),c.id(),c.version()-1)!=1)
            throw new com.atlantic.crm.identity.IdentityException(409,"VERSION_CONFLICT");
        replaceTeams(c);
    }
    private void replaceTeams(Channel c) {
        jdbc.update("delete from channel_teams where channel_id=?",c.id());
        for(UUID team:c.teamIds())jdbc.update("insert into channel_teams(channel_id,team_id) values (?,?)",c.id(),team);
    }
    // Internal only. A209 owns verified ingress and identity creation orchestration.
    Optional<ChannelIdentity> identity(UUID channelId,String externalRef) {
        requireTx();
        return jdbc.query("select * from channel_identities where channel_id=? and external_identity_ref=?",
            (r,n)->new ChannelIdentity(r.getObject("id",UUID.class),r.getObject("channel_id",UUID.class),
            r.getString("external_identity_ref"),r.getObject("contact_id",UUID.class),r.getString("normalized_phone"),r.getString("display_name")),
            channelId,externalRef).stream().findFirst();
    }
}
