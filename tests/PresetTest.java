package io.github.ttxstm.tandem;

import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Replay the exact preset markers with synthetic controller clocks. */
public class PresetTest {
    public static void main(String[] args) throws Exception {
        int files=0,clips=0,marks=0;
        try(var folders=Files.list(Path.of(args[0]))){
            for(Path dir:folders.filter(Files::isDirectory).toList()){
                Library settings=new Library(dir);
                assert !settings.inputError && !settings.failed && !settings.preset.isEmpty() : dir;
                int count=0;
                for(String id:settings.catalog) {
                    var effect=settings.get(id);
                    assert id.startsWith("@") && effect.on() && effect.grade()<=2 && effect.delay()<=2000;
                    String domain=id.substring(1,id.indexOf(':')), name=id.substring(id.indexOf(':')+1);
                    var clock=new StudioTest.Playback();
                    var sensor=new Motion();
                    AtomicInteger hits=new AtomicInteger();
                    long now=0;
                    clock.ns=System.nanoTime();sensor.poll(clock,22,domain,now,settings::marker,k->{throw new AssertionError(k);});
                    clock.name=name;
                    int n=settings.markerCount(id);
                    for(int cycle=0;cycle<2;cycle++){
                        clock.loop=cycle;
                        int step=cycle==0?25:100;
                        for(int t=0;t<=settings.marker(id,n-1)+step;t+=step){
                            clock.pos=t/50.0;clock.ns=System.nanoTime();now+=50;
                            sensor.poll(clock,22,domain,now,settings::marker,k->{
                                assert k.equals(id);
                                int offset=hits.getAndIncrement()%n;
                                double lag=clock.pos*50-settings.marker(k,offset);
                                assert lag>=0 && lag<step;
                            });
                        }
                        assert hits.get()==(cycle+1)*n : id;
                    }
                    marks+=n;clips++;count+=n;
                }
                assert count>0;
                System.out.println("PASS: "+settings.preset+" "+settings.catalog.size()+" IDs / "+count+" markers");
                files++;
            }
        }
        assert files>=5 && marks>=clips && clips>0;
        System.out.println("PASS: "+files+" profiles, "+clips+" clips, "+marks+" markers at 0.5x and 2x");
    }
}
