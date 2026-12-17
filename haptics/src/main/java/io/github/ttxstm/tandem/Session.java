package io.github.ttxstm.tandem;

import java.nio.file.Path;
import static io.github.ttxstm.tandem.Feedback.*;

/** All decisions live on the client thread. Wire events never specify output parameters. */
final class Session {
    final Library library;
    private final Motion motion=new Motion();
    private final Limit limit=new Limit();
    boolean valid,solo,ru,personal,menu;
    int mode,cap=1;
    LocalLink link;
    Protocol.Motor selected;
    boolean reverse,confirmed;
    Protocol.Kind simulation=Protocol.Kind.VIBRATION;
    private String playingClip;
    private String series;
    private String inspectedClip;
    private long markerNoticeUntil;
    private boolean running;
    private long began,lastTick,captureUntil;
    long waveAt;
    int waveMs,waveGrade,waveShape;
    private String message;
    String reason="";
    String lastEvent="";
    boolean fabric=true;
    Session(Path configDir){library=new Library(configDir);}
    String tr(String rus,String eng){return ru?rus:eng;}
    static long now(){return System.nanoTime()/1_000_000L;}
    boolean active(){return running||captureUntil!=0;}
    boolean learning(){return captureUntil!=0;}
    String pollMessage(){String text=message;message=null;return text;}
    void discover(String id){library.discover(id);}
    void clearTarget(){motion.clear();cancelClip();inspectedClip=null;markerNoticeUntil=0;}
    private void cancelClip(){
        if(playingClip!=null){
            playingClip=null;
            series=null;
            if(link!=null)link.stop();
            waveAt=0;
        }
    }
    void cycle(java.util.List<Protocol.Motor> motors){
        if(motors.isEmpty())return;
        select(motors.get(selected==null?0:(motors.indexOf(selected)+1)%motors.size()));
    }
    void select(Protocol.Motor m){
        if(link!=null)link.stop();
        series=null;
        selected=m;confirmed=false;reverse=false;cap=1;waveAt=0;
    }
    void stopPreview(){
        if(link!=null)link.stop();
        series=null;waveAt=0;
    }
    boolean personalAllowed(){return valid && solo && personal;}
    void revokePersonal(){
        personal=false;
        clearTarget();
        stopPreview();
        lastEvent=reason="";
        message=null;
    }
    void direction(){
        if(selected==null || !selected.reversible())return;
        if(link!=null)link.stop();
        reverse=!reverse;confirmed=false;waveAt=0;
    }
    Protocol.Kind kind(){
        return mode==0?simulation:selected==null?Protocol.Kind.VIBRATION:selected.kind();
    }
    boolean needsConfirmation(){return selected!=null && selected.motion() && !confirmed;}

    void tick(boolean valid,boolean menu,boolean solo,boolean ru) {
        this.ru=ru;this.valid=valid;this.menu=menu;this.solo=solo;
        long ms=now();
        if(personal && (!solo || !valid))revokePersonal();
        if(!valid || active() && (ms-lastTick>3000 || ms-began>=1_800_000)
                || running && mode!=0 && (link==null || link.phase()!=LocalLink.Phase.ACTIVE)) {
            if(active() || link!=null)stop();
            if(!valid){personal=false;library.history.clear();}
        }
        lastTick=ms;
        if(learning() && (ms>=captureUntil || !solo)) {
            captureUntil=0;revokePersonal();
            message=tr("Событий найдено: ","Events found: ")+library.history.size()+tr(" · Открой настройки"," · Open settings");
        }
        if(menu){motion.cancel();cancelClip();inspectedClip=null;stopPreview();}
        if(!active() && selected!=null && (link==null || !link.motors().contains(selected)
            || link.phase()==LocalLink.Phase.FAILED))select(null);
    }

    void resetLink(int newMode){
        series=null;
        if(link!=null)link.close();
        link=null;selected=null;mode=newMode;reverse=confirmed=false;cap=1;simulation=Protocol.Kind.VIBRATION;
        if(mode!=0 && valid){
            link=new LocalLink(mode==1?4:3);
            link.open();
        }
    }
    void stop(){
        if(active())message=tr("Tandem выключен","Tandem off");
        running=false;personal=false;captureUntil=0;clearTarget();waveAt=0;
        resetLink(0);cap=1;
    }
    void prepare(){
        stop();
        library.reload();
        reason="";lastEvent="";
    }
    boolean canOutput(){
        return valid && (mode==0 || selected!=null && !needsConfirmation() && selected.level(1,cap)>0 && link!=null
            && link.motors().contains(selected)
            && (link.phase()==LocalLink.Phase.CHOOSE || link.phase()==LocalLink.Phase.ACTIVE));
    }
    boolean arm(){
        if(!canOutput())return false;
        return mode==0 || link.arm(selected,cap,reverse,confirmed);
    }
    boolean start(){
        if(!arm())return false;
        series=null;
        library.save();running=true;began=lastTick=now();clearTarget();
        waveAt=now();waveGrade=1;waveMs=720;waveShape=1;
        message=mode==0?tr("Tandem · Просмотр","Tandem · Preview"):tr("Tandem · Мотор подключён","Tandem · Output armed");
        return true;
    }
    boolean learn(){
        if(!valid || !solo || !personal)return false;
        running=false;waveAt=0;resetLink(0);library.save();library.history.clear();clearTarget();
        began=lastTick=now();captureUntil=began+15000;
        message=tr("15 с · Выполни действие и нажми H","15 s · Perform action, then press H");
        return true;
    }
    void test(){
        if(learning() && !menu && valid && solo && personal && now()<captureUntil){
            int ms=motion.marker(inspectedClip);
            if(ms<0){
                message=tr("Нужен кадр в пределах 0–2000 мс","Select a frame within 0–2000 ms");
                return;
            }
            library.set(inspectedClip,library.get(inspectedClip).delay(ms));
            library.save();
            markerNoticeUntil=now()+1200;
            message=library.failed?tr("Ошибка записи","Save failed"):
                tr("Метка · ","Marker · ")+ms+tr(" мс · "," ms · ")+inspectedClip;
            return;
        }
        if(running && !menu) play("test",new Effect(true,1,250,0),false,false);
    }
    boolean preview(String id, Effect e){
        if(Library.custom(id) && !personalAllowed())return false;
        if(!canOutput()){reason=tr("Выбери мотор и проверь лимит","Choose a motor and check the limit");return false;}
        return play(id,e,false,true);
    }
    void damage(float loss){
        if(loss>.01f) {
            var e=library.get(Cue.DAMAGE.id());
            if(e.on() && running && !menu)play(Cue.DAMAGE.id(),e.grade(Math.min(e.grade(),loss<=2?1:loss<=6?2:3)),false,false);
        }
    }
    void event(Cue cue){
        if(!running||menu||cue==null)return;
        Effect e=library.get(cue.id());
        if(e.on())play(cue.id(),e,cue.server(),false);
    }
    void sound(String id){if(id!=null && !id.startsWith("@") && !id.startsWith("!"))custom(id);}
    void interact(String type){if(type!=null)custom("!"+type);}
    void track(Object target,int id,String domain) {
        if(personal && valid && active() && solo && !menu){
            motion.poll(target,id,domain,now(),(key,i)->learning()?(i==0?0:-1):library.marker(key,i),this::custom);
            if(learning() && inspectedClip!=null){
                if(!motion.has(inspectedClip))inspectedClip=null;
                else if(now()>=markerNoticeUntil){
                    int ms=motion.marker(inspectedClip);
                    if(ms>=0)message=tr("Кадр · ","Frame · ")+ms+tr(" мс · K метка · "," ms · K mark · ")+inspectedClip;
                }
            }
            if(playingClip!=null && !motion.has(playingClip))cancelClip();
        }
    }
    private void custom(String id) {
        if(!valid||!personal||!solo||menu||!active()||!Library.custom(id))return;
        if(learning()) {
            if(id.startsWith("@"))inspectedClip=id;
            if(!library.history.contains(id))message=(motion.timed(id)?tr("Кадр · ","Frame · "):tr("Найдено · ","Found · "))+id;
            library.remember(id);
            return;
        }
        Effect e=library.get(id);
        if(e.on())play(id,e,false,false);
    }
    private boolean play(String id,Effect effect,boolean network,boolean inSettings){
        long ms=now();
        if(!valid || ms-lastTick>1000 || learning() || (!inSettings && !running))return false;
        boolean linear=kind()==Protocol.Kind.LINEAR;
        int duration=linear?(mode==0?Math.max(600,effect.ms()):selected.time(effect.ms())):effect.ms();
        boolean blend=library.blend && !network && kind()==Protocol.Kind.VIBRATION;
        // Keep manual tests separate. If a clip joins a gameplay vibration,
        // that clip continues to own cancellation until the series ends.
        String source=!blend?null:inSettings?"preview":id.equals("test")?"test":"game";
        String clip=!inSettings && id.startsWith("@")?id:null;
        boolean join=source!=null && source.equals(series)
            && (clip==null || playingClip==null || clip.equals(playingClip));
        Span span=limit.plan(duration,network,ms,join);
        if(span==null || mode!=0 && (link==null || !(span.merged()
            ?link.extend(effect.grade(),span.duration())
            :(!inSettings || arm()) && link.pulse(effect.grade(),effect.ms(),effect.shape(),blend)))){
            reason=tr("Пауза между импульсами","Wait for cooldown");
            return false;
        }
        limit.accepted(span,network,blend?100:520);
        series=source;
        if(!span.merged() || clip!=null)playingClip=clip;
        waveAt=span.start();waveMs=span.duration();
        int level=Math.min(cap,effect.grade());
        if(!span.merged()){waveGrade=level;waveShape=linear?0:effect.shape();}
        else if(level>waveGrade){waveGrade=level;waveShape=0;}
        lastEvent="test".equals(id)?tr("Тест","Test"):Library.label(id,ru);
        reason=(span.merged()?tr("Слитно","Blended"):mode==0?tr("Просмотр","Preview"):tr("Импульс","Pulse"))
            +" · "+waveGrade+"/3 · "+waveMs+tr(" мс"," ms");
        if(playingClip!=null)reason+=motion.timed(playingClip)?tr(" · кадр"," · frame"):tr(" · таймер"," · timer");
        if(!inSettings && mode==0)message=lastEvent+" · "+reason;
        return true;
    }
}
