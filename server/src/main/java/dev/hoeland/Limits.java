package dev.hoeland;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.*;

/** Main thread only. Missing fields inherit server defaults, including future config changes. */
final class Limits {
    enum Field {
        COUNT("领地数量",0,9999), SIDE("最大边长",1,512), VOLUME("最大体积",1,134217728);
        final String title;
        final int min,max;
        Field(String title,int min,int max){this.title=title;this.min=min;this.max=max;}
        boolean valid(int n){return n>=min && n<=max;}
        int defaultValue(Settings cfg){
            return this==COUNT ? cfg.maxClaims : this==SIDE ? cfg.maxSide : cfg.maxVolume;
        }
    }

    private final Path file;
    private final Map<UUID,EnumMap<Field,Integer>> values=new HashMap<>();
    private final Map<UUID,String> names=new HashMap<>();
    // Keep the revision after a reset: stale menus must never overwrite a later reset.
    private final Map<UUID,Long> versions=new HashMap<>();
    private boolean broken;

    Limits(Path directory) {
        file=directory.resolve("player-limits.properties");
        if (Files.notExists(file)) return;
        try (InputStream in=Files.newInputStream(file)) {
            Properties data=new Properties();
            data.load(in);
            for(String key:data.stringPropertyNames()){
                int dot=key.indexOf('.');
                UUID id=UUID.fromString(key.substring(0,dot));
                String part=key.substring(dot+1), value=data.getProperty(key);
                if(part.equals("player")){names.put(id,value);continue;}
                Field f=Field.valueOf(part);
                int n=Integer.parseInt(value);
                if(!f.valid(n))throw new IOException("Invalid cap "+key);
                values.computeIfAbsent(id,u->new EnumMap<>(Field.class)).put(f,n);
            }
            names.keySet().retainAll(values.keySet());
            for(UUID id:values.keySet()) names.putIfAbsent(id,id.toString());
        }catch(IOException | RuntimeException e){
            // Never disable existing claim protection or overwrite a damaged override file.
            broken=true;
            names.clear();values.clear();
            Logger.getLogger("HoeLand").log(Level.SEVERE,"个人限额读取失败，暂停新圈地和限额修改。请检查 "+file,e);
        }
    }

    Map<UUID,String> names(){return Collections.unmodifiableMap(names);}
    long revision(UUID id){return versions.getOrDefault(id,0L);}
    boolean custom(UUID id,Field field){return values.containsKey(id) && values.get(id).containsKey(field);}
    int get(UUID id,Field field,Settings cfg){
        return custom(id,field) ? values.get(id).get(field) : field.defaultValue(cfg);
    }

    String reject(UUID id,Settings cfg,int owned,Box box){
        if(broken)return "个人限额暂不可用，请联系管理员。";
        int count=get(id,Field.COUNT,cfg), side=get(id,Field.SIDE,cfg), volume=get(id,Field.VOLUME,cfg);
        if(count==0)return "管理员已暂停你新建领地的权限。";
        if(owned>=count)return "领地已达 "+count+" 块上限。";
        if(!box.fits(side))return "单边不能超过 "+side+" 格。";
        if(box.volume()>volume)return "体积 "+box.volume()+" 格，超过 "+volume+" 格上限。";
        return null;
    }

    /** Null value means inherit, null field means reset all fields for just this UUID. */
    boolean change(UUID id,String playerName,Field field,Integer value,long expectedRevision) throws IOException {
        if(broken)throw new IOException("Repair "+file+" and restart first");
        if(id==null || playerName==null || revision(id)!=expectedRevision
                || (value!=null && (field==null || !field.valid(value))))return false;
        EnumMap<Field,Integer> next=new EnumMap<>(Field.class);
        if(field!=null){
            if(values.containsKey(id))next.putAll(values.get(id));
            if(value==null)next.remove(field);else next.put(field,value);
        }
        Properties data=new Properties();
        for(Map.Entry<UUID,EnumMap<Field,Integer>> entry:values.entrySet()){
            UUID who=entry.getKey();
            if(!who.equals(id))put(data,who,names.get(who),entry.getValue());
        }
        if(!next.isEmpty())put(data,id,playerName,next);
        Path tmp=Files.createTempFile(file.getParent(),"limits-", ".tmp");
        try{
            try(OutputStream out=Files.newOutputStream(tmp)){
                data.store(out,"HoeLand per-player caps. Omitted fields use global defaults.");
            }
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(tmp);}
        if(next.isEmpty()){values.remove(id);names.remove(id);}
        else{values.put(id,next);names.put(id,playerName);}
        versions.put(id,expectedRevision+1);
        return true;
    }

    private static void put(Properties data,UUID id,String name,Map<Field,Integer> fields){
        data.setProperty(id+".player",name);
        for(Map.Entry<Field,Integer> e:fields.entrySet())data.setProperty(id+"."+e.getKey().name(),e.getValue().toString());
    }
}
