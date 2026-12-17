package io.github.ttxstm.tandem;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Properties;
import java.util.Set;

import static io.github.ttxstm.tandem.Feedback.*;
import static io.github.ttxstm.tandem.Feedback.Cue.*;

/** Pure client logic. No Minecraft runtime, socket, bridge or physical motor. */
public final class FeedbackTest {
    public static void main(String[] args) throws Exception {
        if (!FeedbackTest.class.desiredAssertionStatus()) throw new IllegalStateException("Run with -ea");
        Path dir = Files.createTempDirectory("tandem-test-");
        try {
            defaultsAndFilters(dir);
            profilesAndStorage(dir);
            limits();
            previewAndEvents(dir);
            learningAndPrivacy(dir);
            protocol();
        } finally {
            Files.deleteIfExists(dir.resolve("tandem-v2.properties"));
            Files.deleteIfExists(dir.resolve("tandem-sounds.txt"));
            Files.deleteIfExists(dir);
        }
        System.out.println("PASS: defaults, filters, profiles, persistence, limits, preview, learning, privacy, protocol bounds");
    }

    private static void invalid(Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException expected) { }
    }

    private static void defaultsAndFilters(Path dir) {
        Library library = new Library(dir);
        var enabled = EnumSet.noneOf(Cue.class);
        for (Cue cue : Cue.values()) {
            assert Library.cue(cue.id()) == cue;
            Effect effect = library.get(cue.id());
            if (effect.on()) enabled.add(cue);
            assert Effect.parse(effect.encode()).equals(effect);
        }
        assert enabled.equals(EnumSet.of(DAMAGE, XP, ACHIEVEMENT));
        assert remote(1) == WARMUP && remote(2) == SKILL && remote(4) == MCMMO;
        for (int id = 0; id <= 255; id++) {
            if (id != 1 && id != 2 && id != 4) assert remote(id) == null;
        }
        for (String id : new String[]{"", "xp", "minecraft:bell", "@minecraft:run", "Mod:bell",
                "mod:Upper", "mod:a:b", "mod:bad id", "mod:ding\n", "@mod:",
                "x".repeat(101) + ":a", "m:" + "x".repeat(181)}) {
            assert !Library.custom(id) : id;
            library.discover(id);
        }
        assert !Library.custom(null) && library.catalog.isEmpty();
        assert Library.custom("x".repeat(100) + ":" + "a".repeat(180));
        assert Library.custom("@my-mod:animation.Player/nod");
        library.discover("my-mod:ambient/ding");
        assert !library.get("my-mod:ambient/ding").on();
        invalid(() -> library.set("minecraft:bell", XP.initial));
        for (String value : new String[]{"2 1 340 0", "1 0 340 0", "1 4 340 0", "1 1 149 0",
                "1 1 751 0", "1 1 340 -1", "1 1 340 3", "1 1 340", "1 z 340 0"}) {
            invalid(() -> Effect.parse(value));
        }
    }

    private static void profilesAndStorage(Path dir) throws Exception {
        Path profile = dir.resolve("tandem-sounds.txt");
        Path config = dir.resolve("tandem-v2.properties");
        Files.writeString(profile, """
            # Test profile

            example:bell
            other:step  2 150
            @example:animation.Wave 3 750
            @example:Late 2 340 500
            """);
        Library library = new Library(dir);
        assert !library.failed && !library.inputError;
        assert library.get("example:bell").equals(new Effect(true, 1, 340, 0));
        assert library.get("other:step").equals(new Effect(true, 2, 150, 0));
        assert library.get("@example:animation.Wave").equals(new Effect(true, 3, 750, 0));
        assert library.get("@example:Late").delay()==500;
        invalid(()->library.get("@example:Late").delay(2001));
        assert !library.get("@example:animation.wave").on();
        Effect jump = JUMP.initial.toggle().grade(3).duration(690).shape(2);
        library.set(JUMP.id(), jump);
        library.set("example:bell", library.get("example:bell").toggle());
        library.set(XP.id(), XP.initial);
        library.remember("unrelated:private");
        library.discover("unrelated:registry");
        assert library.dirty && library.get(XP.id()).equals(XP.initial);
        library.save();
        assert !library.failed && !library.dirty;
        Properties stored = new Properties();
        try (var in = Files.newInputStream(config)) { stored.load(in); }
        assert stored.stringPropertyNames().equals(Set.of(JUMP.id(), "example:bell"));
        Library reopened = new Library(dir);
        assert reopened.get(JUMP.id()).equals(jump) && reopened.history.isEmpty();
        assert !reopened.get("example:bell").on() && reopened.base("example:bell").on();
        Files.writeString(profile, "example:bell 3 400\n");
        reopened.reload();
        assert !reopened.get("example:bell").on() && !reopened.get("other:step").on();
        reopened.reset("example:bell");
        reopened.reset(JUMP.id());
        assert reopened.get("example:bell").equals(new Effect(true, 3, 400, 0));
        reopened.save();
        assert new Library(dir).get(JUMP.id()).equals(JUMP.initial);

        Files.writeString(profile, """
            minecraft:bell 3 740
            bad:high 4 300
            bad:short 1 149
            bad:long 2 751
            bad:extra 2 400 1
            bad:partial 1
            good:ok 2 300
            """);
        Library filtered = new Library(dir);
        assert filtered.inputError && filtered.catalog.equals(Set.of("good:ok"));
        Files.writeString(profile, "bad:large\n" + "#".repeat(32768));
        Library oversized = new Library(dir);
        assert oversized.inputError && !oversized.get("bad:large").on();
        Files.delete(profile);
        Files.writeString(config, "xp=1 4 340 0\njump=1 1 230 0\nunknown=1 2 340 1\n");
        Library partial = new Library(dir);
        assert partial.inputError && partial.get(XP.id()).equals(XP.initial);
        assert partial.get(JUMP.id()).on() && !partial.get("unknown").on();
        Files.delete(config);
        Library settings=new Library(dir);
        assert settings.blend;
        settings.blend(false);settings.save();
        assert !new Library(dir).blend;
        settings.blend(true);settings.save();
        assert new Library(dir).blend;
        Files.delete(config);
    }

    private static boolean allow(Limit limit,Effect e,boolean network,long now){
        Span plan=limit.plan(e.ms(),network,now,false);
        if(plan==null)return false;
        limit.accepted(plan,network,520);
        return true;
    }
    private static void limits() {
        Effect shortest = new Effect(true, 1, 150, 0);
        Effect longest = new Effect(true, 3, 750, 2);
        Limit limit = new Limit();
        assert allow(limit,longest, true, 1000);
        assert !allow(limit,shortest, false, 2269);
        assert allow(limit,shortest, false, 2270);
        assert !allow(limit,shortest, true, 5999);
        assert allow(limit,shortest, true, 6000);
        Limit rolling = new Limit();
        for (int i = 0; i < 6; i++) assert allow(rolling,shortest, false, i * 1000L);
        assert !allow(rolling,shortest, true, 9999);
        assert allow(rolling,shortest, true, 10000);
        assert !allow(rolling,shortest, false, 10999);
        assert allow(rolling,shortest, false, 11000);
        Limit series=new Limit();
        for(int start:new int[]{0,2200}){
            series.accepted(series.plan(750,false,start,false),false,100);
            assert series.plan(250,true,start+100,true)==null;
            assert series.plan(250,false,start+100,false)==null;
            assert series.plan(150,false,start+200,true).end()==start+750;
            for(int t=500;t<=1500;t+=500){
                var span=series.plan(750,false,start+t,true);
                assert span.merged() && span.start()==start;
                assert span.duration()==Math.min(2000,t+750);
                series.accepted(span,false,100);
            }
            assert series.plan(300,false,start+2000,true)==null;
        }
        series.accepted(series.plan(300,false,4400,false),false,100);
        Span tail=series.plan(700,false,4650,true);
        assert tail.duration()==500;
        series.accepted(tail,false,100);
        assert series.plan(150,false,10000,false)==null;
        assert series.plan(150,false,10150,false)!=null;
    }

    private static Session previewSession(Path dir) {
        Session session = new Session(dir);
        session.tick(true, false, true, false);
        assert session.mode == 0 && session.link == null && session.selected == null;
        assert session.cap == 1 && !session.personal && !session.active();
        return session;
    }

    private static void previewAndEvents(Path dir) throws Exception {
        Session idle = new Session(dir);
        assert !idle.start() && !idle.preview("test", XP.initial);
        idle.tick(true, true, true, false);
        assert idle.preview("test", new Effect(true, 3, 450, 2));
        assert !idle.active() && idle.link == null && idle.waveGrade == 1;
        assert idle.waveMs == 450 && idle.waveShape == 2;
        Session session = previewSession(dir);
        session.event(XP);
        assert session.lastEvent.isEmpty();
        session.library.set(XP.id(), XP.initial.grade(3).duration(410).shape(1));
        session.cap = 2;
        assert session.start();
        session.tick(true, true, true, false);
        session.event(XP);
        session.damage(10);
        session.tick(true, false, true, false);
        session.event(JUMP);
        session.event(remote(3));
        session.event(remote(1));
        assert session.lastEvent.isEmpty();
        session.event(XP);
        assert session.lastEvent.equals(XP.en) && session.waveGrade == 2;
        assert session.waveMs == 410 && session.waveShape == 1;
        session.stop();
        assert !session.active() && session.waveAt == 0 && session.cap == 1;
        for (int grade = 1; grade <= 3; grade++) {
            Session damage = previewSession(dir);
            damage.cap = 3;
            assert damage.start();
            damage.damage(0);
            assert damage.lastEvent.isEmpty();
            damage.damage(grade == 1 ? 2 : grade == 2 ? 6 : 7);
            assert damage.lastEvent.equals(DAMAGE.en) && damage.waveGrade == grade;
            assert damage.link == null;
            damage.stop();
        }
        Files.delete(dir.resolve("tandem-v2.properties"));
    }

    private static void learningAndPrivacy(Path dir) throws Exception {
        Session session = previewSession(dir);
        assert !session.learn();
        session.personal = true;
        session.tick(true, false, false, false);
        assert !session.personal && !session.learn();
        session.tick(true, false, true, false);
        session.personal = true;
        assert session.learn() && session.learning() && session.link == null;
        assert !session.preview("test", XP.initial);
        session.sound(null);
        session.sound("minecraft:bell");
        session.sound("@mod:animation.Wave");
        session.sound("mod:Bad");
        session.event(XP);
        assert session.library.history.isEmpty();
        for (int i = 0; i <= 160; i++) session.sound("mod:event" + i);
        session.sound("mod:event9");
        assert session.library.history.size() == 160 && !session.library.history.contains("mod:event0");
        assert session.library.history.getFirst().equals("mod:event9");
        assert !session.library.get("mod:event9").on() && session.waveAt == 0;
        session.tick(true, true, true, false);
        session.sound("example:menu_noise");
        assert session.learning() && !session.library.history.contains("example:menu_noise");
        session.tick(true, false, true, false);
        session.interact("sexmod:example");
        assert session.library.history.getFirst().equals("!sexmod:example");
        session.tick(true, false, false, false);
        assert !session.learning() && !session.active();
        assert session.pollMessage() != null && session.pollMessage() == null;
        session.tick(false, false, false, false);
        assert !session.personal && session.library.history.isEmpty();
        assert !Files.exists(dir.resolve("tandem-v2.properties"));

        Session sound = previewSession(dir);
        sound.library.set("mod:bell", new Effect(true, 2, 385, 1));
        assert sound.start();
        sound.sound("mod:bell");
        assert sound.lastEvent.isEmpty();
        sound.personal = true;
        sound.sound("mod:other");
        sound.sound("@mod:bell");
        assert sound.lastEvent.isEmpty();
        sound.sound("mod:bell");
        assert sound.lastEvent.equals("mod:bell") && sound.waveMs == 385;
        sound.tick(false, false, false, false);
        assert !sound.active() && !sound.personal && sound.link == null;
        Session restarted = previewSession(dir);
        assert restarted.library.get("mod:bell").on() && restarted.library.history.isEmpty();
        Properties stored = new Properties();
        try (var in = Files.newInputStream(dir.resolve("tandem-v2.properties"))) { stored.load(in); }
        assert stored.stringPropertyNames().equals(Set.of("mod:bell"));
    }

    private static void protocol() {
        for (int steps: new int[]{1,2,3,9,20,99,100,255}) {
            var motor = new Protocol.Motor(9,3,steps,10,"Mock");
            for (int i=1;i<=3;i++) for (int cap=1;cap<=3;cap++) {
                int n=motor.level(i,cap);
                assert n>=0 && 3*n<=steps*cap;
            }
        }
        var body = JsonParser.parseString("""
          {"8":{"DeviceIndex":8,"DeviceName":"Dual","DeviceFeatures":{
             "0":{"FeatureIndex":0,"Output":{"Rotate":{"Value":[0,15]}}},
             "1":{"FeatureIndex":1,"Input":{}},
             "2":{"FeatureIndex":2,"Output":{"Vibrate":{"Value":[0,20]}}},
             "3":{"FeatureIndex":3,"Output":{"Vibrate":{"Value":[0,100]}}}}}}
          """);
        var motors=Protocol.motors(body,4,false);
        assert motors.size()==3 && motors.get(1).feature()==3 && motors.get(1).steps()==100;
        assert motors.get(2).kind()==Protocol.Kind.ROTATION && !motors.get(2).reversible();
        invalid(()->Protocol.play(4,5,motors.get(2),1,true));
        invalid(()->Protocol.play(4,5,motors.get(2),6,false));
        var bounds=JsonParser.parseString("""
            {"0":{"DeviceIndex":0,"DeviceName":"Position","DeviceMessageTimingGap":345,"DeviceFeatures":{
              "0":{"FeatureIndex":0,"Output":{"Position":{"Value":[0,100]}}},
              "1":{"FeatureIndex":1,"Output":{"HwPositionWithDuration":{"Value":[0,100],"Duration":[500,499]}}},
              "2":{"FeatureIndex":2,"Output":{"HwPositionWithDuration":{"Value":[0,100],"Duration":[1,344]}}},
              "3":{"FeatureIndex":3,"Output":{"HwPositionWithDuration":{"Value":[0,100],"Duration":[1,4294967295]}}},
              "4":{"FeatureIndex":4,"Output":{"HwPositionWithDuration":{"Value":[0,19],"Duration":[1,500]}}},
              "5":{"FeatureIndex":5,"Output":{"Rotate":{"Value":[-20,20]}}}}}}
            """);
        var travel=Protocol.motors(bounds,4,false);
        assert travel.size()==1 && travel.getFirst().feature()==3;
        var l=travel.getFirst();
        assert l.linear() && l.leg(150)==345 && l.leg(750)==375 && l.maxMs()==500;
        assert l.position(l.level(3,1),true)==45 && l.position(l.level(3,3),false)==65;
        invalid(()->Protocol.move(4,6,l,16,false,350));
        invalid(()->Protocol.move(4,6,l,10,true,344));
        invalid(()->Protocol.play(4,6,l,1));
        assert Protocol.motors(bounds,4,true).isEmpty();
        assert Protocol.stop(4,4,motors.get(1)).getAsJsonObject("StopCmd").get("FeatureIndex").getAsInt()==3;
        assert Protocol.motors(JsonParser.parseString("{}"),4,false).isEmpty();
        invalid(() -> Protocol.play(4, 5, motors.get(1), 0));
        invalid(() -> Protocol.play(4, 5, motors.get(1), 101));
        assert motors.get(1).level(4, 3) == 0 && motors.get(1).level(1, 0) == 0;
        var legacy = JsonParser.parseString("""
            [{"DeviceIndex":4,"DeviceName":"Love Spouse","DeviceMessages":{"ScalarCmd":[
                {"ActuatorType":"Rotate","StepCount":20},
                {"ActuatorType":"Vibrate","StepCount":9},
                {"ActuatorType":"Vibrate","StepCount":0},
                {"ActuatorType":"Vibrate","StepCount":1000001}]}}]
            """);
        var adapted = Protocol.motors(legacy, 3, true);
        assert adapted.size() == 1 && adapted.getFirst().feature() == 1;
        assert adapted.getFirst().steps() == 3 && Protocol.motors(legacy, 3, false).getFirst().steps() == 9;
        assert Protocol.motors(legacy,3,false).get(1).kind()==Protocol.Kind.ROTATION;
        var scalar = Protocol.play(3, 5, adapted.getFirst(), 2).getAsJsonObject("ScalarCmd")
            .getAsJsonArray("Scalars").get(0).getAsJsonObject();
        assert scalar.get("Scalar").getAsDouble() == 2.0 / 3 && scalar.get("Index").getAsInt() == 1;
        assert Protocol.stop(3, 6, adapted.getFirst()).getAsJsonObject("StopDeviceCmd")
            .get("DeviceIndex").getAsInt() == 4;
    }
}
