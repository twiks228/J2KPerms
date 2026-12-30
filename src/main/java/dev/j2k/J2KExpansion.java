package dev.j2k;
import org.bukkit.OfflinePlayer;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
final class J2KExpansion extends PlaceholderExpansion {
    private final J2KPerms plugin;
    J2KExpansion(J2KPerms plugin){this.plugin=plugin;}
    public String getIdentifier(){return "j2k";}
    public String getAuthor(){return "J2K";}
    public String getVersion(){return plugin.getDescription().getVersion();}
    public boolean persist(){return true;}
    public String onRequest(OfflinePlayer p,String key){
        if(p==null)return "";
        String g=plugin.primary(p.getUniqueId());
        return switch(key){
            case "group" -> g;
            case "prefix" -> plugin.getConfig().getString("prefixes."+p.getUniqueId(),plugin.getConfig().getString("groups."+g+".prefix",""));
            case "suffix" -> plugin.getConfig().getString("groups."+g+"."+key,"");
            case "weight" -> Integer.toString(plugin.weight(g));
            case "time_left" -> Long.toString(Math.max(0,plugin.getConfig().getLong("temporary."+p.getUniqueId()+".until")-System.currentTimeMillis())/1000);
            default -> null;
        };
    }
}
