package dev.hoeland;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import com.google.gson.*;

final class Data {
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private JsonObject root=new JsonObject();
    void load(File file) throws IOException {root=JsonParser.parseString(Files.readString(file.toPath())).getAsJsonObject();}
    void save(File file) throws IOException { Files.writeString(file.toPath(),GSON.toJson(root)); }
    JsonElement get(String key) {
        JsonElement e=root;
        for(String part:key.split("\\.")) {
            if(e==null || !e.isJsonObject()) return null;
            e=e.getAsJsonObject().get(part);
        }
        return e;
    }
    boolean contains(String key) {return get(key)!=null;}
    Set<String> keys(String key){return get(key).getAsJsonObject().keySet();}
    void set(String key,Object value) {
        JsonObject e=root;
        String[] parts=key.split("\\.");
        for(int i=0;i<parts.length-1;i++){
            if(!e.has(parts[i])) e.add(parts[i],new JsonObject());
            e=e.getAsJsonObject(parts[i]);
        }
        e.add(parts[parts.length-1],GSON.toJsonTree(value));
    }
    String getString(String key){return getString(key,null);}
    String getString(String key,String fallback){return contains(key)?get(key).getAsString():fallback;}
    int getInt(String key){return get(key).getAsInt();}
    int getInt(String key,int fallback){return contains(key)?getInt(key):fallback;}
    boolean isInt(String key){return contains(key)&&get(key).getAsJsonPrimitive().isNumber();}
    boolean getBoolean(String key,boolean fallback){return contains(key)?get(key).getAsBoolean():fallback;}
    List<String> getStringList(String key) {
        List<String> result=new ArrayList<>();
        if(contains(key)) for(JsonElement e:get(key).getAsJsonArray()) result.add(e.getAsString());
        return result;
    }
}
