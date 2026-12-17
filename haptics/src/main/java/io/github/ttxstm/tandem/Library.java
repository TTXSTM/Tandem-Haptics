package io.github.ttxstm.tandem;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;
import java.nio.file.*;
import static io.github.ttxstm.tandem.Feedback.*;

/** Private per-event overrides. Never saves a device, approval, connection, world name or capture history. */
final class Library {
    private static final Pattern ID=Pattern.compile("(?:[a-z0-9_.-]{1,100}:[a-z0-9_./-]{1,180}|@[a-z0-9_.-]{1,100}:[a-zA-Z0-9_./-]{1,180})");
    private final Map<String,Effect> changes=new HashMap<>(), imported=new HashMap<>();
    private final Path file, profile;
    private final Map<String,int[]> timelines=new HashMap<>();
    String preset="";
    final NavigableSet<String> catalog=new TreeSet<>();
    final LinkedHashSet<String> history=new LinkedHashSet<>();
    private static final Map<String,Cue> BUILTIN=new LinkedHashMap<>();
    static {for(Cue c:Cue.values()) BUILTIN.put(c.id(),c);}
    private static final Effect CUSTOM=new Effect(false,1,340,0);
    boolean dirty, failed, inputError;
    boolean blend=true;
    void blend(boolean enabled){blend=enabled;dirty=true;}
    private boolean configError;
    Library(Path dir) {
        file=dir.resolve("tandem-v2.properties");
        profile=dir.resolve("tandem-sounds.txt");
        try {
            if(Files.isRegularFile(file)) {
                if(Files.size(file)>1048576)throw new IOException();
                Properties p=new Properties();
                try(InputStream in=Files.newInputStream(file)){p.load(in);}
                blend=!"false".equalsIgnoreCase(p.getProperty("blendVibration"));
                for(String id:p.stringPropertyNames()){
                    if(!BUILTIN.containsKey(id)&&!custom(id))continue;
                    try{changes.put(id,Effect.parse(p.getProperty(id)));if(custom(id))catalog.add(id);}
                    catch(IllegalArgumentException ex){configError=true;}
                }
            }
        } catch(IOException|IllegalArgumentException ex){failed=true;inputError=true;}
        reload();
    }
    static boolean custom(String id) {
        if(id==null)return false;
        if(id.startsWith("!")){
            id=id.substring(1);
            if(id.startsWith("@"))return false;
        }
        return !id.startsWith("minecraft:") && !id.startsWith("@minecraft:") && ID.matcher(id).matches();
    }
    static Cue cue(String key){return BUILTIN.get(key);}
    static String label(String key,boolean ru) {
        Cue c=BUILTIN.get(key);
        if(c!=null)return ru?c.ru:c.en;
        return key.startsWith("!") || key.startsWith("@") ? key.substring(1) : key;
    }
    void discover(String id){if(catalog.size()<30000 && custom(id))catalog.add(id);}
    void forget(){
        history.clear();
        catalog.clear();
        for(String id:changes.keySet())if(custom(id))catalog.add(id);
        catalog.addAll(imported.keySet());
    }
    void remember(String id){
        if(!custom(id))return;
        discover(id);
        history.remove(id);history.addFirst(id);
        if(history.size()>160)history.removeLast();
    }
    void reload() {
        inputError=failed||configError;
        timelines.clear();preset="";
        imported.clear();
        try {
            if(!Files.isRegularFile(profile))return;
            if(Files.isSymbolicLink(profile)||Files.size(profile)>=32768)throw new IOException();
            for(String raw:Files.readAllLines(profile)) {
                String line=raw.strip();
                if(line.matches("# Tandem: [a-zA-Z0-9 ._()-]{1,60}"))preset=line.substring(10);
                if(line.isBlank()||line.startsWith("#"))continue;
                String[] p=line.split("\\s+");
                boolean delayed=p.length==4 && p[0].startsWith("@");
                if(!custom(p[0])||p[0].startsWith("!")||p.length!=1 && p.length!=3 && !delayed){inputError=true;continue;}
                try{
                    Effect e=p.length==1?CUSTOM.toggle():new Effect(true,Integer.parseInt(p[1]),Integer.parseInt(p[2]),0,
                        delayed?Integer.parseInt(p[3]):0);
                    imported.put(p[0],e);catalog.add(p[0]);
                }catch(IllegalArgumentException ex){inputError=true;}
            }
            loadTimeline(profile.resolveSibling("tandem-timeline.txt"));
        }catch(IOException ex){inputError=true;}
    }
    // A timeline cannot enable an event. Only an explicit animation in the
    // companion profile may own one. Modifying the first marker exits the preset.
    private void loadTimeline(Path path)throws IOException{
        if(Files.notExists(path))return;
        if(Files.isSymbolicLink(path)||!Files.isRegularFile(path)||Files.size(path)>=32768)throw new IOException();
        Set<String> seen=new HashSet<>();
        for(String raw:Files.readAllLines(path)){
            String line=raw.split("#",2)[0].strip();
            if(line.isEmpty())continue;
            String[] p=line.split("\\s+");
            String id=p[0];
            Effect base=imported.get(id);
            if(!id.startsWith("@") || base==null)continue;
            if(!seen.add(id)){timelines.remove(id);inputError=true;continue;}
            try{
                if(p.length<3 || p.length>34)throw new IllegalArgumentException();
                int length=Integer.parseInt(p[1]);
                if(length<1 || length>180000)throw new IllegalArgumentException();
                int[] points=new int[p.length-2];
                for(int i=0;i<points.length;i++){
                    int t=Integer.parseInt(p[i+2]);
                    if(t<0 || t>=length || (i>0 && t-points[i-1]<150))throw new IllegalArgumentException();
                    points[i]=t;
                }
                if(points[0]==base.delay())timelines.put(id,points);
            }catch(IllegalArgumentException ex){inputError=true;}
        }
    }
    int marker(String id,int i){
        if(i==0)return get(id).delay();
        int[] points=timelines.get(id);
        return points!=null && i>0 && i<points.length && points[0]==get(id).delay()?points[i]:-1;
    }
    int markerCount(String id){
        int[] points=timelines.get(id);
        return points!=null && points[0]==get(id).delay()?points.length:1;
    }
    Effect base(String id) {
        Cue cue=BUILTIN.get(id);
        return cue!=null?cue.initial:imported.getOrDefault(id,CUSTOM);
    }
    Effect get(String id){return changes.getOrDefault(id,base(id));}
    void set(String id,Effect value) {
        if(!custom(id)&&!BUILTIN.containsKey(id))throw new IllegalArgumentException();
        if(custom(id))catalog.add(id);
        if(value.equals(base(id)))changes.remove(id);else changes.put(id,value);
        dirty=true;
    }
    void reset(String id){changes.remove(id);dirty=true;}
    void save(){
        if(!dirty||failed)return;
        Properties p=new Properties();
        if(!blend)p.setProperty("blendVibration","false");
        changes.forEach((id,v)->p.setProperty(id,v.encode()));
        try{
            Files.createDirectories(file.getParent());
            Path tmp=Files.createTempFile(file.getParent(),"tandem-v2-",".tmp");
            try {
                try(OutputStream out=Files.newOutputStream(tmp)){p.store(out,"Tandem Haptics v2");}
                try {Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
                dirty=false;configError=false;
            }finally{Files.deleteIfExists(tmp);}
        }catch(IOException ex){failed=true;}
    }
}
