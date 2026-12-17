package io.github.ttxstm.tandem;

public final class LinkProbe {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        if (port < 1024 || port == 12345) throw new IllegalArgumentException("Only a simulator port");
        int version=Integer.parseInt(args[1]);
        String test=args[2];
        try (LocalLink link=new LocalLink(version)) {
            link.open(port);
            for (int i=0; i<110 && link.phase()==LocalLink.Phase.CONNECTING; i++) Thread.sleep(50);
            assert link.phase()==LocalLink.Phase.CHOOSE : link.phase();
            Thread.sleep(160);
            assert !link.pulse(2,240);
            var options=link.motors();
            assert !options.isEmpty();
            if(test.equals("sustain") || test.equals("sustainNuc")){
                var motor=options.getFirst();
                assert link.arm(motor,3);
                assert link.pulse(1,750,0,true);
                assert link.extend(3,750);
                assert !link.extend(1,2001);
                Thread.sleep(470);assert link.extend(1,1120);
                Thread.sleep(480);assert link.extend(1,1600);
                Thread.sleep(330);assert !link.arm(motor,1);
                Thread.sleep(510);assert !link.extend(2,1900);
                assert link.arm(motor,1);
                System.out.println("PASS: "+test+" immediate upgrade, 1.6s hold, no late restart");
                return;
            }
            if(test.startsWith("blend")){
                var dir=java.nio.file.Files.createTempDirectory("tandem-blend");
                try {
                    var s=new Session(dir);
                    s.tick(true,false,true,false);
                    s.mode=version==4?1:2;
                    s.link=link;
                    var motor=options.stream().filter(m->!m.motion()).toList().getLast();
                    s.select(motor);s.cap=2;
                    assert s.start();
                    s.library.set("xp",new Feedback.Effect(true,1,550,0));
                    s.library.set("achievement",new Feedback.Effect(true,3,150,0));
                    s.library.set("damage",new Feedback.Effect(true,1,550,0));
                    s.event(Feedback.Cue.XP);
                    long start=s.waveAt;
                    assert s.waveGrade==1 && s.waveMs==550;
                    Thread.sleep(140);
                    s.event(Feedback.Cue.ACHIEVEMENT);
                    assert s.waveGrade==2 && s.waveAt==start && s.waveMs==550;
                    Thread.sleep(190);
                    s.damage(1);
                    assert s.waveGrade==2 && s.waveAt==start && s.waveMs>=850;
                    if(test.equals("blendCancel"))s.stop();
                    Thread.sleep(330);
                    if(!test.equals("blendCancel")){
                        assert !link.arm(motor,1);
                        Thread.sleep(390);
                        assert link.arm(motor,1);
                    }
                    s.stop();
                }finally{java.nio.file.Files.deleteIfExists(dir);}
                System.out.println("PASS: v"+version+" "+test+" 1 -> 3 -> 1 limited to 2, one stop");
                return;
            }
            if(test.startsWith("travel") || test.startsWith("spin")){
                boolean linear=test.startsWith("travel");
                var motion=options.stream().filter(m->m.motion()&&m.linear()==linear).findFirst().orElseThrow();
                assert !link.arm(motion,3);
                assert link.arm(motion,3,true,true);
                assert link.pulse(3,350,0);
                assert !link.pulse(3,350,0);
                if(test.endsWith("Cancel")){Thread.sleep(70);link.stop();}
                Thread.sleep(800);
                assert (link.phase()==LocalLink.Phase.FAILED)==(test.endsWith("Cancel")||test.endsWith("NoAck"));
                System.out.println("PASS: v"+version+" "+test);
                return;
            }
            var m=options.stream().filter(o->!o.motion()).toList().getLast();
            assert link.arm(m,1);
            assert !link.pulse(1,5000);
            if (test.equals("ramp")) {
                assert !link.pulse(3,500,3);
                assert link.pulse(3,560,1);
                assert !link.arm(m,3);
                Thread.sleep(1300);
                assert link.arm(m,1);
                assert link.pulse(3,560,2);
                Thread.sleep(760);
                assert link.phase()==LocalLink.Phase.ACTIVE;
                System.out.println("PASS: capped rise and fade");
                return;
            }
            assert link.pulse(3,240);
            assert !link.pulse(3,240);
            if (test.equals("removed") || test.equals("noack")) {
                for (int i=0;i<55 && link.phase()!=LocalLink.Phase.FAILED;i++) Thread.sleep(50);
                assert link.phase()==LocalLink.Phase.FAILED;
                assert !link.pulse(1,250);
            } else {
                Thread.sleep(910);
                assert link.phase()==LocalLink.Phase.ACTIVE;
                assert link.pulse(1,700);
                Thread.sleep(70);
            }
            System.out.println("PASS: v"+version+" "+test+" "+m.label());
        }
    }
}
