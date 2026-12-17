package io.github.ttxstm.tandem;

import java.util.ArrayDeque;
import java.util.Locale;

final class Feedback {
    enum Cue {
        DAMAGE("Получение урона","Damage",3,430,true),
        XP("Получение опыта","XP gained",1,220,true),
        ACHIEVEMENT("Достижение","Advancement",2,550,true),
        JUMP("Прыжок","Jump",1,220), BLOCK("Обычный блок","Block broken",1,250),
        ORE("Добыча руды","Ore mined",2,440), BITE("Всплеск у поплавка","Bobber splash",2,360),
        FLIGHT("Старт на элитрах","Start gliding",2,390), LAND("Посадка","Landing",1,260),
        SNEAK("Дважды присесть","Double crouch",1,270),
        WAYSTONE("Waystones · блок","Waystones · block",2,460),
        SCROLL("Waystones · предмет","Waystones · item",1,340),
        BOARD("Farmer’s · доска","Farmer’s · board",1,240), POT("Farmer’s · котелок","Farmer’s · pot",1,320),
        MUTE("Voice Chat · выкл.","Voice Chat · mute",1,210), UNMUTE("Voice Chat · вкл.","Voice Chat · unmute",1,400),
        WARMUP("EssentialsX · телепорт","EssentialsX · warmup",1,300),
        SKILL("AuraSkills · уровень","AuraSkills · level",2,460),
        MCMMO("mcMMO · уровень","mcMMO · level",2,470);
        final String ru,en;
        final Effect initial;
        Cue(String ru,String en,int level,int ms){this(ru,en,level,ms,false);}
        Cue(String ru,String en,int level,int ms,boolean on) {
            this.ru=ru;this.en=en;initial=new Effect(on,level,ms,0);
        }
        String id(){return name().toLowerCase(Locale.ROOT);}
        boolean server(){return this==WARMUP || this==SKILL || this==MCMMO;}
        boolean vanilla(){return ordinal()<=SNEAK.ordinal();}
    }
    static Cue remote(int id) {
        return switch(id){case 1->Cue.WARMUP; case 2->Cue.SKILL; case 4->Cue.MCMMO; default->null;};
    }
    record Effect(boolean on,int grade,int ms,int shape,int delay) {
        Effect(boolean on,int grade,int ms,int shape){this(on,grade,ms,shape,0);}
        Effect {
            if(grade<1||grade>3||ms<150||ms>750||shape<0||shape>2||delay<0||delay>2000) throw new IllegalArgumentException();
        }
        Effect toggle(){return new Effect(!on,grade,ms,shape,delay);}
        Effect grade(int n){return new Effect(on,n,ms,shape,delay);}
        Effect duration(int n){return new Effect(on,grade,n,shape,delay);}
        Effect shape(int n){return new Effect(on,grade,ms,n,delay);}
        Effect delay(int n){return new Effect(on,grade,ms,shape,n);}
        String encode(){return (on?"1":"0")+" "+grade+" "+ms+" "+shape+" "+delay;}
        static Effect parse(String data){
            String[] v=data.split(" ");
            if((v.length!=4 && v.length!=5) || !v[0].matches("[01]")) throw new IllegalArgumentException();
            return new Effect(v[0].equals("1"),Integer.parseInt(v[1]),Integer.parseInt(v[2]),Integer.parseInt(v[3]),
                v.length==5?Integer.parseInt(v[4]):0);
        }
    }

    record Span(long start,long end,boolean merged){
        int duration(){return (int)(end-start);}
    }

    static final class Limit {
        static final int MAX_SERIES=2000;
        private final ArrayDeque<Span> bursts=new ArrayDeque<>();
        private long next=Long.MIN_VALUE,remote=Long.MIN_VALUE;

        // Reserve only the new tail of an overlap. Never add pulse lengths together.
        // Retain bursts crossing the window boundary even after their start ages out.
        Span plan(int ms,boolean network,long now,boolean join) {
            long since=now-10_000;
            while(!bursts.isEmpty() && bursts.getFirst().end()<=since)bursts.removeFirst();
            int starts=0,remaining=4500;
            for(Span b:bursts){
                if(b.start()>since)starts++;
                remaining-=(int)(b.end()-Math.max(since,b.start()));
            }
            Span previous=bursts.peekLast();
            if(join && !network && previous!=null && now<previous.end()){
                long end=Math.min(previous.start()+MAX_SERIES,Math.min(now+ms,previous.end()+remaining));
                // A shorter, stronger cue may still raise the current level.
                return new Span(previous.start(),Math.max(previous.end(),end),true);
            }
            if(now<next || network && now<remote || starts>=6 || ms>remaining)return null;
            return new Span(now,now+ms,false);
        }
        void accepted(Span span,boolean network,int rest) {
            if(span.merged())bursts.removeLast();
            bursts.addLast(span);
            next=span.end()+rest;
            if(network)remote=span.start()+5000;
        }
    }
}
