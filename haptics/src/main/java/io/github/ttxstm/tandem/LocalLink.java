package io.github.ttxstm.tandem;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

/** One connection, one explicitly selected output. Losing it requires manual re-arming. */
final class LocalLink implements WebSocket.Listener, AutoCloseable {
    enum Phase { CONNECTING, CHOOSE, ACTIVE, FAILED, CLOSED }
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Tandem deadline");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
        .connectTimeout(Duration.ofSeconds(3)).build();
    private final StringBuilder buffer = new StringBuilder();
    private final Set<Integer> outstanding = new HashSet<>();
    private final int version;
    private volatile Phase phase = Phase.CONNECTING;
    private volatile List<Protocol.Motor> motors = List.of();
    private Protocol.Motor selected;
    private WebSocket socket;
    private int id = 1, listRequest, cap;
    private boolean identified, patterns, moving, reverse, returning;
    private boolean blending,shortWatchdog;
    private long started,deadline,levelAt;
    private int peak,level,wanted,levelAck,initialAck,stopAck;
    private ScheduledFuture<?> levelTask,refreshTask;
    private int legRequest;
    private long next;
    private ScheduledFuture<?> stopTask, pingTask, transition;
    private long generation;
    private CompletableFuture<?> pending = CompletableFuture.completedFuture(null);

    LocalLink(int version) { this.version = version; }
    Phase phase() { return phase; }
    List<Protocol.Motor> motors() { return motors; }
    void open() { open(12345); }
    void open(int port) {
        HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(3))
            .buildAsync(URI.create("ws://127.0.0.1:" + port), this)
            .exceptionally(e -> { fail(); return null; });
        CLOCK.schedule(() -> {
            synchronized (this) { if (phase == Phase.CONNECTING) fail(); }
        }, 4500, MILLISECONDS);
    }

    private void send(JsonObject body, boolean ack) {
        if (ack) {
            int seq = id;
            outstanding.add(seq);
            CLOCK.schedule(() -> {
                synchronized (this) { if (outstanding.remove(seq)) fail(); }
            }, 1800, MILLISECONDS);
        }
        WebSocket target = socket;
        pending = pending.thenCompose(v -> target.sendText("[" + body + "]", true))
            .orTimeout(650, MILLISECONDS);
        pending.whenComplete((v,e) -> { if (e != null) fail(); });
    }

    @Override public synchronized void onOpen(WebSocket ws) {
        if (phase != Phase.CONNECTING) { ws.abort(); return; }
        socket = ws;
        ws.request(1);
        send(Protocol.hello(version), false);
    }

    @Override public synchronized CompletionStage<?> onText(WebSocket ws, CharSequence bytes, boolean last) {
        if (phase == Phase.CLOSED || phase == Phase.FAILED) return null;
        try {
            if (buffer.length() + bytes.length() > 262144) throw new IllegalArgumentException();
            buffer.append(bytes);
            if (last) {
                for (JsonElement elem : JsonParser.parseString(buffer.toString()).getAsJsonArray()) {
                    receive(elem.getAsJsonObject());
                    if (phase == Phase.FAILED) return null;
                }
                buffer.setLength(0);
            }
            ws.request(1);
        } catch (RuntimeException e) { fail(); }
        return null;
    }

    private void receive(JsonObject msg) {
        if (msg.has("Error")) { fail(); return; }
        if (msg.has("ServerInfo")) {
            var info = msg.getAsJsonObject("ServerInfo");
            if (identified || Protocol.number(info.get("Id")) != 1
                || Protocol.number(info.get(version == 4 ? "ProtocolVersionMajor" : "MessageVersion")) != version) {
                fail(); return;
            }
            identified = true;
            String name = info.get("ServerName").getAsString();
            shortWatchdog=name.equals("Tandem Love Spouse");
            patterns = name.equals("Love Spouse NUC") || shortWatchdog;
            if (patterns && version == 3) { fail(); return; }
            int ping = Protocol.number(info.get("MaxPingTime"));
            if (ping > 0) {
                if (ping < 250) { fail(); return; }
                pingTask = CLOCK.scheduleAtFixedRate(this::ping, ping / 2, ping / 2, MILLISECONDS);
            }
            requestList();
        } else if (msg.has("DeviceList") && identified) {
            var list = msg.getAsJsonObject("DeviceList");
            int reply = Protocol.number(list.get("Id"));
            if (reply != listRequest && reply != 0) return;
            List<Protocol.Motor> updated = Protocol.motors(list.get("Devices"), version, patterns);
            if (selected != null && !updated.contains(selected)) { fail(); return; }
            motors = updated;
            if (selected == null && (reply == listRequest || phase == Phase.CHOOSE)) phase = Phase.CHOOSE;
        } else if (msg.has("DeviceRemoved") || msg.has("DeviceAdded")) {
            if (selected != null || !identified) fail();
            else requestList();
        } else if (msg.has("Ok")) {
            int reply=Protocol.number(msg.getAsJsonObject("Ok").get("Id"));
            if(!outstanding.remove(reply))return;
            if(reply==stopAck){
                stopAck=0;
                if(patterns)next=Math.max(next,System.nanoTime()+MILLISECONDS.toNanos(360));
            }
            if(reply==levelAck && moving && blending)applyLevel(generation);
        }
    }

    private void requestList() {
        motors = List.of();
        listRequest = ++id;
        send(Protocol.message("RequestDeviceList", listRequest), false);
    }

    private synchronized void ping() {
        if (phase != Phase.CLOSED && phase != Phase.FAILED) send(Protocol.message("Ping", ++id), true);
    }

    synchronized boolean arm(Protocol.Motor target, int strength) {
        return arm(target,strength,false,false);
    }

    synchronized boolean arm(Protocol.Motor target,int strength,boolean backwards,boolean acknowledged) {
        if ((phase != Phase.CHOOSE && phase != Phase.ACTIVE) || moving || target == null || !motors.contains(target)
                || target.level(1, strength) == 0 || target.motion() && !acknowledged
                || backwards && !target.reversible()) return false;
        selected = target;
        reverse = backwards;
        cap = strength;
        phase = Phase.ACTIVE;
        return true;
    }

    synchronized boolean pulse(int grade, int ms) {
        return pulse(grade,ms,0);
    }

    synchronized boolean pulse(int grade, int ms, int shape) {
        return pulse(grade,ms,shape,false);
    }

    synchronized boolean pulse(int grade,int ms,int shape,boolean blend) {
        if (phase != Phase.ACTIVE || moving || stopAck!=0 || System.nanoTime() < next || ms < 150 || ms > 750
                || !pending.isDone() || pending.isCompletedExceptionally()) return false;
        if (shape < 0 || shape > 2) return false;
        int n = selected.level(grade, cap);
        if (n == 0) return false;
        blending=blend && !selected.motion();
        if (selected.linear())return travel(n,selected.leg(ms));
        int low = Math.max(1,n/3);
        boolean ramp = shape > 0 && n > low && ms/2 >= Math.max(115, selected.gap());
        moving = true;
        long token = ++generation;
        started=System.nanoTime();
        deadline=started+MILLISECONDS.toNanos(ms);
        peak=n;
        wanted=level=ramp && shape==1?low:n;
        levelAt=started;
        levelTask=refreshTask=null;
        stopTask = CLOCK.schedule(() -> endPulse(token), ms, MILLISECONDS);
        if (ramp) {
            long due = System.nanoTime() + MILLISECONDS.toNanos(ms-80);
            transition = CLOCK.schedule(() -> {
                synchronized(this) {
                    if (moving && generation == token && phase == Phase.ACTIVE && System.nanoTime() < due) {
                        if(blending){
                            if(peak!=n)return;
                            wanted=shape==1?n:low;
                            applyLevel(token);
                        }else if(pending.isDone())send(Protocol.play(version,++id,selected,shape==1 ? n : low,reverse),true);
                    }
                }
            },ms/2,MILLISECONDS);
        }
        initialAck=levelAck=++id;
        send(Protocol.play(version,levelAck,selected,level,reverse),true);
        return phase == Phase.ACTIVE;
    }

    // One active vibration, one stop deadline. A stronger cue replaces the
    // setpoint in place. Never restart a pulse from an expired callback.
    synchronized boolean extend(int grade,int totalMs){
        if(!moving || !blending || phase!=Phase.ACTIVE || selected.motion()
            || totalMs<150 || totalMs>Feedback.Limit.MAX_SERIES || System.nanoTime()>=deadline)return false;
        int n=selected.level(grade,cap);
        if(n==0)return false;
        deadline=Math.max(deadline,started+MILLISECONDS.toNanos(totalMs));
        long token=generation;
        if(n>peak){
            if(transition!=null)transition.cancel(false);
            wanted=peak=n;
        }
        applyLevel(token);
        if(phase!=Phase.ACTIVE)return false;
        // The bundled bridge times out after 1250 ms without a setpoint.
        // Reaffirm a long run once, without changing strength or sending zero.
        if(shortWatchdog && totalMs>1000 && refreshTask==null){
            refreshTask=CLOCK.schedule(()->refresh(token),Math.max(0,
                started+MILLISECONDS.toNanos(1000)-System.nanoTime()),TimeUnit.NANOSECONDS);
        }
        return phase==Phase.ACTIVE;
    }
    private synchronized void refresh(long token){
        if(!moving || generation!=token || !blending || phase!=Phase.ACTIVE)return;
        long now=System.nanoTime();
        if(now>=deadline || now-levelAt>=MILLISECONDS.toNanos(1200)
            || levelAt-started>=MILLISECONDS.toNanos(800) || outstanding.contains(levelAck))return;
        level=0; // Invalidate only the local cache. No zero command is sent.
        applyLevel(token);
    }
    private synchronized void applyLevel(long token){
        if(!moving || generation!=token || !blending || phase!=Phase.ACTIVE
            || wanted==level || outstanding.contains(levelAck))return;
        long now=System.nanoTime();
        long due=levelAt+MILLISECONDS.toNanos(selected.gap());
        if(now>=deadline || due>=deadline)return;
        if(shortWatchdog && now-levelAt>=MILLISECONDS.toNanos(1200)){halt(true);return;}
        if(now<due || !pending.isDone()){
            if(levelTask!=null)levelTask.cancel(false);
            levelTask=CLOCK.schedule(()->applyLevel(token),
                Math.max(MILLISECONDS.toNanos(1),due-now),TimeUnit.NANOSECONDS);
            return;
        }
        level=wanted;levelAt=now;levelAck=++id;
        send(Protocol.play(version,levelAck,selected,level,false),true);
    }

    // Never queue a mechanical return beyond a cancellation or a lost acknowledgement.
    // Timed positions already accepted by the hardware can finish independently.
    private boolean travel(int distance,int leg) {
        moving=true;returning=false;
        long token=++generation;
        legRequest=++id;
        send(Protocol.move(version,legRequest,selected,distance,reverse,leg),true);
        if(phase!=Phase.ACTIVE)return false;
        long deadline=System.nanoTime()+MILLISECONDS.toNanos(leg+150);
        transition=CLOCK.schedule(()->{
            synchronized(this){
                if(token!=generation || phase!=Phase.ACTIVE || !moving)return;
                if(System.nanoTime()>deadline || outstanding.contains(legRequest) || !pending.isDone()){fail();return;}
                returning=true;
                legRequest=++id;
                send(Protocol.move(version,legRequest,selected,0,reverse,leg),true);
                if(phase==Phase.ACTIVE)stopTask=CLOCK.schedule(()->endPulse(token),leg,MILLISECONDS);
            }
        },leg,MILLISECONDS);
        return true;
    }

    private synchronized void endPulse(long token) {
        if(generation!=token)return;
        // An upgrade sent just before the old deadline may still be in flight.
        // The original start must be acknowledged before extending the stop.
        if(blending && moving && phase==Phase.ACTIVE && !outstanding.contains(initialAck)){
            long left=deadline-System.nanoTime();
            if(left>0){
                stopTask=CLOCK.schedule(()->endPulse(token),left,TimeUnit.NANOSECONDS);
                return;
            }
        }
        if(selected.linear() && (!returning || outstanding.contains(legRequest))){fail();return;}
        halt(false);
    }

    synchronized void stop() {halt(true);}

    private void halt(boolean interrupted) {
        if (!moving) return;
        moving = false;
        ++generation;
        if (transition != null) transition.cancel(false);
        if(levelTask!=null)levelTask.cancel(false);
        if(refreshTask!=null)refreshTask.cancel(false);
        next = System.nanoTime() + MILLISECONDS.toNanos(Math.max(blending?100:500, selected.gap()));
        if (stopTask != null) stopTask.cancel(false);
        if (socket != null && !socket.isOutputClosed()){
            stopAck=++id;
            send(Protocol.stop(version,stopAck,selected),phase==Phase.ACTIVE);
        }
        if(interrupted && selected.linear() && phase==Phase.ACTIVE)fail();
    }

    @Override public void onError(WebSocket ws, Throwable cause) { fail(); }
    @Override public CompletionStage<?> onClose(WebSocket ws, int status, String reason) { fail(); return null; }
    private synchronized void fail() { finish(Phase.FAILED); }
    @Override public synchronized void close() { finish(Phase.CLOSED); }
    private void finish(Phase end) {
        if (phase == Phase.FAILED || phase == Phase.CLOSED) return;
        phase = end;
        if (pingTask != null) pingTask.cancel(false);
        outstanding.clear();
        stop();
        WebSocket target = socket;
        if (target != null && !target.isOutputClosed()) {
            pending.thenCompose(v -> target.sendClose(1000, "Off")).orTimeout(800, MILLISECONDS)
                    .exceptionally(e -> { target.abort(); return null; });
        }
    }
}
