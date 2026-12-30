package dev.j2k;
import org.bukkit.*;
import org.bukkit.entity.Player;
import java.util.*;
import net.milkbowl.vault.chat.Chat;

final class VaultChat extends Chat {
    final J2KPerms plugin;
    VaultChat(J2KPerms p){super(Bukkit.getServicesManager().load(net.milkbowl.vault.permission.Permission.class));plugin=p;}
    static void register(J2KPerms p){Bukkit.getServicesManager().register(Chat.class,new VaultChat(p),p,org.bukkit.plugin.ServicePriority.Normal);}
    public String getName(){return "J2KPerms";}
    public boolean isEnabled(){return plugin.isEnabled();}
    public String[] getGroups(){return plugin.groups().toArray(String[]::new);}
    UUID id(String n){try{return n==null?null:plugin.lookup(n);}catch(IllegalArgumentException ex){return null;}}
    String primary(UUID uid){return uid==null?"default":plugin.primary(uid);}
    String[] ranks(UUID uid){return uid==null?new String[]{"default"}:plugin.ranks(uid).toArray(String[]::new);}
    String path(boolean group,String subject,String field){
        if(group)return "groups."+plugin.slug(subject)+"."+field;
        UUID uid=id(subject);
        if(uid==null)return null;
        return switch(field){
            case "prefix" -> "prefixes."+uid;
            case "suffix" -> "suffixes."+uid;
            default -> "vaultMeta."+uid+"."+field;
        };
    }
    Object read(boolean group,String subject,String field,Object fallback){
        String key=path(group,subject,field);
        if(key!=null&&plugin.getConfig().contains(key))return plugin.getConfig().get(key);
        return group?fallback:plugin.getConfig().get("groups."+primary(id(subject))+"."+field,fallback);
    }
    void write(boolean group,String subject,String field,Object value){
        if(!Bukkit.isPrimaryThread()){Bukkit.getScheduler().runTask(plugin,()->write(group,subject,field,value));return;}
        if(group&&!plugin.groups().contains(plugin.slug(subject)))return;
        String key=path(group,subject,field);if(key==null)return;
        plugin.getConfig().set(key,value);plugin.snapshot(group);plugin.logChange("Vault Chat "+key);
    }
    String meta(String key){return "meta."+Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    public boolean playerInGroup(String w,String n,String group){return Arrays.asList(ranks(id(n))).contains(group.toLowerCase(Locale.ROOT));}
    public String getPrimaryGroup(String w,String n){return primary(id(n));}
    public String[] getPlayerGroups(String w,String n){return ranks(id(n));}
    public boolean playerInGroup(String w,OfflinePlayer p,String group){return Arrays.asList(ranks(p.getUniqueId())).contains(group.toLowerCase(Locale.ROOT));}
    public String getPrimaryGroup(String w,OfflinePlayer p){return primary(p.getUniqueId());}
    public String[] getPlayerGroups(String w,OfflinePlayer p){return ranks(p.getUniqueId());}
    public boolean playerInGroup(World w,String n,String group){return Arrays.asList(ranks(id(n))).contains(group.toLowerCase(Locale.ROOT));}
    public String getPrimaryGroup(World w,String n){return primary(id(n));}
    public String[] getPlayerGroups(World w,String n){return ranks(id(n));}
    public boolean playerInGroup(Player p,String group){return Arrays.asList(ranks(p.getUniqueId())).contains(group.toLowerCase(Locale.ROOT));}
    public String getPrimaryGroup(Player p){return primary(p.getUniqueId());}
    public String[] getPlayerGroups(Player p){return ranks(p.getUniqueId());}
    public String getGroupPrefix(String w,String n){return String.valueOf(read(true,n,"prefix",""));}
    public void setGroupPrefix(String w,String n,String v){write(true,n,"prefix",v);}
    public String getGroupSuffix(String w,String n){return String.valueOf(read(true,n,"suffix",""));}
    public void setGroupSuffix(String w,String n,String v){write(true,n,"suffix",v);}
    public int getGroupInfoInteger(String w,String n,String k,int d){Object x=read(true,n,meta(k),d);return x instanceof Number v?v.intValue():d;}
    public void setGroupInfoInteger(String w,String n,String k,int v){write(true,n,meta(k),v);}
    public double getGroupInfoDouble(String w,String n,String k,double d){Object x=read(true,n,meta(k),d);return x instanceof Number v?v.doubleValue():d;}
    public void setGroupInfoDouble(String w,String n,String k,double v){write(true,n,meta(k),v);}
    public boolean getGroupInfoBoolean(String w,String n,String k,boolean d){Object x=read(true,n,meta(k),d);return x instanceof Boolean v?v:d;}
    public void setGroupInfoBoolean(String w,String n,String k,boolean v){write(true,n,meta(k),v);}
    public String getGroupInfoString(String w,String n,String k,String d){Object x=read(true,n,meta(k),d);return x instanceof String v?v:d;}
    public void setGroupInfoString(String w,String n,String k,String v){write(true,n,meta(k),v);}
    public String getPlayerPrefix(String w,String n){return String.valueOf(read(false,n,"prefix",""));}
    public void setPlayerPrefix(String w,String n,String v){write(false,n,"prefix",v);}
    public String getPlayerSuffix(String w,String n){return String.valueOf(read(false,n,"suffix",""));}
    public void setPlayerSuffix(String w,String n,String v){write(false,n,"suffix",v);}
    public int getPlayerInfoInteger(String w,String n,String k,int d){Object x=read(false,n,meta(k),d);return x instanceof Number v?v.intValue():d;}
    public void setPlayerInfoInteger(String w,String n,String k,int v){write(false,n,meta(k),v);}
    public double getPlayerInfoDouble(String w,String n,String k,double d){Object x=read(false,n,meta(k),d);return x instanceof Number v?v.doubleValue():d;}
    public void setPlayerInfoDouble(String w,String n,String k,double v){write(false,n,meta(k),v);}
    public boolean getPlayerInfoBoolean(String w,String n,String k,boolean d){Object x=read(false,n,meta(k),d);return x instanceof Boolean v?v:d;}
    public void setPlayerInfoBoolean(String w,String n,String k,boolean v){write(false,n,meta(k),v);}
    public String getPlayerInfoString(String w,String n,String k,String d){Object x=read(false,n,meta(k),d);return x instanceof String v?v:d;}
    public void setPlayerInfoString(String w,String n,String k,String v){write(false,n,meta(k),v);}
}
