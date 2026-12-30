package dev.j2k;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import java.nio.file.Files;

final class Network {
    private final J2KPerms plugin;
    private final YamlConfiguration config=new YamlConfiguration();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile String last;
    private volatile boolean busy;
    private String mode="local";
    Network(J2KPerms p){plugin=p;}
    boolean replica(){return mode.equals("replica");}
    void start()throws Exception{
        if(!Files.exists(plugin.path("network.yml")))plugin.saveResource("network.yml",false);
        config.load(plugin.path("network.yml").toFile());
        mode=config.getString("mode","local");
        plugin.require(Set.of("local","publisher","replica").contains(mode),"network.yml mode");
        if(mode.equals("local"))return;
        plugin.require(config.getString("network","").matches("[A-Za-z0-9_-]{1,48}"),"network name");
        plugin.require(config.getString("url","").startsWith("jdbc:mysql://"),"MySQL URL");
        Class.forName("com.mysql.cj.jdbc.Driver");
        long seconds=Math.clamp(config.getInt("interval-seconds",15),5,3600);
        Bukkit.getScheduler().runTaskTimer(plugin,this::sync,10,20*seconds);
    }
    void sync(){
        if(busy)return;
        String snapshot=replica()?null:plugin.getConfig().saveToString();
        if(snapshot!=null&&snapshot.equals(last))return;
        busy=true;
        worker.execute(()->{
            try(Connection db=DriverManager.getConnection(config.getString("url"),config.getString("user"),config.getString("password"))){
                if(replica()){
                    try(var ps=db.prepareStatement("SELECT payload FROM j2k_network WHERE network_id=?")){
                        ps.setString(1,config.getString("network"));
                        try(var rows=ps.executeQuery()){
                            if(rows.next()){
                                String payload=rows.getString(1);
                                if(!Objects.equals(last,payload)&&plugin.isEnabled())Bukkit.getScheduler().runTask(plugin,()->accept(payload));
                            }
                        }
                    }
                }else{
                    try(var ddl=db.createStatement()){ddl.executeUpdate("CREATE TABLE IF NOT EXISTS j2k_network(network_id VARCHAR(48) PRIMARY KEY,payload LONGTEXT NOT NULL)");}
                    try(var ps=db.prepareStatement("REPLACE INTO j2k_network(network_id,payload) VALUES(?,?)")){
                        ps.setString(1,config.getString("network"));ps.setString(2,snapshot);ps.executeUpdate();last=snapshot;
                    }
                }
            }catch(Exception e){plugin.getLogger().warning("J2K network: "+e.getMessage());}
            finally{busy=false;}
        });
    }
    void accept(String payload){
        String old=plugin.getConfig().saveToString();
        try{
            plugin.getConfig().loadFromString(payload);plugin.validate();
            for(var p:Bukkit.getOnlinePlayers())plugin.effective(p.getUniqueId(),p.getWorld().getName());
            plugin.expire();plugin.refresh();last=payload;
        }catch(Exception e){
            try{plugin.getConfig().loadFromString(old);plugin.refresh();}catch(Exception err){plugin.getLogger().severe(err.toString());}
            plugin.getLogger().severe("Invalid replica data: "+e);
        }
    }
    void stop(){worker.shutdownNow();}
}
