package io.github.ttxstm.tandem.legacy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Private per-instance preferences, loaded only when a new game session starts. */
final class LegacyProfile {
    static final class Cue {
        final String key;
        final int strength, millis, delay;
        Cue(String key, int strength, int millis) {
            this(key,strength,millis,0);
        }
        Cue(String key, int strength, int millis, int delay) {
            if (strength<1 || strength>3 || millis<150 || millis>750) throw new IllegalArgumentException();
            if (delay<0 || delay>2000 || (delay!=0 && !key.startsWith("@"))) throw new IllegalArgumentException();
            this.key=key;
            this.strength=strength;
            this.millis=millis;
            this.delay=delay;
        }
    }

    private final Map<String,Cue> cues=new LinkedHashMap<>();
    private final Map<String,int[]> timelines=new HashMap<>();
    private final Set<String> explicit=new HashSet<>();
    static final Cue TEST=new Cue("test",1,250);
    int skipped;
    static boolean validId(String key) {
        return !key.startsWith("minecraft:") && !key.startsWith("@minecraft:") &&
            (key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || key.matches("@[a-z0-9_.-]+:[A-Za-z0-9_./-]+"));
    }
    LegacyProfile(Path dir) throws IOException {
        for (Cue cue : Arrays.asList(new Cue("damage",2,380),new Cue("xp",1,220),new Cue("advancement",2,500)))
            cues.put(cue.key,cue);
        parse(dir.resolve("tandem-legacy.txt"),false);
        parse(dir.resolve("tandem-sounds.txt"),true);
        parseTimelines(dir.resolve("tandem-timeline.txt"));
    }
    // A timeline can only annotate a configured animation. It never enables
    // an event, overrides its strength or moves a hand-edited first marker.
    private void parseTimelines(Path path) {
        List<String> lines;
        try {
            if (Files.notExists(path)) return;
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path) || Files.size(path)>=32768) {
                skipped++;
                return;
            }
            lines=Files.readAllLines(path);
        } catch (IOException unreadable) {
            skipped++;
            return;
        }
        Set<String> seen=new HashSet<>();
        for (String line:lines) {
            String s=line.replace("\ufeff","").split("#",2)[0].trim();
            if (s.isEmpty()) continue;
            String[] fields=s.split("\\s+");
            String id=fields[0];
            Cue cue=cues.get(id);
            if (!seen.add(id)) {
                timelines.remove(id);
                skipped++;
                continue;
            }
            if (cue==null || !id.startsWith("@") || fields.length<3 || fields.length>34) {
                skipped++;
                continue;
            }
            try {
                int length=millis(fields[1]);
                if (length<1 || length>180000) throw new IllegalArgumentException();
                int[] points=new int[fields.length-2];
                for (int i=0;i<points.length;i++) {
                    int at=millis(fields[i+2]);
                    if (at>=length || (i==0 ? at!=cue.delay : at-points[i-1]<150))
                        throw new IllegalArgumentException();
                    points[i]=at;
                }
                if (points.length>1) timelines.put(id,points);
            } catch (IllegalArgumentException invalid) { skipped++; }
        }
    }
    private static int millis(String s) {
        if (!s.matches("[0-9]+")) throw new IllegalArgumentException();
        return Integer.parseInt(s);
    }
    int[] timeline(String id) { return timelines.get(id); }
    private void parse(Path path, boolean profile) throws IOException {
        if (Files.notExists(path)) return;
        if (!Files.isRegularFile(path) || Files.size(path)>=32768 || Files.isSymbolicLink(path))
            throw new IOException("Invalid profile: "+path.getFileName());
        for (String line : Files.readAllLines(path)) {
            String s=line.replace("\ufeff","").split("#",2)[0].trim();
            if (s.isEmpty()) continue;
            String[] t=s.split("\\s+");
            String key=t[0];
            if (profile) {
                if (!validId(key)) {
                    skipped++;
                    continue;
                }
            } else if (!key.matches("damage|xp|advancement|double_shift|interact:[a-z0-9_.-]+(:[a-z0-9_./-]+)?")
                    || key.equals("interact:minecraft") || key.startsWith("interact:minecraft:")) {
                skipped++;
                continue;
            }
            explicit.add(key);
            cues.remove(key);
            try {
                if (t.length==2 && t[1].equals("off")) continue;
                if (profile && t.length==1) cues.put(key,new Cue(key,1,340));
                else if (t.length==3) cues.put(key,new Cue(key,Integer.parseInt(t[1]),Integer.parseInt(t[2])));
                else if (profile && key.startsWith("@") && t.length==4)
                    cues.put(key,new Cue(key,Integer.parseInt(t[1]),Integer.parseInt(t[2]),Integer.parseInt(t[3])));
                else skipped++;
            } catch (IllegalArgumentException ex) { skipped++; }
        }
    }
    Cue get(String name) { return cues.get(name); }
    Cue click(String domain, String resource) {
        String exact="interact:"+resource;
        return get(explicit.contains(exact)?exact:"interact:"+domain);
    }
    boolean tracksAnimations(String domain) {
        for (String s:cues.keySet()) if (s.startsWith("@"+domain+":")) return true;
        return false;
    }
    int size() { return cues.size(); }

    static final class Samples {
        private float hp;
        private int level;
        private float progress;
        private Object toast;
        private boolean ready;
        Cue step(LegacyProfile profile,float hitPoints,int playerLevel,float bar,Object visibleToast) {
            Cue cue=null;
            if (ready) {
                if (hitPoints+0.01f<hp) cue=profile.get("damage");
                if (cue==null && visibleToast!=null && visibleToast!=toast) cue=profile.get("advancement");
                if (cue==null && (playerLevel>level || (level==playerLevel && bar>progress)))
                    cue=profile.get("xp");
            }
            hp=hitPoints; level=playerLevel; progress=bar; toast=visibleToast; ready=true;
            return cue;
        }
    }
}
