package io.github.ttxstm.tandem;

import java.nio.file.*;
import java.util.*;

public class StudioTest implements Studio.Canvas {
    private final int width,height;
    private final List<String> text=new ArrayList<>();
    private final Session session;
    private final Studio ui;
    private StudioTest(Path dir,int width,int height) {
        this.width=width;this.height=height;
        session=new Session(dir);
        session.tick(true,false,true,true);
        ui=new Studio(session);
    }
    public void rect(int x,int y,int w,int h,int color){
        assert x>=0 && y>=0 && w>0 && h>0 && x+w<=width && y+h<=height;
    }
    public void text(String v,int x,int y,int color){
        assert x>=0 && y>=0 && x+width(v)<=width && y+8<=height : v;
        text.add(v);
    }
    public int width(String v){return v.length()*6;}
    void draw(){
        session.tick(true,false,true,true);
        text.clear();ui.draw(this,width,height,-1,-1);
    }
    void click(int x,int y){
        ui.click(x+Math.max(4,(width-510)/2),y+Math.max(4,(height-328)/2),0);
        draw();
    }
    void exercise(){
        draw();
        assert text.contains("TANDEM") && text.contains("430 мс");
        assert text.contains("Мои события") && text.stream().noneMatch(v->v.contains("18+"));
        int w=Math.min(510,width-8),h=Math.min(328,height-8);
        click(w-54,74);
        click(w/2,125);
        assert session.kind()==Protocol.Kind.ROTATION && session.link==null;
        click(w-60,125);
        assert session.kind()==Protocol.Kind.LINEAR && session.link==null;
        click(45,125);
        assert session.kind()==Protocol.Kind.VIBRATION;
        assert text.contains("Слитно") && session.library.blend;
        click(w/2,147);
        assert !session.library.blend;
        click(42,147);
        assert session.library.blend;
        click(45,74);
        click(10+(w-24)/2-18,101);
        assert !session.library.get("damage").on();
        click(10+(w-24)/2-18,101);
        assert session.library.get("damage").on();
        click(w-28,h-50);
        assert session.library.get("damage").shape()==2;
        click(w-28<330?w-135:w-144,h-18);
        assert session.waveAt!=0 && session.waveShape==2 && session.link==null;
        session.library.preset="Example Pack";
        click(10+(w-20)*5/8,74);
        assert !session.personal && text.stream().anyMatch(v->v.contains("18+"));
        assert !text.contains("Example Pack") && text.contains("Назад");
        session.discover("@example:TestAnimation");
        assert !session.preview("@example:TestAnimation",session.library.get("@example:TestAnimation"));
        click(w/2,h-56);
        assert session.personal && text.contains("Все");
        click(w-67,120);
        assert text.contains("Метка");
        int dx=(w-24)/2+15;
        int tw=w-dx-31;
        int b=h-145;
        int top=110+(b<111?19:24);
        int bh=b<111?14:17;
        int bt=110+b-bh-6;
        int sy=b>=156?top+bh+12:(top+bh+bt-(b<111?22:30))/2-5;
        click(dx+10+tw/4,sy+13);
        assert session.library.get("@example:TestAnimation").delay()==500;
        click(w-75,98);
        assert ui.closeRequested() && session.learning() && session.link==null;
        ui.removed();
        assert session.learning();
        session.stop();
    }

    void privateCues(){
        session.library.preset="Example Pack";
        session.discover("@one:wave");
        session.discover("!two:actor");
        session.discover("two:bell");
        session.tick(true,false,true,false);
        text.clear();ui.draw(this,width,height,-1,-1);
        assert text.contains("My cues") && !text.contains("My cues · 18+");
        click(315,74);
        assert !session.personal && !text.contains("Example Pack");
        assert !text.contains("two:bell") && !text.contains("В игру");
        // Opening LAN invalidates the previously drawn consent button.
        session.tick(true,false,false,true);
        click(255,272);
        assert !session.personal;
        click(255,272);
        assert session.personal && text.contains("Example Pack");
        assert text.contains("Все") && text.contains("two:bell");
        for(int i=0;i<5;i++)click(344,98);
        assert text.contains("Звуки") && text.contains("two:bell");
        assert !text.contains("one:wave") && !text.contains("two:actor");
        assert session.preview("two:bell",session.library.get("two:bell"));
        assert session.waveAt>0;
        click(485,98);
        assert !session.personal && session.waveAt==0 && session.lastEvent.isEmpty();
        assert !text.contains("Example Pack") && !text.contains("two:bell");
        click(255,272);
        assert session.personal;
        session.tick(true,false,false,true);
        assert !session.personal && !session.preview("two:bell",session.library.get("two:bell"));
        session.tick(true,false,true,true);
        assert !session.personal;
        ui.removed();
    }

    // Public method names match the subset used by the optional animation adapter.
    public static class Animation {
        String name="idle";
        public Animation getAnimatableInstanceCache(){return this;}
        public Animation getManagerForId(long key){assert key==22;return this;}
        public Map<String,Animation> getAnimationControllers(){return Map.of("body",this);}
        public Animation getCurrentAnimation(){return this;}
        public String getAnimationState(){return name.isEmpty()?"STOPPED":"RUNNING";}
        public Animation animation(){return this;}
        public String name(){return name;}
    }
    static void transitions(Path dir){
        Session s=new Session(dir);
        s.tick(true,false,true,false);
        s.personal=true;assert s.learn();
        Animation actor=new Animation();
        s.track(actor,22,"example");
        assert s.library.history.isEmpty();
        actor.name="nod";
        s.track(actor,22,"example");
        assert s.library.history.getFirst().equals("@example:nod");
        s.library.history.clear();
        s.track(actor,22,"example");
        assert s.library.history.isEmpty();
        actor.name="";s.track(actor,22,"example");
        actor.name="nod";s.track(actor,22,"example");
        assert s.library.history.size()==1;
        s.track(new Object(),22,"example");
        s.interact("minecraft:cow");s.sound("!example:actor");
        assert s.library.history.size()==1;
        s.interact("example:actor");
        assert s.library.history.getFirst().equals("!example:actor");
        assert !s.library.get("!example:actor").on();
        s.stop();
    }
    static void outputs(Path dir){
        var s=new Session(dir);
        var rotation=new Protocol.Motor(1,2,100,10,"R",Protocol.Kind.ROTATION,true,0,0,false);
        var linear=new Protocol.Motor(1,3,100,10,"L",Protocol.Kind.LINEAR,true,300,500,false);
        var motors=List.of(rotation,linear);
        s.mode=1;
        s.cycle(motors);
        assert s.selected==rotation && s.needsConfirmation();
        s.confirmed=true;
        s.direction();
        assert s.reverse && s.needsConfirmation();
        s.confirmed=true;s.cap=3;
        s.cycle(motors);
        assert s.selected==linear && !s.reverse && s.cap==1 && s.needsConfirmation();
        s.cycle(motors);
        assert s.selected==rotation;
    }
    static void delay(){
        Motion m=new Motion();
        Animation actor=new Animation();
        var sent=new ArrayList<String>();
        java.util.function.LongConsumer poll=now->m.poll(actor,22,"test",now,id->500,sent::add);
        poll.accept(100);
        actor.name="wave";poll.accept(200);poll.accept(699);
        assert sent.isEmpty();
        poll.accept(700);poll.accept(710);
        assert sent.equals(List.of("@test:wave"));
        actor.name="nod";poll.accept(800);
        actor.name="";poll.accept(1200);poll.accept(1300);
        actor.name="running";poll.accept(1450);poll.accept(2201);
        actor.name="loop";poll.accept(2500);m.cancel();poll.accept(3000);
        actor.name="click";poll.accept(3100);m.clear();poll.accept(3600);
        assert sent.size()==1;
    }
    public static class Playback extends Animation implements Motion.Clock {
        double pos;
        long loop,ns;
        public double tandem$position(){return pos;}
        public long tandem$renderNanos(){return ns;}
        public long tandem$cycle(){return loop;}
    }
    static void renderTime(){
        Motion adapter=new Motion();
        Playback actor=new Playback();
        var sent=new ArrayList<String>();
        java.util.function.BiConsumer<Long,Double> poll=(now,pos)->{
            actor.ns=System.nanoTime();actor.pos=pos;
            adapter.poll(actor,22,"sexmod",now,key->500,sent::add);
        };
        poll.accept(100L,1.0);actor.name="wave";
        for(int i=0;i<20;i++)poll.accept(200L+50*i,i*0.5);
        assert sent.isEmpty(); // 950 ms passed, clip time is still 475 ms.
        poll.accept(1200L,10.0);poll.accept(1250L,11.0);
        assert sent.equals(List.of("@sexmod:wave")) && adapter.timed("@sexmod:wave");
        actor.loop++;
        for(int i=0;i<=5;i++)poll.accept(1300L+50*i,2.0*i);
        assert sent.size()==2;
        actor.name="nod";poll.accept(1600L,0.0);
        actor.name="";poll.accept(1650L,10.0);
        assert sent.size()==2 && !adapter.has("@sexmod:nod");
        actor.name="jump";poll.accept(1700L,0.0);poll.accept(2100L,10.0);
        assert sent.size()==2;
        actor.ns=System.nanoTime()-300_000_000L;
        adapter.poll(actor,22,"sexmod",2150L,key->500,sent::add);
        assert !adapter.has("@sexmod:jump");
    }
    static void timeline(Path dir)throws Exception{
        String key="@demo:animation.rig.loop";
        Path base=dir.resolve("tandem-sounds.txt"), timeline=dir.resolve("tandem-timeline.txt");
        try {
            Files.writeString(base,"# Tandem: Test Companion\n"+key+" 1 270 200\n");
            Files.writeString(timeline,key+" 4000 200 500 3200\n");
            Library presets=new Library(dir);
            assert !presets.inputError && presets.markerCount(key)==3 && presets.preset.equals("Test Companion");
            assert presets.marker(key,3)==-1 && presets.marker(key,2)==3200;
            Playback actor=new Playback();
            Motion m=new Motion();
            var fired=new ArrayList<String>();
            java.util.function.DoubleConsumer poll=pos->{
                actor.ns=System.nanoTime();actor.pos=pos;
                m.poll(actor,22,"demo",Session.now(),presets::marker,fired::add);
            };
            poll.accept(0);actor.name="animation.rig.loop";
            poll.accept(1);poll.accept(4);poll.accept(4);poll.accept(10);poll.accept(64);
            assert fired.equals(List.of(key,key,key));
            actor.loop++;poll.accept(0);poll.accept(10);
            assert fired.size()==4; // Two crossings in a frame coalesce.
            actor.name="";poll.accept(64);
            assert fired.size()==4;
            presets.set(key,presets.get(key).delay(400));
            assert presets.marker(key,1)==-1 && presets.markerCount(key)==1;
            presets.reset(key);assert presets.markerCount(key)==3;
            Files.writeString(timeline,key+" 720 200 400\n"+key+" 700 200 350\n");
            presets.reload();assert presets.inputError && presets.markerCount(key)==1;
            for(String bad:new String[]{"800 200 220","800 200 800","0 200","800 200 x","900 200 -2"}){
                Files.writeString(timeline,key+" "+bad+"\n");
                presets.reload();assert presets.inputError && presets.markerCount(key)==1;
            }
            Files.delete(base);presets.reload();
            assert !presets.get(key).on() && presets.markerCount(key)==1;
        }finally{
            Files.deleteIfExists(base);Files.deleteIfExists(timeline);
        }
    }
    static void calibrate(Path dir){
        var s=new Session(dir);
        s.tick(true,false,true,false);
        s.personal=true;assert s.learn();
        var actor=new Playback();
        actor.ns=System.nanoTime();s.track(actor,22,"test");
        actor.name="nod";actor.ns=System.nanoTime();s.track(actor,22,"test");
        actor.pos=10.4;actor.ns=System.nanoTime();s.track(actor,22,"test");
        assert s.pollMessage().contains("500 ms");
        s.test();
        assert s.link==null && s.waveAt==0 && s.learning();
        assert s.pollMessage().contains("Marker");
        var cue=new Library(dir).get("@test:nod");
        assert cue.delay()==500 && !cue.on();
        actor.pos=41;actor.ns=System.nanoTime();s.track(actor,22,"test");
        s.test();assert s.library.get("@test:nod").equals(cue);
        s.clearTarget();s.test();assert s.library.get("@test:nod").equals(cue);
        s.stop();
    }
    static void blendExample(Path dir)throws Exception{
        StudioTest screen=new StudioTest(dir,518,336);
        screen.draw();screen.click(440,73);screen.click(460,276);
        var s=screen.session;
        assert s.mode==0 && s.link==null && s.cap==3;
        screen.click(435,147);
        assert s.waveGrade==1 && s.waveMs==600;
        long start=s.waveAt;
        Thread.sleep(240);screen.draw();
        assert s.waveGrade==3 && s.waveMs==600 && s.waveAt==start;
        Thread.sleep(235);screen.draw();
        assert s.waveGrade==3 && s.waveMs>=1000 && s.waveAt==start && s.link==null;
    }
    static void blendCues(Path dir){
        Session s=new Session(dir);
        s.tick(true,false,true,false);
        s.cap=3;s.personal=true;assert s.start();
        s.library.set("xp",new Feedback.Effect(true,1,700,0));
        s.library.set("@example:wave",new Feedback.Effect(true,2,200,0));
        var actor=new Animation();
        s.track(actor,22,"example");
        s.event(Feedback.Cue.XP);
        long start=s.waveAt;
        actor.name="wave";s.track(actor,22,"example");
        assert s.waveGrade==2 && s.waveMs==700 && s.waveAt==start;
        s.damage(10);
        assert s.waveGrade==3 && s.waveAt==start;
        actor.name="";s.track(actor,22,"example");
        assert s.waveAt==0;
        s.stop();
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("tandem-ui");
        try {
            for(int w:new int[]{320,350,480,640})for(int h:new int[]{240,260,280,320,390}){
                new StudioTest(dir,w,h).exercise();
                Files.deleteIfExists(dir.resolve("tandem-v2.properties"));
            }
            new StudioTest(dir,540,358).privateCues();
            transitions(dir);
            outputs(dir);
            delay();
            renderTime();
            timeline(dir);
            calibrate(dir);
            blendCues(dir);
            blendExample(dir);
            System.out.println("PASS: screen controls at 20 sizes, preview, personal selection and animation transitions");
        }finally{
            Files.deleteIfExists(dir.resolve("tandem-v2.properties"));
            Files.deleteIfExists(dir);
        }
    }
}
