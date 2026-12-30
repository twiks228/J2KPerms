package dev.j2k;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import dev.j2k.J2KPerms.Panel;

final class Ranks {
    final J2KPerms j;
    Ranks(J2KPerms j){this.j=j;}
    final List<String> features=List.of("homes","claims","lots","orders");
    final List<String> labels=List.of("Дома","Приваты","Лоты","Заказы");
    boolean donate(){return j.designer.getBoolean("donate-enabled",true);}
    Material icon(String group){
        Material m=Material.matchMaterial(j.getConfig().getString("groups."+group+".icon","NAME_TAG"));
        return m==null||!m.isItem()||m.isAir()?Material.NAME_TAG:m;
    }
    void page(Panel m,int n,int size,java.util.function.IntConsumer nav){
        if(n>0)m.add(45,Material.ARROW,"←",List.of(),()->nav.accept(n-1));
        if((n+1)*45<size)m.add(53,Material.ARROW,"→",List.of(),()->nav.accept(n+1));
    }
    void wizard(Player p,String g,String preset,String color,Material icon,List<String> nodes){
        Panel m=new Panel("Новая группа • "+g);
        var colors=j.designer.getStringList("colors");
        for(int i=0;i<colors.size();i++){String hex=colors.get(i);m.add(i,Material.GLOW_INK_SAC,j.gradient("■ "+hex,hex,hex),List.of("1 • Цвет тега"),()->wizard(p,g,preset,hex,icon,nodes));}
        int slot=10;
        for(var mat:List.of(Material.NAME_TAG,Material.GOLD_INGOT,Material.DIAMOND,Material.EMERALD,Material.NETHER_STAR,Material.SHIELD,Material.BEACON)){
            m.add(slot++,mat,"2 • Выбрать значок",List.of(),()->wizard(p,g,preset,color,mat,nodes));
        }
        slot=18;
        for(String node:j.designer.getStringList("catalog")){
            if(slot>=45)break;
            m.add(slot++,nodes.contains(node)?Material.LIME_DYE:Material.GRAY_DYE,j.meaning(node),List.of("3 • Включить или убрать",node),()->{
                if(!nodes.remove(node))nodes.add(node);wizard(p,g,preset,color,icon,nodes);
            });
        }
        m.add(49,icon,j.gradient("["+g+"]",color,color),List.of("Прямых прав • "+nodes.size(),"Наследование • default","Нажмите для создания"),()->{
            var args=new ArrayList<>(List.of("design",g,preset,color,icon.name()));args.addAll(nodes);
            j.edit(p,args.toArray(String[]::new));j.groupPanel(p,0);
        });
        m.add(47,Material.ARROW,"Назад",List.of(),()->j.templates(p,g));j.show(p,m);
    }
    void limits(Player p,String subject,boolean user){
        Panel m=new Panel("Лимиты • "+(user?j.name(UUID.fromString(subject)):subject));
        String k=user?"personal."+subject:"groups."+subject+".nodes";
        for(int i=0;i<4;i++){
            String f=features.get(i),prefix="mayak."+f+".";
            int n=j.getConfig().getStringList(k).stream().filter(v->v.startsWith(prefix)&&v.substring(prefix.length()).matches("[0-9]{1,4}")).mapToInt(v->Integer.parseInt(v.substring(prefix.length()))).max().orElse(0);
            m.add(11+i,Material.PAPER,labels.get(i)+" • "+(n==0?"базовый":n),List.of("Показано прямое правило","Личная настройка важнее группы","Нажмите для сброса правила"),()->{j.edit(p,"quota",user?"user":"group",subject,f,"0");limits(p,subject,user);});
            for(int d:new int[]{-1,1})m.add((d<0?20:29)+i,d<0?Material.RED_DYE:Material.LIME_DYE,labels.get(i)+(d<0?" −1":" +1"),List.of("От 1 до 9999"),()->{
                j.edit(p,"quota",user?"user":"group",subject,f,""+Math.clamp(n+d,0,9999));limits(p,subject,user);
            });
        }
        m.add(49,Material.ARROW,"Назад",List.of(),()->j.settings(p,user?UUID.fromString(subject):null,user?null:subject));j.show(p,m);
    }
    void directory(Player p,String action,String subject,String category,int page){
        if(!p.hasPermission("j2k.admin"))return;
        var categories=new TreeMap<String,List<Permission>>();
        for(var perm:Bukkit.getPluginManager().getPermissions()){
            String key=perm.getName().split("[.]")[0];
            categories.computeIfAbsent(key,x->new ArrayList<>()).add(perm);
        }
        Panel m=new Panel(category==null?"Права по разделам":category);
        var groups=new ArrayList<>(categories.keySet());var perms=categories.getOrDefault(category==null?"":category,new ArrayList<>());
        perms.sort(Comparator.comparing(Permission::getName));
        int size=category==null?groups.size():perms.size();
        for(int i=page*45;i<Math.min(size,page*45+45);i++){
            if(category==null){
                String g=groups.get(i);m.add(i%45,Material.BOOK,g,List.of("Прав • "+categories.get(g).size()),()->directory(p,action,subject,g,0));
            }else{
                var perm=perms.get(i);String node=perm.getName();
                m.add(i%45,Material.PAPER,node,List.of(perm.getDescription(),"По умолчанию • "+perm.getDefault(),"Нажмите для управления"),()->{
                    Panel pick=new Panel("Правило");
                    int s=20;for(String op:List.of("allow","deny","remove")){
                        pick.add(s,op.equals("allow")?Material.LIME_DYE:op.equals("deny")?Material.RED_DYE:Material.GRAY_DYE,op.equals("allow")?"Разрешить":op.equals("deny")?"Запретить":"Сбросить",List.of(node,"Проверьте назначение права"),()->{
                            j.edit(p,action,subject,op,node);directory(p,action,subject,category,page);
                        });s+=2;
                    }
                    pick.add(49,Material.ARROW,"Назад",List.of(),()->directory(p,action,subject,category,page));j.show(p,pick);
                });
            }
        }
        page(m,page,size,n->directory(p,action,subject,category,n));
        m.add(49,Material.ARROW,"Назад",List.of(),()->{if(category==null)j.catalog(p,action,subject);else directory(p,action,subject,null,0);});j.show(p,m);
    }
    Map<String,J2KPerms.Rule> permissions(String g){
        Map<String,J2KPerms.Rule> map=new LinkedHashMap<>();
        for(String rank:j.chain(g))j.addRules(map,j.getConfig().getStringList("groups."+rank+".nodes"),rank);
        return map;
    }
    void compare(Player p,int page){
        Panel m=new Panel("Сравнение привилегий");m.playerView=true;
        var groups=new ArrayList<>(j.groups());groups.removeIf(g->!j.getConfig().getBoolean("groups."+g+".public",true));groups.sort(Comparator.comparingInt(j::weight));
        for(int i=page*7;i<Math.min(groups.size(),page*7+7);i++){
            int col=i%7+1;String g=groups.get(i);var rules=permissions(g);
            var lore=new ArrayList<>(j.getConfig().getStringList("groups."+g+".description"));lore.addAll(j.commands(g));
            m.add(col,icon(g),j.getConfig().getString("groups."+g+".prefix","")+g,lore,()->{var view=new Panel("Возможности • "+g);view.playerView=true;int row=0;for(String line:lore)if(row<45)view.add(row++,Material.PAPER,line,List.of(),()->{});view.add(49,Material.ARROW,"Назад",List.of(),()->compare(p,page));j.show(p,view);});
            for(int r=0;r<4;r++){
                String key="mayak."+features.get(r)+".";
                int n=rules.entrySet().stream().filter(e->e.getValue().allow()&&e.getKey().startsWith(key)&&e.getKey().substring(key.length()).matches("[0-9]{1,4}")).mapToInt(e->Integer.parseInt(e.getKey().substring(key.length()))).max().orElse(0);
                m.add(col+9*(r+1),List.of(Material.RED_BED,Material.IRON_BLOCK,Material.CHEST,Material.BOOK).get(r),labels.get(r)+" • "+(n==0?"базовый":n),List.of(g,"Квота группы без личных прав"),()->{});
            }
        }
        if(page>0)m.add(45,Material.ARROW,"←",List.of(),()->compare(p,page-1));
        if((page+1)*7<groups.size())m.add(53,Material.ARROW,"→",List.of(),()->compare(p,page+1));
        m.add(49,Material.BARRIER,"Закрыть",List.of(),p::closeInventory);j.show(p,m);
    }
    void titles(Player p){
        Panel m=new Panel("Личные титулы");m.playerView=true;int slot=10;
        var titles=j.designer.getConfigurationSection("titles");if(titles!=null)for(String id:titles.getKeys(false)){
            if(slot>=45)break;
            if(!id.equals("player")&&!p.hasPermission("j2k.title."+id))continue;
            m.add(slot++,Material.NAME_TAG,titles.getString(id,""),List.of("Показывать перед ником"),()->choose(p,id));
        }
        m.add(49,Material.BARRIER,"Снять титул",List.of(),()->choose(p,""));j.show(p,m);
    }
    void choose(Player p,String title){
        if(!title.isEmpty()&&!title.equals("player")&&!p.hasPermission("j2k.title."+title))return;
        p.getPersistentDataContainer().set(new NamespacedKey(j,"title"),org.bukkit.persistence.PersistentDataType.STRING,title);p.closeInventory();
    }
    void history(Player p,int page){
        var rows=j.getConfig().getStringList("rankHistory");Collections.reverse(rows);Panel m=new Panel("Изменения • "+rows.size());
        for(int i=page*45;i<Math.min(rows.size(),page*45+45);i++){
            String[] parts=rows.get(i).split("[|]",3);if(parts.length<3)continue;
            m.add(i%45,Material.BOOK,parts[1],List.of(parts[0],parts[2]),()->p.sendMessage(String.join(" • ",parts)));
        }
        page(m,page,rows.size(),n->history(p,n));m.add(49,Material.ARROW,"Назад",List.of(),()->j.settings(p,null,null));j.show(p,m);
    }
}
