package dev.j2k;

import java.util.*;
import java.util.regex.*;
import java.nio.file.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.command.*;

public final class J2KPerms extends JavaPlugin implements Listener {
    private final Map<UUID,PermissionAttachment> attached=new HashMap<>();
    private final Map<UUID,Panel> screens=new HashMap<>();
    private static final Pattern DURATION=Pattern.compile("([1-9][0-9]{0,5})([mhdw])");

    final Network network=new Network(this);
    List<String> catalogNodes(){
        var nodes=new LinkedHashSet<>(designer.getStringList("catalog"));
        if(Bukkit.getPluginManager().isPluginEnabled("NexItems"))nodes.addAll(List.of("nexitems.catalog","nexitems.use","nexitems.emoji","nexitems.edit","nexitems.give","nexitems.admin"));
        return new ArrayList<>(nodes);
    }
    public void onEnable(){
        saveDefaultConfig();
        getConfig().setDefaults(new YamlConfiguration());
        try{loadFiles();}catch(Exception e){throw new IllegalStateException("J2KPerms YAML",e);}
        validate();
        try{network.start();}catch(Exception e){throw new IllegalStateException("network.yml",e);}
        if(!Files.exists(path("players.yml")))snapshot(true);
        if(Bukkit.getPluginManager().isPluginEnabled("Vault"))VaultChat.register(this);
        if(Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI"))new J2KExpansion(this).register();
        Bukkit.getPluginManager().registerEvents(this,this); Labels.load(this); PaperChat.register(this,EventPriority.LOWEST,this::input);
        expire();
        Bukkit.getOnlinePlayers().forEach(this::apply);
        Bukkit.getScheduler().runTaskTimer(this,this::expire,20,20);
    }
    void require(boolean valid,String message){
        if(!valid)throw new IllegalArgumentException(message);
    }
    String slug(String s){
        require(s.matches("[a-zA-Z0-9_-]{1,32}"),"a-z, 0-9, _ -");
        return s.toLowerCase(Locale.ROOT);
    }
    String node(String s){
        require(!s.startsWith("-")&&s.matches("[a-zA-Z0-9_*:-]+([.][a-zA-Z0-9_*:-]+)*"),"Некорректное право");
        return s.toLowerCase(Locale.ROOT);
    }
    Set<String> groups(){return getConfig().getConfigurationSection("groups").getKeys(false);}
    String check(String g){g=slug(g);require(groups().contains(g),"Группы "+groups());return g;}
    void collect(String g,Set<String> result,Set<String> visiting){
        if(result.contains(g))return;
        require(visiting.add(g),"Цикл наследования: "+g);
        for(String parent:getConfig().getStringList("groups."+g+".parents"))collect(check(parent),result,visiting);
        visiting.remove(g);result.add(g);
    }
    Set<String> chain(String g){
        Set<String> result=new LinkedHashSet<>();
        collect("default",result,new HashSet<>());
        collect(check(g),result,new HashSet<>());
        return result;
    }
    void validate(){
        require(getConfig().isConfigurationSection("groups.default"),"Нужна группа default");
        for(String g:groups()){
            slug(g);chain(g);
            for(String n:getConfig().getStringList("groups."+g+".nodes"))node(n.startsWith("-")?n.substring(1):n);
        }
    }
    long now(){return System.currentTimeMillis();}
    public String group(Player p){return getConfig().getString("users."+p.getUniqueId(),"default");}
    String name(UUID id){return getConfig().getString("names."+id,id.toString());}
    UUID lookup(String name){
        var p=Bukkit.getPlayerExact(name);
        if(p!=null)return p.getUniqueId();
        try{return UUID.fromString(name);}catch(IllegalArgumentException ignored){}
        var section=getConfig().getConfigurationSection("names");
        UUID found=null;
        if(section!=null)for(var id:section.getKeys(false))if(name.equalsIgnoreCase(section.getString(id))){
            require(found==null,"Несколько совпадений, укажите UUID");found=UUID.fromString(id);
        }
        if(found!=null)return found;
        throw new IllegalArgumentException("Игрок должен зайти хотя бы один раз. Можно указать UUID.");
    }
    final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    final List<String> fields=List.of("quotas","users","names","personal","temporary","extra","worldNodes","timedNodes","prefixes","suffixes","vaultMeta");
    Path path(String file){return getDataFolder().toPath().resolve(file);}
    void loadFiles()throws Exception{
        loadDesigner();var base=new YamlConfiguration();base.load(path("config.yml").toFile());
        if(Files.exists(path("players.yml"))){
            var users=new YamlConfiguration();users.load(path("players.yml").toFile());
            for(String k:fields)base.set(k,users.get(k));
        }
        getConfig().loadFromString(base.saveToString());
    }
    void atomic(String file,String text)throws Exception{
        var dest=path(file);var tmp=path(file+".tmp");
        Files.writeString(tmp,text);
        if(Files.exists(dest))Files.copy(dest,path(file+".bak"),StandardCopyOption.REPLACE_EXISTING);
        Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    volatile String saveError;
    void store(){snapshot(false);}
    void snapshot(boolean config){
        if(network.replica())return;
        String yaml=getConfig().saveToString();
        io.execute(()->{
            try{
                var base=new YamlConfiguration();base.loadFromString(yaml);
                var users=new YamlConfiguration();
                for(String k:fields){users.set(k,base.get(k));base.set(k,null);}
                atomic("players.yml",users.saveToString());
                if(config)atomic("config.yml",base.saveToString());
                saveError=null;
            }catch(Exception e){saveError=e.toString();getLogger().log(java.util.logging.Level.SEVERE,"Save failed",e);}
        });
    }
    void logChange(String line){
        String record=java.time.Instant.now()+" "+line+System.lineSeparator();
        io.execute(()->{try{Files.writeString(path("changes.log"),record,StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
            catch(Exception e){getLogger().severe(e.toString());}});
    }
    void remove(Player p){
        var a=attached.remove(p.getUniqueId());
        if(a!=null)p.removeAttachment(a);
    }
    void apply(Player p){
        remove(p);
        var a=p.addAttachment(this);
        attached.put(p.getUniqueId(),a);
        UUID id=p.getUniqueId();
        for(String g:ranks(id))a.setPermission("j2k.group."+g,true);
        effective(id,p.getWorld().getName()).forEach((n,r)->a.setPermission(n,r.allow()));
        p.updateCommands();
    }
    int weight(String g){return getConfig().getInt("groups."+g+".weight",g.equals("premium")?20:g.equals("vip")?10:0);}
    String primary(UUID id){return getConfig().getString("users."+id,"default");}
    Set<String> ranks(UUID id){
        var assigned=new LinkedHashSet<>(getConfig().getStringList("extra."+id));assigned.add(primary(id));
        var all=new LinkedHashSet<String>();all.add("default");
        assigned.stream().filter(groups()::contains).sorted(Comparator.comparingInt(this::weight)).forEach(g->all.addAll(chain(g)));
        return all;
    }
    record Rule(boolean allow,String from){}
    void addRules(Map<String,Rule> map,List<String> list,String from){
        for(String raw:list){
            String key=node(raw.replaceFirst("^-",""));
            Rule rule=new Rule(!raw.startsWith("-"),from+" "+raw);
            map.put(key,rule);
            if(key.endsWith(".*")||key.equals("*")){
                String prefix=key.substring(0,key.length()-1);
                for(var perm:Bukkit.getPluginManager().getPermissions())if(perm.getName().startsWith(prefix))map.put(perm.getName(),rule);
            }
        }
    }
    Map<String,Rule> effective(UUID id,String world){
        var map=new LinkedHashMap<String,Rule>();
        for(String g:ranks(id))addRules(map,getConfig().getStringList("groups."+g+".nodes"),g);
        addRules(map,getConfig().getStringList("personal."+id),"личное");
        addRules(map,getConfig().getStringList("worldNodes."+id+"."+world),world);
        var timed=getConfig().getConfigurationSection("timedNodes."+id);
        if(timed!=null)for(String k:timed.getKeys(false))if(timed.getLong(k+".until")>now())addRules(map,List.of(timed.getString(k+".node")),"временное");
        return map;
    }
    @EventHandler public void world(PlayerChangedWorldEvent e){apply(e.getPlayer());}
    void refresh(){
        Bukkit.getOnlinePlayers().forEach(this::apply);
    }
    void expire(){
        var timed=getConfig().getConfigurationSection("timedNodes");
        boolean changed=false;
        if(timed!=null)for(String id:timed.getKeys(false))for(String k:timed.getConfigurationSection(id).getKeys(false)){
            if(timed.getLong(id+"."+k+".until")<=now()){timed.set(id+"."+k,null);changed=true;}
        }
        if(changed){store();refresh();}
        var section=getConfig().getConfigurationSection("temporary");
        if(section==null)return;
        List<String> due=new ArrayList<>();
        for(String id:section.getKeys(false))if(section.getLong(id+".until")<=now())due.add(id);
        if(due.isEmpty())return;
        for(String id:due){
            String base=section.getString(id+".base","default");
            getConfig().set("users."+id,groups().contains(base)?base:"default");
            getConfig().set("temporary."+id,null);var q=Bukkit.getPlayer(UUID.fromString(id));if(q!=null)q.sendMessage("§bСрок группы истёк • "+group(q));
        }
        try{store();}catch(Exception e){getLogger().severe(e.toString());}
        refresh();
    }
    @EventHandler public void join(PlayerJoinEvent e){
        var p=e.getPlayer();
        if(!p.getName().equals(getConfig().getString("names."+p.getUniqueId()))){
            getConfig().set("names."+p.getUniqueId(),p.getName());
            try{store();}catch(Exception err){getLogger().warning(err.toString());}
        }
        expire();apply(p);
    }
    @EventHandler public void quit(PlayerQuitEvent e){
        var id=e.getPlayer().getUniqueId();
        screens.remove(id);prompts.remove(id);lastClick.remove(id);remove(e.getPlayer());
    }
    public void onDisable(){
        for(var p:Bukkit.getOnlinePlayers()){
            if(screens.containsKey(p.getUniqueId()))p.closeInventory();
            remove(p);
        }
        network.stop();screens.clear();io.shutdown();try{if(!io.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS))getLogger().severe("Save timeout");}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    static final class Panel implements InventoryHolder {
        Inventory inventory; final String heading; final Set<Integer> labels=new HashSet<>();
        final Map<Integer,Runnable> buttons=new HashMap<>();
        boolean busy,playerView;
        Panel(String title){heading=InterfaceSkin.title+title;inventory=Bukkit.createInventory(this,54,heading);}
        public Inventory getInventory(){return inventory;}
        void add(int slot,Material mat,String title,List<String> lines,Runnable fn){
            var i=new ItemStack(mat);
            var meta=i.getItemMeta();
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&',InterfaceSkin.button+title));
            meta.setLore(InterfaceSkin.wrap(lines.stream().map(InterfaceSkin::color).toList()));
            labels.add(slot);i.setItemMeta(meta);inventory.setItem(slot,i);buttons.put(slot,fn);
        }
    }
    void screen(Player p,UUID target,String rank,int page){
        if(!p.hasPermission("j2k.admin"))return;
        var panel=new Panel(target!=null?name(target):rank==null?"Игроки":rank);
        var entries=rank!=null?new ArrayList<>(getConfig().getStringList("groups."+rank+".nodes")):
            target!=null?new ArrayList<>(groups()):new ArrayList<>(Bukkit.getOnlinePlayers().stream().map(Player::getName).sorted().toList());
        if(page*45>=entries.size()&&page>0){screen(p,target,rank,page-1);return;}
        for(int i=page*45;i<Math.min(entries.size(),page*45+45);i++){
            String value=entries.get(i);
            if(rank!=null){
                panel.add(i%45,value.startsWith("-")?Material.RED_DYE:Material.LIME_DYE,value,
                    List.of(meaning(value),"Нажмите для выбора действия","/j2k node "+rank+" remove "+value.replaceFirst("^-","")),()->{
                        String n=value.replaceFirst("^-","");
                        Panel select=new Panel("Право группы "+rank);
                        for(String op:List.of("allow","deny","remove")){
                            boolean allow=op.equals("allow"),deny=op.equals("deny");
                            select.add(allow?20:deny?22:24,allow?Material.LIME_CONCRETE:deny?Material.RED_CONCRETE:Material.GRAY_CONCRETE,allow?"Разрешить":deny?"Запретить":"Сбросить",List.of(meaning(n),n,"Изменение затронет всю группу"),()->{edit(p,"node",rank,op,n);screen(p,null,rank,page);});
                        }
                        select.add(49,Material.ARROW,"Назад",List.of(),()->screen(p,null,rank,page));show(p,select);
                    });
            }else if(target==null){
                var who=Bukkit.getPlayerExact(value);
                if(who!=null){var uid=who.getUniqueId();panel.add(i%45,Material.PLAYER_HEAD,value,List.of("Группа • "+group(who),"Нажмите для выбора группы"),()->screen(p,uid,null,0));var icon=panel.inventory.getItem(i%45);var skull=(org.bukkit.inventory.meta.SkullMeta)icon.getItemMeta();skull.setOwningPlayer(who);icon.setItemMeta(skull);}
            }else{
                var g=getConfig().getConfigurationSection("groups."+value);
                panel.add(i%45,primary(target).equals(value)?Material.EMERALD_BLOCK:Material.NAME_TAG,g.getString("prefix","")+value,
                    java.util.stream.Stream.concat(java.util.stream.Stream.of("Наследование • "+chain(value),"Вес • "+weight(value),"Выдать постоянно • подтверждение"),commands(value).stream()).toList(),()->{
                        var confirm=new Panel("Подтверждение");
                        confirm.add(21,Material.LIME_CONCRETE,name(target)+" → "+value,List.of("Сменить группу и отменить таймер"),()->{
                            
                            edit(p,"set",target.toString(),value);screen(p,null,null,0);
                        });
                        for(int n=0;n<3;n++){
                            String duration=List.of("1h","7d","30d").get(n);
                            confirm.add(30+n,Material.CLOCK,duration,List.of("Выдать временно • "+value),()->{
                                edit(p,"temp",target.toString(),value,duration);screen(p,null,null,0);
                            });
                        }
                        confirm.add(23,Material.RED_CONCRETE,"Отмена",List.of("Вернуться"),()->screen(p,target,null,page));
                        show(p,confirm);
                    });
            }
        }
        if(page>0)panel.add(45,Material.ARROW,"←",List.of("Назад"),()->screen(p,target,rank,page-1));
        if(rank!=null){
            panel.add(47,Material.WRITABLE_BOOK,"Добавить право",List.of("Выберите возможность и нажмите Разрешить"),()->catalog(p,"node",rank));
            if(!rank.equals("default"))panel.add(51,Material.REDSTONE_BLOCK,"Удалить группу",List.of("Напишите название группы для подтверждения"),()->prompt(p,"delete",rank));
        }else if(target!=null)panel.add(47,Material.WRITABLE_BOOK,"Личное право",List.of("Открыть каталог возможностей"),()->catalog(p,"user",target.toString()));
        else panel.add(47,Material.SPYGLASS,"Найти игрока",List.of("Введите ник или UUID, включая офлайн"),()->prompt(p,"search",""));
        panel.add(52,Material.COMPARATOR,"Настройки",List.of("Теги, приоритеты, лимит изменений"),()->settings(p,target,rank));
        panel.add(46,Material.BOOK,"Как выдать право?",List.of("Пример и инструкция"),()->{p.closeInventory();help(p,"rights");});
        panel.add(48,Material.BARRIER,"Закрыть",List.of(),p::closeInventory);
        panel.add(50,Material.BOOK,"Группы",List.of("Выберите группу для редактирования"),()->groupPanel(p,0));
        panel.add(49,Material.NETHER_STAR,"/j2k",List.of("Игроки и группы","/j2k edit <группа>","/j2k temp <ник> <группа> 7d"),()->screen(p,null,null,0));
        if(page*45+45<entries.size())panel.add(53,Material.ARROW,"→",List.of("Далее"),()->screen(p,target,rank,page+1));
        show(p,panel);
    }
    YamlConfiguration designer;
    final Ranks ui=new Ranks(this);
    public int configuredLimit(Player p,String feature){
        return getConfig().getInt("quotas."+p.getUniqueId()+"."+feature,getConfig().getInt("groups."+group(p)+".quotas."+feature,-1));
    }
    @EventHandler public void tree(PlayerCommandSendEvent e){if(!ui.donate())e.getCommands().removeIf(k->k.equals("donate")||k.endsWith(":donate"));}
    public boolean donateEnabled(){return ui.donate();}
    public String decoration(Player p){
        String g=primary(p.getUniqueId());
        String title=p.getPersistentDataContainer().getOrDefault(new NamespacedKey(this,"title"),org.bukkit.persistence.PersistentDataType.STRING,"");
        String text=title.isEmpty()||!title.equals("player")&&!p.hasPermission("j2k.title."+title)?"":designer.getString("titles."+title,"");
        return ChatColor.translateAlternateColorCodes('&',(designer.getBoolean("icons-enabled",false)?designer.getString("glyphs."+g,""):"")+(text.isBlank()?"":text+"&r "));
    }
    void preview(Player p,String rank,int page){
        Panel m=new Panel("Проверка • "+rank);var map=ui.permissions(rank);
        var list=new TreeSet<>(map.keySet());for(var perm:Bukkit.getPluginManager().getPermissions())list.add(perm.getName());
        var nodes=new ArrayList<>(list);
        for(int i=page*45;i<Math.min(nodes.size(),page*45+45);i++){
            String key=nodes.get(i);var r=map.get(key);var perm=Bukkit.getPluginManager().getPermission(key);
            boolean yes=r!=null?r.allow():perm!=null&&perm.getDefault().getValue(false);
            m.add(i%45,yes?Material.LIME_DYE:Material.RED_DYE,key,List.of(yes?"Доступно":"Нет доступа",r==null?"По умолчанию":r.from(),"Без личных прав и OP"),()->{});
        }
        m.add(47,Material.COMPASS,"Проверить команду",List.of("Введите команду без / • например home"),()->prompt(p,"preview",rank));ui.page(m,page,nodes.size(),n->preview(p,rank,n));m.add(49,Material.ARROW,"Выйти из проверки",List.of("Права администратора не менялись"),()->settings(p,null,rank));show(p,m);
    }
    void loadDesigner()throws Exception{
        InterfaceSkin.load(this);
        if(!Files.exists(path("designer.yml")))saveResource("designer.yml",false);
        var y=new YamlConfiguration();y.load(path("designer.yml").toFile());
        try(var in=new java.io.InputStreamReader(getResource("designer.yml"),java.nio.charset.StandardCharsets.UTF_8)){
            var defaults=YamlConfiguration.loadConfiguration(in);boolean changed=false;
            for(String k:List.of("icons-enabled","donate-enabled","glyphs","titles"))if(!y.contains(k)){y.set(k,defaults.get(k));changed=true;}
            if(changed)y.save(path("designer.yml").toFile());
        }
        var colors=y.getStringList("colors");
        require(!colors.isEmpty()&&colors.size()<=9&&colors.stream().allMatch(v->v.matches("[a-fA-F0-9]{6}")),"designer.yml: colors");
        require(y.getConfigurationSection("templates")!=null,"designer.yml: templates");designer=y;
    }
    String gradient(String text,String from,String to){
        int a=Integer.parseInt(from,16),b=Integer.parseInt(to,16);StringBuilder out=new StringBuilder();
        for(int i=0;i<text.length();i++){
            double t=i/(double)Math.max(1,text.length()-1);
            int color=0;
            for(int shift:new int[]{16,8,0})color|=((int)Math.round(((a>>shift)&255)*(1-t)+((b>>shift)&255)*t))<<shift;
            out.append("&x");for(char digit:String.format("%06x",color).toCharArray())out.append('&').append(digit);
            out.append(text.charAt(i));
        }
        return out.append("&r").toString();
    }
    void palette(Player p,String subject,String text,String from,String to){
        if(!p.hasPermission("j2k.admin"))return;
        boolean personal=subject.startsWith("@");String key=subject.substring(1);
        Panel m=new Panel("Цвет и градиент");var colors=designer.getStringList("colors");
        final String left=from==null?colors.getFirst():from,right=to==null?left:to;
        String sample=gradient(text,left,right);
        m.add(4,Material.NAME_TAG,sample+" &f"+(personal?name(UUID.fromString(key)):key),List.of("Предпросмотр • в TAB и чате","Верхний ряд — начало, нижний — конец"),()->{});
        for(int i=0;i<colors.size();i++){
            String color=colors.get(i);
            m.add(18+i,Material.GLOW_INK_SAC,gradient("■ #"+color,color,color),List.of("Начало градиента"),()->palette(p,subject,text,color,right));
            m.add(27+i,Material.INK_SAC,gradient("■ #"+color,color,color),List.of("Конец градиента"),()->palette(p,subject,text,left,color));
        }
        m.add(38,Material.WHITE_DYE,"Однотонный","Использовать первый цвет".lines().toList(),()->palette(p,subject,text,left,left));
        m.add(40,Material.LIME_CONCRETE,"Применить",List.of(sample),()->{edit(p,personal?"personalprefix":"prefix",key,sample);screen(p,null,null,0);});
        m.add(42,Material.WRITABLE_BOOK,"Изменить текст",List.of("До 16 символов"),()->prompt(p,"paint",subject));
        m.add(49,Material.BARRIER,"Отмена",List.of("Без сохранения"),p::closeInventory);show(p,m);
    }
    void templates(Player p,String group){
        if(!p.hasPermission("j2k.admin"))return;
        Panel m=new Panel("Создать • "+group);int slot=10;
        for(String code:designer.getConfigurationSection("templates").getKeys(false)){
            if(slot>=44)break;
            String k="templates."+code+".";
            var details=new ArrayList<String>();details.add("Вес • "+designer.getInt(k+"weight"));
            for(String n:designer.getStringList(k+"nodes"))details.add(meaning(n));
            details.add("Далее • цвет, значок и права");
            m.add(slot++,Material.BOOK,designer.getString(k+"title",code),details,()->{
                if(groups().contains(group)){p.sendMessage("Группа уже существует");return;}
                ui.wizard(p,group,code,designer.getStringList("colors").getFirst(),Material.NAME_TAG,new ArrayList<>(designer.getStringList(k+"nodes")));
            });
        }
        m.add(49,Material.ARROW,"Отмена",List.of(),()->groupPanel(p,0));show(p,m);
    }
    void importPanel(Player p){
        if(!p.isOp()||!p.hasPermission("j2k.admin"))return;
        try{
            var legacy=new YamlConfiguration();legacy.load(path("import.yml").toFile());
            Panel m=new Panel("Импорт групп");int slot=0;
            var source=legacy.getConfigurationSection("groups");require(source!=null,"Нужен раздел groups");
            for(String raw:source.getKeys(false)){
                if(slot>=45)break;
                String group=slug(raw);if(groups().contains(group))continue;
                var section=source.getConfigurationSection(raw);if(section==null)continue;
                var list=section.getStringList("permissions");
                String prefix=section.getString("options.prefix",section.getString("info.prefix",""));
                var hints=new ArrayList<String>();hints.add("Только прямые права и префикс • "+prefix);hints.addAll(list);hints.add("Нажмите для подтверждения");
                m.add(slot++,Material.BOOK,group,hints,()->{
                    Panel confirm=new Panel("Импорт "+group);
                    confirm.add(20,Material.LIME_CONCRETE,"Создать группу",hints,()->{
                        var args=new ArrayList<String>(List.of("legacy",group,prefix));args.addAll(list);edit(p,args.toArray(String[]::new));groupPanel(p,0);
                    });confirm.add(24,Material.BARRIER,"Отмена",List.of(),()->groupPanel(p,0));show(p,confirm);
                });
            }
            m.add(49,Material.ARROW,"Назад",List.of(),()->groupPanel(p,0));show(p,m);
        }catch(Exception ex){p.sendMessage("Проверьте J2KPerms/import.yml • "+ex.getMessage());}
    }
    void settings(Player p,UUID target,String rank){
        if(!p.hasPermission("j2k.admin"))return;
        Panel m=new Panel("Настройки");
        m.add(38,Material.BOOK,"История прав",List.of("Кто, кому и на какой срок"),()->ui.history(p,0));
        if(rank!=null||target!=null)m.add(40,Material.REPEATER,"Индивидуальные лимиты",List.of("Дома, приваты, лоты, заказы"),()->ui.limits(p,target!=null?target.toString():rank,target!=null));
        if(rank!=null)m.add(42,Material.SPYGLASS,"Проверить группу",List.of("Предпросмотр прав без OP"),()->preview(p,rank,0));
        if(designer.getBoolean("two-person",false))m.add(33,Material.BOOK,"Заявки на изменение",List.of("Требуется второй администратор"),()->approvals(p));
        String subject=rank==null?"@"+(target==null?p.getUniqueId():target):"#"+rank;
        m.add(31,Material.PAINTING,"Конструктор префикса",List.of("Введите текст • выберите два цвета","Пример перед применением"),()->prompt(p,"paint",subject));
        if(rank!=null){
            m.add(11,Material.NAME_TAG,"Тег группы",List.of("Сейчас • "+getConfig().getString("groups."+rank+".prefix",""),"Введите в чат &6[VIP] или clear"),()->prompt(p,"prefix",rank));
            m.add(15,Material.ANVIL,"Приоритет • "+weight(rank),List.of("Больше число — выше приоритет","Пример • 20"),()->prompt(p,"weight",rank));
        }else if(target!=null){
            m.add(13,Material.NAME_TAG,"Тег игрока • "+name(target),List.of("Личный тег заменяет групповой","Введите clear для сброса"),()->prompt(p,"personalprefix",target.toString()));
        }else{
            m.add(11,Material.NAME_TAG,"Мой тег",List.of("Пример • &b[Модератор]"),()->prompt(p,"personalprefix",p.getUniqueId().toString()));
            m.add(15,Material.BOOKSHELF,"Настройки групп",List.of("Выберите группу и откройте Настройки"),()->groupPanel(p,0));
            if(p.isOp())m.add(22,Material.CLOCK,"Изменений в минуту • "+getConfig().getInt("changes-per-minute",30),List.of("Лимит на каждого администратора","Введите число от 5 до 300"),()->prompt(p,"limit",""));
        }
        m.add(49,Material.ARROW,"Назад",List.of(),()->screen(p,target,rank,0));show(p,m);
    }
    record Prompt(String action,String subject){}
    final Map<UUID,Prompt> prompts=new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID,Long> lastClick=new HashMap<>();
    void prompt(Player p,String action,String subject){
        p.closeInventory();UUID id=p.getUniqueId();Prompt request=new Prompt(action,subject);prompts.put(id,request);
        p.sendMessage("§b"+switch(action){case "preview" -> "Команда без / • например home";case "paint" -> "Введите текст тега без кодов цвета, например [Лидер]";case "node","user" -> "Введите действие и право. Пример ниже"; case "prefix","personalprefix" -> "Введите тег, например &6[VIP] или clear для сброса";case "limit" -> "Введите число от 5 до 300";case "weight" -> "Введите вес группы, например 20";case "search" -> "Введите ник игрока";case "delete" -> "Для удаления напишите "+subject;default -> "Введите новое имя группы";});
        if(action.equals("user")||action.equals("node"))p.sendMessage(" §aallow j2k.chat.color");
        p.sendMessage(" §7Отмена • cancel   §8|   §760 секунд");
        Bukkit.getScheduler().runTaskLater(this,()->{if(prompts.get(id)==request){prompts.remove(id);Player q=Bukkit.getPlayer(id);if(q!=null)q.sendMessage("Время истекло");}},1200);
    }
    private void input(Player p,String text,Cancellable event,Set<?> viewers){
        Prompt req=prompts.remove(p.getUniqueId());
        if(req==null)return;
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(this,()->{
            if(p.isOnline() && Bukkit.getPlayer(p.getUniqueId())==p)answerPrompt(p,req,text.trim());
        });
    }
    private void answerPrompt(Player p,Prompt req,String answer){
        if(answer.equalsIgnoreCase("cancel")||!p.hasPermission("j2k.admin"))return;
        try{
            require(answer.length()<=128,"Слишком длинная строка");
            switch(req.action()){
                case "limit","weight","prefix","personalprefix" -> {
                    edit(p,req.action(),req.subject(),answer);screen(p,null,null,0);
                }
                case "search" -> screen(p,lookup(answer),null,0);
                case "preview" -> {
                    var cmd=Bukkit.getPluginCommand(answer);
                    require(cmd!=null,"Команда Bukkit не найдена");var rules=ui.permissions(req.subject());
                    String permission=cmd.getPermission();
                    boolean ok=permission==null||Arrays.stream(permission.split(";")).anyMatch(n->{
                        var r=rules.get(n);var perm=Bukkit.getPluginManager().getPermission(n);return r==null?perm!=null&&perm.getDefault().getValue(false):r.allow();
                    });
                    var feature=rules.get("mayak.feature."+cmd.getName());
                    p.sendMessage("§b"+req.subject()+" • /"+answer+" §7• "+(ok&&(feature==null||feature.allow())?"§aРазрешено":"§cЗапрещено"));
                    p.sendMessage("§7Проверены базовые права. Внутренние условия команды не выполнялись.");
                }
                case "paint" -> {require(answer.matches("[а-яА-ЯёЁa-zA-Z0-9 _★◆♛\\[\\]-]{1,16}")&&!answer.isBlank(),"1–16 символов");palette(p,req.subject(),answer,null,null);}
                case "create" -> templates(p,slug(answer));
                case "delete" -> {require(answer.equalsIgnoreCase(req.subject()),"Отменено");edit(p,"delete",req.subject(),"confirm");groupPanel(p,0);}
                default -> {
                    String[] parts=answer.split(" +");require(parts.length==2,"allow|deny|remove <право>");
                    edit(p,req.action(),req.subject(),parts[0],parts[1]);
                    if(req.action().equals("user"))screen(p,UUID.fromString(req.subject()),null,0);
                    else screen(p,null,req.subject(),0);
                }
            }
        }catch(IllegalArgumentException ex){p.sendMessage("§c"+ex.getMessage());}
    }
    void groupPanel(Player p,int page){
        Panel m=new Panel("Группы");var list=new ArrayList<>(groups());
        for(int i=page*45;i<Math.min(list.size(),page*45+45);i++){String g=list.get(i);m.add(i%45,ui.icon(g),g,commands(g),()->screen(p,null,g,0));}
        if(page>0)m.add(45,Material.ARROW,"←",List.of(),()->groupPanel(p,page-1));
        if(page*45+45<list.size())m.add(53,Material.ARROW,"→",List.of(),()->groupPanel(p,page+1));
        if(p.isOp())m.add(51,Material.HOPPER,"Импорт из YAML",List.of("Положите import.yml в папку J2KPerms","Группы PermissionsEx или GroupManager","Существующие группы пропускаются"),()->importPanel(p));
        m.add(47,Material.EMERALD,"Создать группу",List.of("Название в чат"),()->prompt(p,"create",""));
        m.add(48,Material.BARRIER,"Закрыть",List.of(),p::closeInventory);
        m.add(49,Material.NETHER_STAR,"Назад",List.of(),()->screen(p,null,null,0));show(p,m);
    }
    void show(Player p,Panel m){m.inventory=Labels.localize(m,m.inventory,m.heading,m.labels,english(p));screens.put(p.getUniqueId(),m);p.openInventory(m.inventory);}
    @EventHandler public void click(InventoryClickEvent e){
        var id=e.getWhoClicked().getUniqueId();
        var m=screens.get(id);
        if(m==null||!m.inventory.equals(e.getView().getTopInventory()))return;
        e.setCancelled(true);var action=m.buttons.get(e.getRawSlot());
        if(action==null||m.busy||e.getClick()!=ClickType.LEFT||lastClick.getOrDefault(id,0L)>now())return;
        lastClick.put(id,now()+150);
        m.busy=true;
        Bukkit.getScheduler().runTask(this,()->{
            m.busy=false;
            if(Bukkit.getPlayer(id)==e.getWhoClicked()&&m==screens.get(id)&&(m.playerView||e.getWhoClicked().hasPermission("j2k.admin")))action.run();
        });
    }
    @EventHandler public void close(InventoryCloseEvent e){
        var id=e.getPlayer().getUniqueId();var m=screens.get(id);
        if(m!=null&&m.inventory.equals(e.getInventory()))screens.remove(id);
    }
    @EventHandler public void drag(InventoryDragEvent e){if(screens.containsKey(e.getWhoClicked().getUniqueId()))e.setCancelled(true);}
    String arg(String[] a,int i){if(a.length<=i)throw new IllegalArgumentException("/j2k help");return a[i];}
    long millis(String duration){
        var m=DURATION.matcher(duration);
        require(m.matches(),"30m | 12h | 7d | 2w");
        return Long.parseLong(m.group(1))*switch(m.group(2)){case "m"->60000L;case "h"->3600000L;case "d"->86400000L;default->604800000L;};
    }
    void protect(CommandSender actor,UUID id){
        if(actor instanceof Player p){
            require(!id.equals(p.getUniqueId()),"Свои права меняйте из консоли");
            if(!p.isOp())require(!Bukkit.getOfflinePlayer(id).isOp()&&ranks(id).stream().mapToInt(this::weight).max().orElse(0)<=ranks(p.getUniqueId()).stream().mapToInt(this::weight).max().orElse(0),"Старшая группа");
        }
    }
    List<String> commands(String g){
        var list=new LinkedHashSet<String>();
        for(String rank:chain(g)){
            list.addAll(getConfig().getStringList("groups."+rank+".commands"));
            for(String n:getConfig().getStringList("groups."+rank+".nodes")){
                if(n.equals("mayak.use"))list.add("/menu /home /spawn /warp /setwarp /pay /kit");
                if(n.equals("mayak.claim"))list.add("/region");
                if(n.startsWith("mayak.kit."))list.add("/kit "+n.substring(10)+" (если включено)");
                if(n.startsWith("mayak.homes."))list.add("/sethome × "+n.substring(12));
                if(n.startsWith("mayak.claims."))list.add("/region × "+n.substring(13));
            }
        }
        return new ArrayList<>(list);
    }
    String meaning(String n){
        String key=n.replaceFirst("^-","");
        if(key.startsWith("mayak.homes."))return "Лимит домов • "+key.substring(12);
        if(key.startsWith("mayak.claims."))return "Лимит регионов • "+key.substring(13);
        if(key.startsWith("mayak.kit."))return "Набор /kit "+key.substring(10)+" при включённых рангах";
        return switch(key){
            case "mayak.feature.ah" -> "Выставлять и покупать лоты • /ah";
            case "mayak.feature.shop" -> "Торговцы и лавки • /shop";
            case "mayak.feature.clan" -> "Управлять кланом • /clan";
            case "mayak.use" -> "Основные команды • /menu /home /spawn /clan";
            case "mayak.claim" -> "Создание регионов • /region";
            case "mayak.admin" -> "Полный доступ к администрации Mayak";
            case "j2k.admin" -> "Управление правами всех игроков";
            case "j2k.chat.color" -> "Цветной текст в чате • &aПривет";
            case "j2k.chat.bold" -> "Жирный текст в чате • &lПривет";
            case "j2k.chat.magic" -> "Мерцающие символы • &k";
            default -> key;
        };
    }
    void describe(CommandSender s,UUID id){
        long left=getConfig().getLong("temporary."+id+".until")-now();if(left>0)left+=59999;
        s.sendMessage("§8━━━━  §b§l"+name(id)+"  §8┃ §f"+primary(id)+" §8━━━━");
        s.sendMessage(" §7Срок  §8› §f"+(left>0?left/86400000+" д "+left/3600000%24+" ч "+(left/60000%60)+" мин":"постоянно"));
        String prefix=getConfig().getString("prefixes."+id,"");
        if(!prefix.isBlank())s.sendMessage(" §7Личный тег  §8› "+ChatColor.translateAlternateColorCodes('&',prefix));
        var q=Bukkit.getPlayer(id);
        var map=effective(id,q==null?"":q.getWorld().getName());
        s.sendMessage(" §bВозможности");
        map.forEach((n,r)->{
            if(!r.allow()||n.endsWith(".*"))return;
            for(String prefixKey:List.of("mayak.homes.","mayak.claims.")){
                if(n.startsWith(prefixKey)&&n.substring(prefixKey.length()).matches("[0-9]{1,8}")){
                    int limit=Integer.parseInt(n.substring(prefixKey.length()));
                    if(map.entrySet().stream().anyMatch(e->e.getValue().allow()&&e.getKey().startsWith(prefixKey)&&e.getKey().substring(prefixKey.length()).matches("[0-9]{1,8}")&&Integer.parseInt(e.getKey().substring(prefixKey.length()))>limit))return;
                }
            }
            String text=meaning(n);
            if(!text.equals(n))s.sendMessage("  §a+ §f"+text);
        });
        for(String g:ranks(id))for(String line:getConfig().getStringList("groups."+g+".commands"))s.sendMessage("  §7• §f"+line);
        if(s.hasPermission("j2k.admin"))s.sendMessage(" §8Проверить право  §7/j2k check "+name(id)+" mayak.use");
    }
    boolean english(CommandSender s){
        if(!(s instanceof Player p))return true;
        var plugin=Bukkit.getPluginManager().getPlugin("Mayak");
        if(plugin!=null&&plugin.isEnabled())try{return (boolean)plugin.getClass().getMethod("english",Player.class).invoke(plugin,p);}
        catch(ReflectiveOperationException ignored){}
        return !p.getLocale().startsWith("ru");
    }
    void help(CommandSender s,String topic){
        boolean en=english(s);
        if(!en&&Set.of("rights","prefix","groups").contains(topic)){classicHelp(s,topic);return;}
        boolean admin=s.hasPermission("j2k.admin");
        var rows=List.of(
            "me|Мои права и срок|My rank and expiry",
            "help 2|Следующая страница|Next help page",
            "settings|Настройки и история|Settings and history",
            "approvals|Заявки на подтверждение|Review pending requests",
            "list|Список групп|List groups",
            "edit vip|Открыть редактор|Edit group",
            "stats|Численность групп|Group sizes",
            "node vip allow j2k.chat.color|Выдать право группе|Grant a group permission",
            "node vip deny j2k.chat.color|Запретить право|Explicitly deny",
            "node vip remove j2k.chat.color|Сбросить правило|Clear rule",
            "check Steve mayak.use|Источник права|Trace a permission",
            "user Steve allow mayak.use|Личное право|Personal permission",
            "world Steve allow mayak.use world|Право в мире|World permission",
            "timed Steve mayak.use 1d|Право на день|Grant for one day",
            "create builder|Создать группу|Create group",
            "set Steve vip|Назначить группу|Set primary group",
            "temp Steve vip 7d|Группа на неделю|Seven-day rank",
            "reset Steve|Вернуть базовую группу|Reset rank",
            "add Steve vip|Добавить группу|Add group",
            "remove Steve vip|Снять группу|Remove group",
            "parent vip add default|Добавить родителя|Add parent",
            "prefix vip &6[VIP]|Префикс группы|Group prefix",
            "suffix vip &7+|Суффикс группы|Group suffix",
            "weight vip 10|Приоритет группы|Group weight",
            "clone vip elite|Копия группы|Clone group",
            "rename vip elite|Переименовать группу|Rename group",
            "delete elite|Удалить группу|Delete group",
            "purge vip|Снять группу у всех|Remove group from everyone",
            "info Steve|Карточка игрока|Player details",
            "lsuser Steve|Сведения о правах|Permission details",
            "find mayak.use|Поиск права|Find permission",
            "reload|Перечитать настройки|Reload settings");
        int page=switch(topic){case "rights"->2;case "groups"->3;case "prefix"->4;default->topic.matches("[1-5]")?Integer.parseInt(topic):1;};
        if(!admin)page=1;
        s.sendMessage("§3◆ §bJ2KPerms §8│ §f"+(en?"Help":"Справка")+" "+page+"/"+(admin?5:1));
        for(String row:rows.subList((page-1)*7,admin?Math.min(rows.size(),page*7):1)){
            String[] parts=row.split("[|]");
            s.sendMessage(" §b/j2k "+parts[0]+" §8› §f"+parts[en?2:1]);
        }
        if(admin)s.sendMessage(" §7/j2k help 1–5   •   /prefix Steve &6[VIP]");
    }
    void classicHelp(CommandSender s,String topic){
        s.sendMessage("§8━━━━  §b§lJ2K §8┃ §fСправка  §8━━━━");
        if(!s.hasPermission("j2k.admin")){
            s.sendMessage(" §b/j2k me §8› §fМоя группа, срок и возможности");return;
        }
        switch(topic){
            case "rights" -> {
                s.sendMessage(" §fПраво открывает возможность игроку или группе.");
                s.sendMessage(" §7Например §bj2k.chat.color §7разрешает цветной чат.");
                s.sendMessage(" §aВыдать VIP  §f/j2k node vip allow j2k.chat.color");
                s.sendMessage(" §cЗапретить  §f/j2k node vip deny j2k.chat.color");
                s.sendMessage(" §eСбросить  §f/j2k node vip remove j2k.chat.color");
                s.sendMessage(" §7Для одного игрока замени §fnode vip §7на §fuser Steve");
                s.sendMessage(" §7Проверить  §f/j2k check Steve j2k.chat.color");
            }
            case "groups" -> {
                s.sendMessage(" §b/j2k create builder §8› §fСоздать группу");
                s.sendMessage(" §b/j2k set Steve builder §8› §fНазначить");
                s.sendMessage(" §b/j2k temp Steve vip 7d §8› §fVIP на неделю");
                s.sendMessage(" §b/j2k parent builder add vip §8› §fНаследовать VIP");
                s.sendMessage(" §b/j2k edit builder §8› §fИзменить права мышкой");
            }
            case "prefix" -> {
                s.sendMessage(" §b/prefix &6[Лидер] §8› §fЛичный тег");
                s.sendMessage(" §b/prefix Steve &a[Строитель] §8› §fТег игроку");
                s.sendMessage(" §b/prefix Steve clear §8› §fВернуть групповой тег");
                s.sendMessage(" §b/j2k prefix vip &6[VIP] §8› §fТег всей группе");
            }
            default -> {
                s.sendMessage(" §b/j2k §8› §fВыбрать игрока или группу");
                s.sendMessage(" §b/j2k me §8› §fВаши возможности");
                s.sendMessage(" §b/j2k settings §8› §fНастройки и теги");
                s.sendMessage(" §b/j2k help rights §8› §fКак выдать право");
                s.sendMessage(" §b/j2k help groups §8› §fГруппы и сроки");
                s.sendMessage(" §b/j2k help prefix §8› §fЦвета и теги");
                s.sendMessage(" §b/j2k stats §8› §fЧисло игроков в группах");
            }
        }
    }
    void catalog(Player p,String action,String subject){
        if(!p.hasPermission("j2k.admin"))return;
        Panel m=new Panel("Выберите возможность");
        m.add(45,Material.CHEST,"Все зарегистрированные права",List.of("Разделы по префиксу права"),()->ui.directory(p,action,subject,null,0));
        String path=action.equals("node")?"groups."+subject+".nodes":"personal."+subject;
        var direct=getConfig().getStringList(path);
        int slot=10;
        for(String n:catalogNodes()){
            if(slot>43)break;
            if(slot==17)slot=19;
            Material icon=direct.contains(n)?Material.LIME_DYE:direct.contains("-"+n)?Material.RED_DYE:Material.GRAY_DYE;
            m.add(slot++,icon,meaning(n),List.of(n,"Прямое правило • "+(direct.contains(n)?"разрешено":direct.contains("-"+n)?"запрещено":"нет"),"Нажмите для выбора действия"),()->{
                Panel select=new Panel("Изменить право");
                for(String op:List.of("allow","deny","remove")){
                    boolean allow=op.equals("allow"),deny=op.equals("deny");
                    select.add(allow?20:deny?22:24,allow?Material.LIME_CONCRETE:deny?Material.RED_CONCRETE:Material.GRAY_CONCRETE,
                        allow?"Разрешить":deny?"Запретить":"Сбросить",List.of(meaning(n),n,allow?"Выдать доступ":deny?"Добавить явный запрет":"Вернуть унаследованное значение"),()->{
                            edit(p,action,subject,op,n);catalog(p,action,subject);
                        });
                }
                select.add(49,Material.ARROW,"Назад",List.of(),()->catalog(p,action,subject));show(p,select);
            });
        }
        m.add(47,Material.WRITABLE_BOOK,"Другое право",List.of("В чат, например","allow j2k.chat.color"),()->prompt(p,action,subject));
        m.add(49,Material.ARROW,"Назад",List.of(),()->{if(action.equals("node"))screen(p,null,subject,0);else screen(p,UUID.fromString(subject),null,0);});
        m.add(51,Material.BARRIER,"Закрыть",List.of(),p::closeInventory);show(p,m);
    }
    final Map<UUID,Deque<Long>> edits=new HashMap<>();
    record Proposal(UUID actor,String[] args,long expires){}
    final Map<UUID,Proposal> proposals=new LinkedHashMap<>();
    void approvals(Player p){
        if(!p.hasPermission("j2k.admin"))return;
        proposals.values().removeIf(v->v.expires()<now());
        Panel m=new Panel("Подтверждения");int slot=0;
        for(var entry:proposals.entrySet()){
            if(slot>=45)break;
            UUID id=entry.getKey();Proposal proposal=entry.getValue();
            m.add(slot++,Material.PAPER,name(proposal.actor()),List.of(String.join(" ",proposal.args()),"Проверить предложение"),()->{
                Panel pick=new Panel("Проверка");
                pick.add(20,Material.LIME_CONCRETE,"Одобрить",List.of(String.join(" ",proposal.args())),()->{
                    var actor=Bukkit.getPlayer(proposal.actor());
                    if(actor==null||actor.getUniqueId().equals(p.getUniqueId())||!actor.hasPermission("j2k.admin")||proposal.expires()<now()||!proposals.remove(id,proposal)){p.sendMessage("Нужен другой администратор и автор онлайн");return;}
                    logChange(p.getName()+" approved "+id+" "+String.join(" ",proposal.args()));
                    applyChange(actor,proposal.args());approvals(p);
                });
                pick.add(24,Material.RED_CONCRETE,"Отклонить",List.of("Без применения"),()->{if(proposals.remove(id,proposal))logChange(p.getName()+" rejected "+id);approvals(p);});
                pick.add(49,Material.ARROW,"Назад",List.of(),()->approvals(p));show(p,pick);
            });
        }
        m.add(49,Material.ARROW,"Назад",List.of(),()->settings(p,null,null));show(p,m);
    }
    void edit(CommandSender s,String... a){
        if(!s.hasPermission("j2k.admin"))return;
        if(network.replica()){s.sendMessage("Права меняются на основном сервере");return;}
        if(s instanceof Player p&&designer.getBoolean("two-person",false)&&!a[0].equals("reload")){
            proposals.values().removeIf(v->v.expires()<now());
            if(proposals.size()>=45){s.sendMessage("Очередь заполнена");return;}
            if(Set.of("set","temp","user","personalprefix","reset","world","timed","add","remove").contains(a[0])&&a.length>=2)a[1]=lookup(a[1]).toString();
            UUID id=UUID.randomUUID();proposals.put(id,new Proposal(p.getUniqueId(),a.clone(),now()+300000));
            logChange(p.getName()+" proposed "+id+" "+String.join(" ",a));
            for(Player q:Bukkit.getOnlinePlayers())if(q.hasPermission("j2k.admin"))q.sendMessage("§bПредложение • /j2k approvals • 5 мин");return;
        }
        applyChange(s,a);
    }
    void applyChange(CommandSender s,String... a){
        if(!s.hasPermission("j2k.admin"))return;
        if(s instanceof Player p){
            var times=edits.computeIfAbsent(p.getUniqueId(),k->new ArrayDeque<>());
            while(!times.isEmpty()&&times.peekFirst()<now()-60000)times.removeFirst();
            if(times.size()>=getConfig().getInt("changes-per-minute",30)){p.sendMessage("Лимит изменений за минуту");return;}
            times.addLast(now());
        }
        String old=getConfig().saveToString();
        try{
            switch(a[0]){
                case "set","temp","reset" -> {
                    var uuid=lookup(arg(a,1));protect(s,uuid);String k="temporary."+uuid;
                    String next=a[0].equals("reset")?"default":check(arg(a,2));
                    if(a[0].equals("temp")){
                        String base=getConfig().getString(k+".base",getConfig().getString("users."+uuid,"default"));
                        getConfig().set(k+".base",base);getConfig().set(k+".until",now()+millis(arg(a,3)));
                    }else getConfig().set(k,null);
                    getConfig().set("users."+uuid,next);
                }
                case "add","remove" -> {
                    var id=lookup(arg(a,1));protect(s,id);
                    String g=check(arg(a,2));var list=getConfig().getStringList("extra."+id);
                    list.remove(g);if(a[0].equals("add"))list.add(g);getConfig().set("extra."+id,list);
                }
                case "timed" -> {
                    var id=lookup(arg(a,1));protect(s,id);
                    String k="timedNodes."+id+"."+UUID.randomUUID();
                    getConfig().set(k+".node",node(arg(a,2)));getConfig().set(k+".until",now()+millis(arg(a,3)));
                }
                case "weight" -> getConfig().set("groups."+check(arg(a,1))+".weight",Integer.parseInt(arg(a,2)));
                case "clone","rename","delete","purge" -> {
                    String g=check(arg(a,1));boolean copy=a[0].equals("clone")||a[0].equals("rename");
                    require(a[0].equals("clone")||!g.equals("default"),"default");
                    String next=copy?slug(arg(a,2)):"default";
                    if(copy){
                        require(!groups().contains(next),"Группа уже есть");
                        getConfig().createSection("groups."+next,getConfig().getConfigurationSection("groups."+g).getValues(false));
                    }else require(arg(a,2).equals("confirm"),"/j2k "+a[0]+" "+g+" confirm");
                    if(!a[0].equals("clone")){
                        require(!(s instanceof Player)||s.isOp(),"Только оператор или консоль");
                        for(String key:List.of("users","temporary","extra")){
                            var sec=getConfig().getConfigurationSection(key);if(sec==null)continue;
                            for(String id:sec.getKeys(false)){
                                String field=key.equals("temporary")?id+".base":id;
                                if(key.equals("extra")){
                                    var list=sec.getStringList(id);if(list.remove(g)){if(copy)list.add(next);sec.set(id,list);}
                                }else if(g.equals(sec.getString(field)))sec.set(field,next);
                            }
                        }
                        if(!a[0].equals("purge")){
                            for(String rank:groups()){
                                String k="groups."+rank+".parents";var list=getConfig().getStringList(k);
                                if(list.remove(g)){if(copy)list.add(next);getConfig().set(k,list);}
                            }
                            getConfig().set("groups."+g,null);
                        }
                    }
                }
                case "quota" -> {
                    String k;
                    if(arg(a,1).equals("user")){var id=lookup(arg(a,2));protect(s,id);k="personal."+id;}else k="groups."+check(arg(a,2))+".nodes";
                    String f=arg(a,3);require(ui.features.contains(f),"Лимит");int n=Integer.parseInt(arg(a,4));require(n>=0&&n<=9999,"0–9999");
                    String prefix="mayak."+f+".";var nodes=getConfig().getStringList(k);nodes.removeIf(v->v.startsWith(prefix)&&v.substring(prefix.length()).matches("[0-9]+"));
                    if(n>0)nodes.add(prefix+n);getConfig().set(k,nodes);
                    getConfig().set((a[1].equals("user")?"quotas."+lookup(a[2]):"groups."+check(a[2])+".quotas")+"."+f,n==0?null:n);
                }
                case "design" -> {
                    String group=slug(arg(a,1)),k="groups."+group+".";
                    require(!groups().contains(group),"Группа уже есть");String color=arg(a,3);
                    require(designer.getStringList("colors").contains(color),"Цвет");
                    getConfig().set(k+"icon",Material.valueOf(arg(a,4)).name());getConfig().set(k+"parents",List.of("default"));
                    getConfig().set(k+"weight",designer.getInt("templates."+slug(a[2])+".weight"));
                    getConfig().set(k+"nodes",List.of(Arrays.copyOfRange(a,5,a.length)));
                    getConfig().set(k+"prefix",gradient("["+group+"]",color,color)+" ");
                }
                case "legacy" -> {
                    require(s.isOp(),"Только оператор");
                    String g=slug(arg(a,1));require(!groups().contains(g),"Группа уже есть");String k="groups."+g+".";
                    String prefix=arg(a,2);require(prefix.length()<=80,"Префикс слишком длинный");
                    getConfig().set(k+"nodes",Arrays.asList(Arrays.copyOfRange(a,3,a.length)));getConfig().set(k+"parents",List.of("default"));getConfig().set(k+"prefix",prefix);
                }
                case "create" -> {
                    String k="groups."+slug(arg(a,1));
                    require(!getConfig().contains(k),"Группа уже есть");
                    String preset=a.length>2?"templates."+slug(a[2])+".":"templates.empty.";
                    getConfig().set(k+".nodes",designer.getStringList(preset+"nodes"));getConfig().set(k+".parents",List.of("default"));
                    getConfig().set(k+".weight",designer.getInt(preset+"weight"));
                    getConfig().set(k+".prefix","&7["+a[1]+"] &f");getConfig().set(k+".suffix","");
                }
                case "limit" -> {require(s.isOp(),"Только оператор");int value=Integer.parseInt(arg(a,2));require(value>=5&&value<=300,"5–300");getConfig().set("changes-per-minute",value);}
                case "personalprefix" -> {
                    var uuid=lookup(arg(a,1));String value=arg(a,2);
                    if(!(s instanceof Player actor)||!actor.getUniqueId().equals(uuid))protect(s,uuid);
                    require((value.length()<=48||value.length()<=242&&value.startsWith("&x"))&&!value.contains("{")&&!value.contains("}"),"Максимум 48 символов без скобок { }");
                    getConfig().set("prefixes."+uuid,value.equalsIgnoreCase("clear")?null:value+" ");
                }
                case "prefix","suffix" -> {
                    String g=check(arg(a,1));arg(a,2);
                    getConfig().set("groups."+g+"."+a[0],a[2].equals("clear")?"":String.join(" ",Arrays.copyOfRange(a,2,a.length))+" ");
                }
                case "parent" -> {
                    String k="groups."+check(arg(a,1))+".parents";
                    require(!a[1].equalsIgnoreCase("default"),"default");
                    String op=arg(a,2);
                    var list=getConfig().getStringList(k);
                    if(op.equals("add")||op.equals("remove")){String parent=check(arg(a,3));list.remove(parent);if(op.equals("add"))list.add(parent);}
                    else list=op.equals("clear")?List.of():List.of(check(op));
                    getConfig().set(k,list);
                }
                case "node","user","world" -> {
                    if(!a[0].equals("node"))protect(s,lookup(arg(a,1)));
                    String k=a[0].equals("node")?"groups."+check(arg(a,1))+".nodes":"personal."+lookup(arg(a,1));
                    if(a[0].equals("world"))k="worldNodes."+lookup(a[1])+"."+slug(arg(a,4));
                    String n=node(arg(a,3));var list=getConfig().getStringList(k);
                    list.removeIf(v->v.equalsIgnoreCase(n)||v.equalsIgnoreCase("-"+n));
                    switch(a[2]){
                        case "allow" -> list.add(n);
                        case "deny" -> list.add("-"+n);
                        case "remove" -> {}
                        default -> throw new IllegalArgumentException("allow | deny | remove");
                    }
                    getConfig().set(k,list);
                }
                case "reload" -> {
                    io.submit(()->{}).get(5,java.util.concurrent.TimeUnit.SECONDS);require(saveError==null,"Ошибка сохранения");loadFiles();
                }
                default -> throw new IllegalArgumentException("/j2k help");
            }
            validate();
            if(s instanceof Player actor){
                var rule=effective(actor.getUniqueId(),actor.getWorld().getName()).get("j2k.admin");
                var own=attached.get(actor.getUniqueId());
                require(rule==null?own==null||!Boolean.TRUE.equals(own.getPermissions().get("j2k.admin")):rule.allow(),"Нельзя снять собственные права администратора");
            }
            if(!a[0].equals("reload")){
                var history=getConfig().getStringList("rankHistory");
                history.add(java.time.Instant.now().toString()+"|"+s.getName()+"|"+String.join(" ",a).replace('|',' '));
                if(history.size()>500)history.removeFirst();getConfig().set("rankHistory",history);snapshot(true);
            }
        }catch(Exception e){
            try{getConfig().loadFromString(old);}catch(Exception err){throw new IllegalStateException(err);}
            s.sendMessage("§c"+e.getMessage());return;
        }
        refresh();
        logChange(s.getName()+" /j2k "+String.join(" ",a));
        if(Set.of("set","temp","reset","add","remove").contains(a[0])){var q=Bukkit.getPlayer(lookup(a[1]));if(q!=null)q.sendMessage("§bГруппы • "+ranks(q.getUniqueId()));}
        getLogger().info(s.getName()+" /j2k "+String.join(" ",a));
        s.sendMessage("§bJ2KPerms §8› §f✓ "+String.join(" ",a));
    }
    public boolean onCommand(CommandSender s,Command c,String label,String[] a){
        try{
            if(c.getName().equals("donate")||c.getName().equals("titles")){
                if(s instanceof Player viewer){if(c.getName().equals("titles"))ui.titles(viewer);else if(ui.donate())ui.compare(viewer,0);else viewer.sendMessage("Раздел выключен");}return true;
            }
            if(c.getName().equals("prefix")){
                if(!s.hasPermission("j2k.admin"))return true;
                if(a.length==0){help(s,"prefix");return true;}
                UUID id;String value;
                if(a.length==1&&s instanceof Player actor){id=actor.getUniqueId();value=a[0];}
                else {id=lookup(a[0]);arg(a,1);value=String.join(" ",Arrays.copyOfRange(a,1,a.length));}
                edit(s,"personalprefix",id.toString(),value);return true;
            }
            if(a.length>0&&a[0].equalsIgnoreCase("help")){help(s,a.length>1?a[1]:"");return true;}
            if(a.length==1&&a[0].equalsIgnoreCase("me")&&s instanceof Player p){describe(p,p.getUniqueId());return true;}
            if(!s.hasPermission("j2k.admin")){s.sendMessage("/j2k me");return true;}
            if(a.length==0&&s instanceof Player p){screen(p,null,null,0);return true;}
            String sub=a.length==0?"help":a[0];
            switch(sub){
                case "help" -> help(s,"");
                case "list" -> {for(String g:groups())s.sendMessage(" §b"+g+" §8› §7/j2k edit "+g);}
                case "info","lsuser" -> describe(s,lookup(arg(a,1)));
                case "stats" -> {var sec=getConfig().getConfigurationSection("names");for(String g:groups())s.sendMessage(g+" • "+(sec==null?0:sec.getKeys(false).stream().filter(id->ranks(UUID.fromString(id)).contains(g)).count()));}
                case "find" -> {
                    String n=node(arg(a,1));
                    for(String g:groups()){var map=new HashMap<String,Rule>();addRules(map,getConfig().getStringList("groups."+g+".nodes"),g);if(map.containsKey(n))s.sendMessage(map.get(n).toString());}
                    for(Player p:Bukkit.getOnlinePlayers())if(p.hasPermission(n))s.sendMessage("+ "+p.getName());
                }
                case "check" -> {
                    var id=lookup(arg(a,1));String n=node(arg(a,2));var q=Bukkit.getPlayer(id);
                    var rule=effective(id,q==null?"":q.getWorld().getName()).get(n);
                    s.sendMessage(name(id)+" • "+n+" • "+(q==null?"offline":q.hasPermission(n))+" • "+(rule==null?"Bukkit / другое":rule.from()+" = "+rule.allow()));
                }
                case "approvals" -> {if(s instanceof Player p)approvals(p);}
                case "settings" -> {if(s instanceof Player p)settings(p,null,null);}
                case "edit" -> {if(s instanceof Player p)screen(p,null,check(arg(a,1)),0);}
                default -> edit(s,a);
            }
        }catch(IllegalArgumentException e){s.sendMessage(e.getMessage());}
        return true;
    }
    public List<String> onTabComplete(CommandSender s,Command c,String label,String[] a){
        if(!c.getName().equals("j2k")&&!c.getName().equals("prefix"))return List.of();
        if(!s.hasPermission("j2k.admin"))return a.length==1?List.of("me","help").stream().filter(n->n.startsWith(a[0])).toList():List.of();
        if(c.getName().equals("prefix"))return a.length==1?null:List.of("clear","&6[VIP]","&b[Premium]");
        if(a.length==2&&a[0].equals("help"))return List.of("groups","rights","prefix","1","2","3","4","5");
        if(a.length>0&&((a.length==4&&Set.of("node","user","world").contains(a[0]))||(a.length==3&&Set.of("check","timed").contains(a[0]))||(a.length==2&&a[0].equals("find"))))
            return Bukkit.getPluginManager().getPermissions().stream().map(org.bukkit.permissions.Permission::getName).filter(n->n.startsWith(a[a.length-1])).sorted().toList();
        Collection<String> options=switch(a.length){
            case 1 -> List.of("approvals","settings","me","add","remove","world","timed","check","stats","find","weight","clone","rename","purge","delete","lsuser","set","reset","temp","info","create","edit","prefix","suffix","list","reload","node","parent","user","help");
            case 2 -> Set.of("check","world","lsuser","timed","add","remove","set","temp","info","reset","user").contains(a[0])?Bukkit.getOnlinePlayers().stream().map(Player::getName).toList():groups();
            case 3 -> a[0].equals("parent")?List.of("add","remove","clear"):Set.of("user","world","node").contains(a[0])?List.of("allow","deny","remove"):groups();
            case 4 -> a[0].equals("parent")?groups():List.of("1h","7d","30d");
            default -> List.of();
        };
        return options.stream().filter(v->v.toLowerCase(Locale.ROOT).startsWith(a[a.length-1].toLowerCase(Locale.ROOT))).toList();
    }
}




