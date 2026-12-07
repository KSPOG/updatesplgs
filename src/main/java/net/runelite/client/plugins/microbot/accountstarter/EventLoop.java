package net.runelite.client.plugins.microbot.accountstarter;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Single fixed-delay worker with an independent, read-only GameTick health check. */
public final class EventLoop implements Runnable {
    private static final Logger LOG = LoggerFactory.getLogger(EventLoop.class);
    private static final ThreadLocal<EventLoop> WORKER = new ThreadLocal<>();
    private static volatile EventLoop active;
    private final Runnable loop;
    private volatile long lastProgress = System.nanoTime();
    private volatile String stage = "scheduled";
    private volatile boolean running, failed;
    private String lastReported = "";
    private long nextReport;
    private volatile long nextWatch;
    private EventLoop(Runnable loop){this.loop=loop;}
    public static Runnable wrap(Runnable loop){EventLoop worker=new EventLoop(loop);active=worker;return worker;}
    // Existing event listeners still invalidate their caches. No scheduler gate is used in this hotfix.
    public static void signal(){}
    public static void clear(){active=null;}
    public static void stage(String value){
        EventLoop w=WORKER.get(); if(w!=null){w.stage=value;w.lastProgress=System.nanoTime();}
    }
    public static void readinessBlocked(){
        if(ScriptPauseController.isPaused())stage("Microbot scripts are paused");
        else if(Microbot.pauseAllScripts.get())stage("Microbot pause-all is active");
        else if(InputArbiter.isHuman())stage("waiting for human input to become idle");
        else if(Thread.currentThread().isInterrupted())stage("worker interrupted");
        else stage("Microbot readiness blocked (native blocking event or game state)");
    }
    public static int rebaseFirstTick(int now,int first){return first<0 || now<first ? now:first;}
    public static void settling(int now,int first){stage("waiting for settled account (tick="+now+", first="+first+")");}
    public static void watch(){
        EventLoop w=active; if(w==null)return;
        long now=System.nanoTime();
        if(w.failed || now-w.lastProgress<15_000_000_000L || now-w.nextWatch<0)return;
        w.nextWatch=now+30_000_000_000L;
        LOG.warn("Account Starter: no worker progress for {} ms; stage={}; worker={}",(now-w.lastProgress)/1_000_000L,w.stage,w.running?"inside operation":"not executing");
    }
    @Override public void run(){
        WORKER.set(this);running=true;stage("checking Microbot readiness");
        long start=Performance.LOOP.begin();
        try{loop.run();}
        catch(RuntimeException|Error failure){
            failed=true;LOG.error("Account Starter: scheduled worker failed at "+stage,failure);throw failure;
        }finally{
            running=false;lastProgress=System.nanoTime();WORKER.remove();
            Performance.LOOP.end(start);Performance.report();
            long now=System.nanoTime();
            // Report the final state, not every intermediate stage in each cycle.
            if(!stage.equals(lastReported) && now-nextReport>=0){
                LOG.info("Account Starter: worker state: {}",stage);lastReported=stage;nextReport=now+5_000_000_000L;
            }else if(!stage.startsWith("activity executing") && now-nextReport>=0){
                LOG.info("Account Starter: still waiting: {}",stage);nextReport=now+15_000_000_000L;
            }
        }
    }
}
