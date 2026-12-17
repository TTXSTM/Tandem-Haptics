package io.github.ttxstm.tandem;

import java.util.*;
import static io.github.ttxstm.tandem.Feedback.*;

/** Pixel-aligned, resolution-independent screen. The exact same painter runs in both modern clients. */
final class Studio {
    interface Canvas {
        void rect(int x,int y,int w,int h,int argb);
        void text(String s,int x,int y,int argb);
        int width(String s);
    }
    static final int PAPER=0xfffaf5ff, GREY=0xffb6adc9, QUIET=0xff948aa9, BG=0xff13111f, CARD=0xff201c30,
        TILE=0xff2e2842, HOT=0xffff94b2, IRIS=0xffbf9eff, WARM=0xffffb095, GREEN=0xff85edcd, INK=0xff261327;
    private static final String[] TABS_R={"Игра","Моды","Мои · 18+","Устройство"};
    private static final String[] TABS_E={"Game","Mods","My cues · 18+","Device"};
    private record Zone(int x,int y,int w,int h,Runnable fn) {
        boolean has(double a,double b){return a>=x && a<x+w && b>=y && b<y+h;}
    }
    private final List<Zone> areas=new ArrayList<>();
    private final Map<String,Float> switches=new HashMap<>();
    private final Session s;
    private boolean reviewing;
    private long exampleAt;
    private int exampleStep;
    private final Library store;
    private final String[] focus={Cue.DAMAGE.id(),Cue.WAYSTONE.id(),"",""};
    private final int[] scroll=new int[4];
    private List<String> rows=List.of();
    private Canvas g;
    private int w,h,x0,y0,mx,my,tab,filter,page,maxScroll;
    private int sliderX, sliderY, sliderW,grabX,grabW;
    private long clock,noticeUntil;
    private boolean closed,leaving,typing,compact,editDelay;
    private String search="",notice="",tooltip="",dragging="";
    private double lastFrame;
    private float easing;
    private static final int TOP=89;
    Studio(Session session){this.s=session;store=s.library;s.prepare();}
    private String t(String ru,String en){return s.tr(ru,en);}
    private String ms(int n){return n+t(" мс"," ms");}
    private boolean has(int x,int y,int a,int b){return mx>=x&&mx<x+a&&my>=y&&my<y+b;}
    private String chosen(){return tab==3?Cue.DAMAGE.id():focus[tab];}
    private void tip(String value){tooltip=value;}
    private void toast(String text){notice=text;noticeUntil=Session.now()+2100;}
    private void rect(int x,int y,int a,int b,int c){if(a>0&&b>0)g.rect(x+x0,y+y0,a,b,c);}
    private static int mix(int a,int b,double n) {
        n=Math.min(1,Math.max(0,n));int val=0xff000000;
        for(int i=0;i<24;i+=8)val|=(int)Math.round(((a>>>i)&255)*(1-n)+((b>>>i)&255)*n)<<i;
        return val;
    }
    private void box(int x,int y,int a,int b,int r,int col) {
        r=Math.min(r,Math.min(a,b)/2);
        if(r<=0){rect(x,y,a,b,col);return;}
        rect(x,y+r,a,b-2*r,col);
        for(int i=0;i<r;i++){
            int d=(int)Math.round(r-Math.sqrt(r*r-Math.pow(r-i-.5,2)));
            rect(x+d,y+i,a-2*d,1,col);rect(x+d,y+b-1-i,a-2*d,1,col);
        }
    }
    private void type(String v,int x,int y,int col){g.text(v,x+x0,y+y0,col);}
    private String fit(String v,int a) {
        if(a<=4)return "";
        if(g.width(v)<=a)return v;
        int left=0,right=v.length();
        while(left<right){
            int n=(left+right+1)/2;
            if(g.width(v.substring(0,n)+"…")<=a)left=n;else right=n-1;
        }
        return v.substring(0,left)+"…";
    }
    private void label(String v,int x,int y,int a,int c) {
        String clipped=fit(v,a);type(clipped,x,y,c);
        if(!clipped.equals(v)&&has(x,y-3,a,14))tip(v);
    }
    private void center(String v,int x,int y,int a,int b,int c) {
        String clipped=fit(v,a-6);
        type(clipped,x+(a-g.width(clipped))/2,y+(b-8)/2,c);
        if(!v.equals(clipped)&&has(x,y,a,b))tip(v);
    }
    private void hit(int x,int y,int a,int b,Runnable cb){
        if(cb!=null)areas.add(new Zone(x,y,a,b,cb));
    }
    private void button(String text,int x,int y,int a,int b,boolean selected,boolean enabled,Runnable cb) {
        boolean hover=enabled&&has(x,y,a,b);
        int color=selected?IRIS:TILE;
        if(!enabled)color=0xff252135;
        box(x,y,a,b,5,hover?mix(color,PAPER,.13):color);
        center(text,x,y,a,b,!enabled?QUIET:selected?INK:PAPER);
        if(enabled)hit(x,y,a,b,cb);
    }
    private void action(String text,int x,int y,int a,int b,int c,boolean enabled,Runnable cb) {
        box(x,y,a,b,6,!enabled?TILE:has(x,y,a,b)?mix(c,PAPER,.24):c);
        center(text,x,y,a,b,enabled?INK:QUIET);
        if(enabled)hit(x,y,a,b,cb);
    }
    private void logo(int x,int y){
        int[] heights={5,11,16,8,12,5};
        for(int i=0;i<heights.length;i++)
            box(x+i*3,y-heights[i]/2,2,heights[i],1,mix(IRIS,HOT,i/5.0));
    }
    static void wave(Canvas c,int x,int y,int len,int peak,long now,long since,int duration,int grade,int shape,boolean bright){
        double progress=(now-since)/(double)Math.max(1,duration);
        double envelope=progress>=0 && progress<1?Math.sin(progress*Math.PI):0;
        double scale=shape==1?.36+.64*progress:shape==2?1-.64*progress:1;
        double energy=envelope==0?0:envelope*scale*(.48+.18*grade);
        double t=now/430.0;
        for(int i=0;i<len;i+=3) {
            double u=(i+1.5)/len;
            double mask=Math.pow(Math.max(0,Math.sin(Math.PI*u)),.82);
            double beat=.18+.49*Math.abs(Math.sin(u*11.7-t))+.30*Math.abs(Math.cos(u*22.2+t*1.7));
            double crest=Math.exp(-Math.pow((u-(progress*1.32-.16))/.20,2));
            double v=mask*(beat*(bright?.45:.31)+energy*(.35+.76*crest));
            int dy=Math.max(1,(int)Math.round(Math.min(1,v)*peak));
            int color=mix(IRIS,mix(HOT,WARM,Math.max(0,u*2-1)),Math.min(1,u*2));
            if(dy>3)c.rect(x+i,y-dy-2,2,dy*2+5,(color&0xffffff)|0x2a000000);
            c.rect(x+i,y-dy,2,dy*2+1,mix(0xff36294e,color,Math.min(1,.55+.48*v+energy)));
        }
    }

    void draw(Canvas canvas,int width,int height,int mouseX,int mouseY) {
        g=canvas;clock=Session.now();
        advanceExample();
        easing=(float)(lastFrame==0?1:1-Math.exp(-Math.max(1,clock-lastFrame)/68.0));
        lastFrame=clock;
        w=Math.min(510,width-8);h=Math.min(328,height-8);
        x0=(width-w)/2;y0=(height-h)/2;mx=mouseX-x0;my=mouseY-y0;
        compact=h<270;
        areas.clear();tooltip="";sliderW=0;
        canvas.rect(0,0,width,height,0x990c0916);
        box(-2,-2,w+4,h+5,13,0x66100d19);
        box(0,0,w,h,12,0xff463950);box(1,1,w-2,h-2,11,BG);
        logo(12,14);type("TANDEM",35,10,PAPER);
        if(w>=382)type("HAPTICS",82,10,QUIET);
        button(t("Лимит ","Limit ")+s.cap+"/3",w-188,6,79,16,false,true,()->changeCap(s.cap%3+1));
        String output=s.mode==0?t("Просмотр","Preview"):s.mode==1?"Intiface v4":"Intiface v3";
        button(output,w-105,6,73,16,tab==3,true,()->changeTab(3));
        button("×",w-28,6,19,16,false,true,()->closed=true);
        box(10,27,w-20,34,8,0xff271d39);
        int split=(int)(w*.45);
        boolean recent=clock-s.waveAt>=0 && clock-s.waveAt<s.waveMs+400;
        String line=recent?s.lastEvent:tab==3?t("Источник сигнала","Output device"):
            tab==2?t("Личный профиль","Private profile"):t("Мой отклик","My feedback");
        label(line,19,33,split-19,PAPER);
        label(recent?s.reason: s.mode==0?t("Без устройства","Screen only"):
            s.selected==null?t("Выбери мотор","Choose motor"):s.selected.label(),19,46,split-20,recent?HOT:GREY);
        wave(g,x0+split+2,y0+43,w-split-24,13,clock,s.waveAt,s.waveMs,s.waveGrade,s.waveShape,true);
        int tw=(w-20)/4;
        for(int i=0;i<4;i++) {
            int k=i,x=10+tw*i;
            boolean over=has(x,64,tw,21);
            if(over)box(x,64,tw,19,5,CARD);
            center((s.ru?TABS_R:TABS_E)[k],x,64,tw,19,tab==i?HOT:over?PAPER:GREY);
            if(tab==i)box(x+9,82,tw-18,2,1,HOT);
            hit(x,64,tw,21,()->changeTab(k));
        }
        if(tab==3)devices();
        else if(tab==2 && !(s.personal&&s.solo))privacy();
        else events();
        footer();
        if(store.failed)tip(t("Настройки не сохранены","Settings could not be saved"));
        if(!tooltip.isEmpty() && clock>=noticeUntil) {
            int a=Math.min(w-8,g.width(tooltip)+14);
            int x=Math.clamp(mx-a/2,4,w-4-a),y=my>h-44?my-22:my+12;
            box(x,y,a,17,5,0xff534267);center(tooltip,x,y,a,17,PAPER);
        }
    }
    private void changeTab(int n){
        exampleStep=0;
        tab=n;reviewing=false;typing=false;noticeUntil=0;dragging="";store.save();switches.clear();
    }
    private void changeCap(int cap){
        exampleStep=0;s.stopPreview();
        s.cap=cap;s.confirmed=false;
    }
    private void privacy(){
        int y=TOP,b=h-TOP-35;
        box(10,y,w-20,b,8,CARD);
        center(t("18+   ·   Личные события","18+   ·   Private cues"),10,y+6,w-20,16,HOT);
        center(t("Только в своём одиночном мире без LAN.","Private singleplayer only. LAN must be off."),12,y+25,w-24,14,PAPER);
        center(store.preset.isEmpty()?t("Выбирай отдельные звуки и анимации.","Choose individual sounds and animations."):
            t("Профиль · ","Preset · ")+store.preset,12,y+39,w-24,14,GREY);
        if(b>=122)center(t("Включается на один сеанс.","Permission lasts one session."),12,y+55,w-24,14,GREY);
        action(s.solo?t("Мне есть 18 · Разрешить","I am 18+ · Enable"):t("Требуется одиночный мир","Requires a private world"),
            w/2-92,y+b-34,184,23,IRIS,s.solo,()->{
                s.personal=true;scroll[2]=0;
                filter=!store.history.isEmpty()?1:store.catalog.stream().anyMatch(k->store.get(k).on())?2:
                    store.catalog.stream().anyMatch(Studio::sexmod)?5:0;
            });
    }
    private static boolean sexmod(String id){
        return id.startsWith("sexmod:")||id.startsWith("@sexmod:")||id.startsWith("!sexmod:");
    }
    private void events(){
        int top=TOP, left=10, a=(w-24)/2, dx=a+15, dw=w-dx-10;
        if(tab==2) {
            int field=w-208;
            box(10,top,field,18,5,typing?0xff493559:CARD);
            label(search.isEmpty()&&!typing?t("Поиск по ID","Search IDs"):search+(typing?"_":""),16,top+5,field-12,PAPER);
            hit(10,top,field,18,()->typing=true);
            String[] modes=s.ru?new String[]{"Все","Недавние","Активные","Анимации","ПКМ","Sexmod"}:new String[]{"All","Recent","Enabled","Animations","Clicks","Sexmod"};
            button(modes[filter],field+13,top,65,18,filter!=0,true,()->{
                filter=(filter+1)%modes.length;
                if(filter==5 && store.catalog.stream().noneMatch(Studio::sexmod))filter=0;
                scroll[2]=0;
            });
            button(t("Поймать · 15с","Learn · 15s"),field+81,top,90,18,false,true,()->{
                if(s.learn()){leaving=true;closed=true;}
            });
            button("×",w-34,top,24,18,false,true,()->{s.personal=false;search="";scroll[2]=0;});
            top+=21;
        }
        int b=h-top-35;
        box(left,top,a,b,8,CARD);
        int row=compact?19:23;
        page=Math.max(1,(b-20)/row);
        refreshRows();
        maxScroll=Math.max(0,rows.size()-page);
        int first=scroll[tab]=Math.clamp(scroll[tab],0,maxScroll);
        if(!rows.contains(chosen()))focus[tab]=rows.isEmpty()?"":rows.getFirst();
        if(rows.isEmpty()) {
            center(t("Нет событий","No events"),left,top+6,a,16,GREY);
            center(t("Фильтр → Все","Filter → All"),left,top+23,a,14,IRIS);
        }
        for(int i=0;i<page && first+i<rows.size();i++) {
            String id=rows.get(first+i);
            Effect val=store.get(id);
            int y=top+3+i*row;
            boolean selected=chosen().equals(id),hot=has(left+2,y,a-4,row-1);
            if(hot||selected)box(left+3,y,a-6,row-1,5,selected?0xff443056:0xff31273f);
            if(selected)box(left+3,y+3,2,row-7,1,HOT);
            int nameX=left+10;
            if(tab==2){
                boolean anim=id.startsWith("@"),click=id.startsWith("!");
                type(anim?"A":click?"C":"S",nameX,y+(row-9)/2,anim?IRIS:click?GREEN:WARM);
                if(has(nameX-2,y,12,row))tip(anim?t("Анимация","Animation"):click?t("Правый клик","Right click"):t("Звук","Sound"));
                nameX+=10;
            }
            String display=Library.label(id,s.ru);
            if(id.startsWith("@") && display.contains(":animation."))
                display=display.substring(display.indexOf(":animation.")+11);
            label(display,nameX,y+(row-9)/2,left+a-36-nameX,val.on()?PAPER:GREY);
            if(id.startsWith("@") && has(nameX,y,left+a-36-nameX,row))tip(id);
            hit(left+3,y,a-35,row-1,()->focus[tab]=id);
            int sx=left+a-29,sy=y+(row-11)/2;
            float aim=val.on()?1:0;
            float old=switches.getOrDefault(id,aim);
            float pos=old+(aim-old)*easing;switches.put(id,pos);
            box(sx,sy,21,11,5,mix(0xff544b65,IRIS,pos));
            box(sx+2+Math.round(pos*10),sy+2,7,7,3,mix(PAPER,INK,pos));
            hit(sx-3,y,28,row-1,()->{focus[tab]=id;store.set(id,store.get(id).toggle());store.save();});
        }
        int bottom=top+b-17;
        label(rows.isEmpty()?"0":(first+1)+"–"+Math.min(rows.size(),first+page)+" / "+rows.size(),left+8,bottom+3,a-55,GREY);
        button("‹",left+a-45,bottom,19,14,false,first>0,()->scroll[tab]-=page);
        button("›",left+a-23,bottom,19,14,false,first<maxScroll,()->scroll[tab]+=page);
        edit(dx,top,dw,b);
    }

    private String lastSearch;
    private int lastFilter=-1,lastCount=-1,lastTab=-1;
    private void refreshRows(){
        if(tab==lastTab&&Objects.equals(search,lastSearch)&&filter==lastFilter&&lastCount==store.catalog.size()&&
              !(tab==2 && filter==2 && store.dirty))return;
        lastSearch=search;lastFilter=filter;lastCount=store.catalog.size();lastTab=tab;
        List<String> out=new ArrayList<>();
        if(tab!=2) {
            for(Cue c:Cue.values()) {
                if(c.vanilla()!=(tab==0))continue;
                if(!s.fabric && (c.server()||c==Cue.UNMUTE||c==Cue.MUTE))continue;
                out.add(c.id());
            }
        } else {
            var from=filter==1?store.history:store.catalog;
            for(String id:from) {
                if(filter==2&&!store.get(id).on()||filter==3&&!id.startsWith("@"))continue;
                if(filter==4&&!id.startsWith("!") || filter==5&&!sexmod(id))continue;
                if(search.isEmpty()||id.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)))out.add(id);
            }
        }
        rows=out;
    }

    private void edit(int x,int y,int a,int b){
        box(x,y,a,b,8,CARD);
        String id=chosen();
        if(id.isEmpty()){
            center(t("Нажми «Поймать»","Press Learn"),x,y+8,a,15,HOT);
            center(t("и выполни действие","then perform action"),x,y+22,a,15,PAPER);
            center(t("без вибрации","without vibration"),x,y+36,a,15,GREY);
            return;
        }
        Effect e=store.get(id);
        boolean tiny=b<111;
        boolean anim=id.startsWith("@");
        boolean timing=anim && editDelay;
        label(Library.label(id,s.ru),x+8,y+7,a-(anim?94:34),PAPER);
        if(anim){
            button("+"+ms(e.delay()),x+a-83,y+3,57,15,timing,true,()->editDelay=!editDelay);
            if(has(x+a-83,y+3,57,15))tip(store.markerCount(id)>1?
                t("Меток в цикле · ","Markers per loop · ")+store.markerCount(id)+t(" · правка оставит одну"," · editing keeps one"):
                t("Метка в клипе · 1 тик = 50 мс","Timeline marker · 1 tick = 50 ms"));
        }
        button("",x+a-23,y+3,19,15,false,true,()->{store.reset(id);store.save();lastCount=-1;toast(t("Сброшено","Restored"));});
        int rx=x+a-18,ry=y+6;
        rect(rx+1,ry+2,7,1,GREY);rect(rx+7,ry+3,1,5,GREY);rect(rx+2,ry+7,5,1,GREY);
        for(int i=0;i<3;i++){rect(rx+i,ry+2-i,1,1,GREY);rect(rx+i,ry+2+i,1,1,GREY);}
        if(has(x+a-23,y+3,19,15))tip(t("Вернуть исходные значения","Restore defaults"));
        int top=y+(tiny?19:24),bh=tiny?14:17, bt=y+b-bh-6;
        int sub=bt-(tiny?22:30);
        int strength=tiny?35:43;
        label(t("Сила","Level"),x+8,top+(bh-8)/2,strength-5,GREY);
        int seg=(a-strength-9)/3;
        for(int i=1;i<=3;i++) {
            int value=i;
            button(""+value,x+strength+(i-1)*seg,top,seg-2,bh,e.grade()==i,true,()->store.set(id,store.get(id).grade(value)));
        }
        int sy=b>=156?top+bh+12:(top+bh+sub)/2-5;
        int tx=x+10;int tw=a-21;
        String value=ms(timing?e.delay():e.ms());
        type(value,x+a-9-g.width(value),sy,HOT);
        String what=timing?t("Метка","Marker"):t("Время","Time");
        if(anim && store.markerCount(id)>1)what+="  ×"+store.markerCount(id);
        label(what,tx,sy,tw-50,GREY);
        int cy=sy+13;
        box(tx,cy,tw,3,1,TILE);int p=(int)Math.round((timing?e.delay()/2000.0:(e.ms()-150)/600.0)*tw);
        if(p>0)box(tx,cy,p,3,1,HOT);
        box(tx+p-3,cy-2,7,7,3,PAPER);
        sliderX=tx;sliderY=cy;sliderW=tw;
        if(b>=156) {
            int panelY=cy+13,panelH=bt-panelY-19;
            box(x+6,panelY,a-12,panelH,6,0xff191527);
            int max=tw-8,mid=panelY+panelH/2;
            double elapsed=(clock-s.waveAt)/(double)e.ms();
            boolean testing=elapsed>=0 && elapsed<1 && Library.label(id,s.ru).equals(s.lastEvent);
            int n=s.kind()==Protocol.Kind.LINEAR?max:(int)Math.round(max*e.ms()/750.0);
            int peak=Math.max(2,panelH/2-5);
            for(int i=0;i<max;i+=4){
                double ratio=i/(double)n;
                int col=i<n?mix(IRIS,HOT,ratio):0xff514461;
                double shape=s.kind()==Protocol.Kind.LINEAR?1-Math.abs(1-2*ratio):e.shape()==0?1:e.shape()==1?.33+.67*ratio:1-.67*ratio;
                int ticks=i>=n?0:Math.max(1,(int)Math.round(peak*e.grade()/3.0*shape));
                if(testing && Math.abs(ratio-elapsed)<.04)col=PAPER;
                rect(tx+4+i,mid-ticks,2,2*ticks+1,col);
            }
            if(has(x+6,panelY,a-12,panelH))tip(t("Заданный эффект до общего лимита","Requested effect before global limit"));
        }
        if(s.kind()==Protocol.Kind.LINEAR){
            int ms=s.mode==0?Math.max(600,e.ms()):s.selected.time(e.ms());
            center(t("Ход и возврат · ","Out and back · ")+ms(ms),x+2,bt,a-4,bh,IRIS);
            return;
        }
        int styleW=(a-12)/3;
        for(int i=0;i<3;i++){
            int k=i;int xx=x+6+i*styleW;
            boolean over=has(xx,bt,styleW-2,bh);
            box(xx,bt,styleW-2,bh,4,e.shape()==i?0xff54394e:over?0xff40364e:TILE);
            for(int q=0;q<7;q++){
                int length=k==0?6:k==1?q+2:8-q;
                rect(xx+styleW/2-11+q*3,bt+(bh-length)/2,2,length,e.shape()==i?HOT:GREY);
            }
            if(over)tip((s.ru?new String[]{"Ровный","Нарастание","Затухание"}:new String[]{"Steady","Rise","Fade"})[i]);
            hit(xx,bt,styleW-2,bh,()->store.set(id,store.get(id).shape(k)));
        }
        if(b>=125){
            label(t("Форма импульса","Shape"),x+9,bt-13,a-82,GREY);
            String form=(s.ru?new String[]{"Ровный","Рост","Спад"}:new String[]{"Steady","Rise","Fade"})[e.shape()];
            type(form,x+a-9-g.width(form),bt-13,IRIS);
        }
    }
    private String outputName(Protocol.Kind kind){
        return switch(kind){
            case VIBRATION -> t("Вибрация","Vibration");
            case ROTATION -> t("Вращение","Rotation");
            case LINEAR -> t("Линейный ход","Linear travel");
        };
    }
    private void confirmMotion(int x,int y,int a,int b){
        boolean linear=s.kind()==Protocol.Kind.LINEAR;
        int offset=y+Math.max(4,(b-98)/2);
        center(outputName(s.kind())+"   ·   "+(linear?"50% → "+(50+(s.reverse?-5:5)*s.cap)+"% → 50%":
            t("До 1/3 скорости","Up to 1/3 speed")),x,offset,a,14,HOT);
        center(linear?t("Проверь, что механизм в центре (50%).","Check the mechanism is at center (50%)."):
            t("Проверь направление и свободный ход.","Check direction and clearance."),x,offset+16,a,13,PAPER);
        center(linear?t("Начатый ход может завершиться после стопа.","A move may finish after a stop request."):
            t("Вращение может начаться от события игры.","A game event can start rotation."),x,offset+31,a,13,WARM);
        center(t("Держи физический выключатель под рукой.","Keep a physical stop within reach."),x,offset+46,a,13,GREY);
        center(s.mode==2?t("v3 · стоп для всего устройства","v3 · device-wide stop"):
            t("Подтверждение на один сеанс","Permission for this session"),x,offset+60,a,12,GREY);
        int right=Math.min(192,a-97);
        button(t("Назад","Back"),x+6,offset+76,a-right-16,19,false,true,()->reviewing=false);
        action(linear?t("Центр проверен","Center checked"):t("Разрешить вращение","Allow rotation"),
            x+a-right-6,offset+76,right,19,IRIS,true,()->{s.confirmed=true;reviewing=false;});
    }
    private void diagram(int x,int y,int a,int b){
        if(b<26)return;
        box(x,y,a,b,6,0xff191527);
        int cy=y+b/2;
        double p=(clock-s.waveAt)/(double)Math.max(1,s.waveMs);
        boolean active=s.waveAt!=0&&p>=0&&p<1;
        double amplitude=active?1-Math.abs(2*p-1):0;
        int grade=active?s.waveGrade:s.cap;
        if(s.kind()==Protocol.Kind.VIBRATION){
            wave(g,x+x0+10,y0+cy,a-20,Math.min(18,b/2-3),clock,s.waveAt,s.waveMs,s.waveGrade,s.waveShape,true);
            return;
        }
        if(s.kind()==Protocol.Kind.LINEAR){
            int span=Math.min(174,(a-76)/2),cx=x+a/2;
            rect(cx-span,cy-1,span*2,3,TILE);
            for(int i=-5;i<=5;i++)rect(cx+span*i/5-1,cy-4,2,9,i==0?PAPER:QUIET);
            int travel=(s.reverse?-1:1)*span*grade/10;
            rect(Math.min(cx,cx+travel),cy-1,Math.abs(travel),3,HOT);
            int pos=cx+(int)Math.round(travel*amplitude);
            box(pos-4,cy-6,9,13,4,IRIS);
            center("0%",x,cy-7,(a-2*span)/2-2,14,GREY);
            center("100%",cx+span+2,cy-7,(a-2*span)/2-2,14,GREY);
            if(b>=52)center("50% → "+(50+(s.reverse?-5:5)*grade)+"% → 50%",x,y+3,a,12,HOT);
        }else{
            int r=Math.min(25,(b-10)/2),cx=x+a/2;
            for(int i=0;i<32;i++){
                double angle=(i/16.0-(active?p*(s.reverse?-2:2):0))*Math.PI;
                rect(cx+(int)Math.round(Math.cos(angle)*r)-1,cy+(int)Math.round(-Math.sin(angle)*r)-1,3,3,
                    mix(TILE,active?HOT:IRIS,1-i/32.0));
            }
            center(s.reverse?"CCW":"CW",cx-r,cy-6,r*2,12,PAPER);
            label(t("Скорость","Speed")+"  "+grade+"/9",x+10,cy-4,a/2-r-18,IRIS);
            label(t("До 1/3","Max 1/3"),cx+r+12,cy-4,a/2-r-16,GREY);
        }
    }
    // This demonstration is screen-only. Leaving the view cancels remaining steps.
    private void advanceExample(){
        if(exampleStep==0)return;
        long elapsed=clock-exampleAt;
        if(tab!=3 || closed || s.mode!=0 || s.link!=null || s.kind()!=Protocol.Kind.VIBRATION
            || !store.blend || elapsed>=600){exampleStep=0;return;}
        if(exampleStep==1 && elapsed>=200){
            s.preview("test",new Effect(true,3,250,0));
            exampleStep=2;
        }
        if(exampleStep==2 && elapsed>=450){
            s.preview("test",new Effect(true,1,550,0));
            exampleStep=0;
        }
    }
    private void blendControls(int x,int y,int span){
        for(int i=0;i<2;i++){
            boolean blend=i==0;
            button(blend?t("Слитно","Blend"):t("Пауза 520 мс","Gap 520 ms"),
                x+i*span,y,span-3,18,store.blend==blend,true,()->{
                    if(store.blend==blend)return;
                    exampleStep=0;s.stopPreview();store.blend(blend);store.save();
                });
        }
        if(has(x,y,span-3,18))tip(t("До 2 с · сильнее без остановки","Up to 2 s · stronger cues raise intensity"));
        int right=x+2*span;
        if(s.mode==0){
            button(t("Пример","Example"),right,y,span-3,18,false,store.blend,()->{
                if(s.mode==0 && s.link==null && s.preview("test",new Effect(true,1,600,0))){
                    exampleAt=s.waveAt;exampleStep=1;
                }
            });
            if(has(right,y,span-3,18))tip(t("Без мотора · 1 → 3 → 1 с учётом лимита","Screen only · 1 → 3 → 1 under the cap"));
        }else center(s.mode==2?t("v3 · общий стоп","v3 · stops all"):t("До 2 с","Up to 2 s"),right,y,span-3,18,GREY);
    }
    private void devices(){
        int x=10,y=TOP,a=w-20,b=h-y-35;
        box(x,y,a,b,8,CARD);
        if(reviewing && s.needsConfirmation()){confirmMotion(x,y,a,b);return;}
        reviewing=false;
        int span=(a-10)/3;
        for(int i=0;i<3;i++){
            int k=i;
            button(i==0?t("Просмотр","Preview"):"Intiface v"+(i==1?4:3),x+6+i*span,y+6,span-3,18,s.mode==k,true,()->{
                if(k!=s.mode || k!=0&&s.link==null){s.resetLink(k);s.waveAt=0;}
            });
        }
        if(s.mode==0){
            for(var k:Protocol.Kind.values()){
                button(outputName(k),x+6+k.ordinal()*span,y+28,span-3,18,s.simulation==k,true,()->{
                    exampleStep=0;s.stopPreview();s.simulation=k;s.reverse=false;
                });
            }
            if(s.kind()==Protocol.Kind.VIBRATION)blendControls(x+6,y+50,span);
            else if(b>=130)center(t("Только на экране · выход выключен","Screen only · output disabled"),x,y+49,a,17,GREY);
        }else{
            int iy=y+28;
            LocalLink link=s.link;
            List<Protocol.Motor> motors=link==null?List.of():link.motors();
            boolean wait=link!=null&&link.phase()==LocalLink.Phase.CONNECTING;
            boolean fail=link==null||link.phase()==LocalLink.Phase.FAILED;
            String value=wait?t("Подключение…","Connecting…"):fail?t("Нет связи · повторить","Offline · retry"):
                motors.isEmpty()?t("Нет моторов · повторить","No outputs · retry"):s.selected==null?
                t("Выбрать мотор","Select motor")+" ("+motors.size()+")  ›":outputName(s.kind())+"  ·  "+s.selected.label()+"  ›";
            button(value,x+6,iy,a-12,18,false,!wait,()->{
                if(fail||motors.isEmpty())s.resetLink(s.mode);
                else s.cycle(motors);
            });
            if(s.selected!=null && s.selected.motion()){
                boolean linear=s.selected.linear();
                int half=(a-14)/2;
                String dir=linear?t("К позиции ","Toward ")+(50+(s.reverse?-5:5)*s.cap)+"%":
                    !s.selected.reversible()?t("По умолчанию","Default direction"):
                    s.reverse?t("Против часовой","Counterclockwise"):t("По часовой","Clockwise");
                button(dir,x+6,y+50,half-1,18,false,s.selected.reversible(),s::direction);
                button(s.confirmed?t("Разрешено · сброс","Allowed · reset"):t("Подтвердить","Confirm"),
                    x+8+half,y+50,half-1,18,!s.confirmed,true,()->{
                        if(s.confirmed){s.link.stop();s.confirmed=false;}
                        else reviewing=true;
                    });
            }else if(s.selected!=null && s.selected.level(1,s.cap)>0){
                blendControls(x+6,y+50,span);
            }else{
                center(s.selected!=null&&s.selected.level(1,s.cap)==0?t("Минимум мотора выше лимита","Motor minimum exceeds limit"):
                    s.mode==2?t("v3 · стоп для всего устройства","v3 · stop affects the whole device"):
                    t("v4 · один выбранный мотор","v4 · one selected output"),x+3,iy+22,a-6,13,GREY);
            }
        }
        int cy=y+b-26;
        int dy=s.mode==0 && b<130 && s.kind()!=Protocol.Kind.VIBRATION?49:73;
        diagram(x+6,y+dy,a-12,cy-y-dy-4);
        label(s.kind()==Protocol.Kind.LINEAR?t("Ход до ","Travel ≤ ")+(5*s.cap)+"%":
            s.kind()==Protocol.Kind.ROTATION?t("До 1/3 скорости","Max 1/3 speed"):t("Общий лимит","Global limit"),x+10,cy+6,a-188,PAPER);
        for(int i=1;i<=3;i++){int v=i;button(i+"/3",x+a-179+(i-1)*58,cy,55,19,i==s.cap,true,()->changeCap(v));}
    }

    private void footer(){
        int y=h-28;
        boolean testable=tab==3 || (!chosen().isEmpty() && (tab!=2 || s.personal&&s.solo));
        boolean ready=s.canOutput();
        int right=w-10,goW=w<350?88:103,testW=w<350?69:82;
        String note=clock<noticeUntil?notice:store.inputError?t("Проверь профиль","Check profile"):
            s.needsConfirmation()?t("Подтверди режим","Confirm output"):!ready?t("Выбери мотор","Select motor"):s.mode==0?t("Без устройства","Screen only"):t("Реальный мотор","Live motor");
        label(note,11,y+7,w-testW-goW-33,clock<noticeUntil||store.inputError?WARM:GREY);
        action(s.mode==0?t("Смотреть","Preview"):t("Тест мотора","Test motor"),right-goW-testW-5,y,testW,21,IRIS,ready&&testable,()->{
            String id=tab==3?"test":chosen();
            Effect effect=tab==3?new Effect(true,1,250,0):store.get(id);
            if(!s.preview(id,effect))toast(s.reason.isEmpty()?t("Подожди","Please wait"):s.reason);
            else toast(s.reason);
        });
        action(s.mode==0?t("В игру","Play"):t("Включить","Enable"),right-goW,y,goW,21,HOT,ready,()->{
            if(s.start()){leaving=true;closed=true;}else toast(t("Дождись стопа","Wait for stop"));
        });
    }
    boolean closeRequested(){return closed;}
    void removed(){store.save();if(!leaving)s.stop();}
    void scroll(double amount){
        if(tab==3)return;
        scroll[tab]=Math.clamp(scroll[tab]+(amount>0?-1:1),0,maxScroll);
    }
    void click(double x,double y,int button){
        if(closed||button!=0)return;
        int a=(int)x-x0,b=(int)y-y0;
        typing=false;dragging="";
        if(sliderW>0 && a>=sliderX-3&&a<=sliderX+sliderW+3 && Math.abs(b-sliderY)<=5){
            dragging=chosen();grabX=sliderX;grabW=sliderW;drag(x,y);return;
        }
        for(Zone z:areas)if(z.has(a,b)){
            z.fn.run();lastCount=-1;areas.clear();sliderW=0;return;
        }
    }
    void drag(double x,double y){
        if(!dragging.isEmpty() && grabW>0 && dragging.equals(chosen())){
            double fraction=Math.clamp((x-x0-grabX)/grabW,0.0,1.0);
            Effect e=store.get(dragging);
            store.set(dragging,editDelay && dragging.startsWith("@") ? e.delay((int)Math.round(fraction*40)*50)
                :e.duration(150+(int)Math.round(fraction*60)*10));
        }
    }
    void key(int key){
        if(key==256){if(reviewing)reviewing=false;else if(typing)typing=false;else closed=true;}
        if(typing&&key==259&&!search.isEmpty()){search=search.substring(0,search.length()-1);scroll[2]=0;}
        if(typing&&key==257)typing=false;
        if(!typing && (key==265||key==264))scroll(key==265?1:-1);
    }
    void type(char ch){if(typing&&ch>=32&&ch<127&&search.length()<60){search+=ch;scroll[2]=0;}}
}
