package net.runelite.client.plugins.microbot.accountstarter;

import java.util.concurrent.atomic.AtomicLong;

/** A gate around Microbot's single periodic task: no parallel action tasks or queued event work. */
public final class EventLoop implements Runnable {
    private static final AtomicLong events=new AtomicLong();
    private final Runnable loop;
    private long revision,finished;
    private boolean started;
    private EventLoop(Runnable loop){this.loop=loop;}
    public static Runnable wrap(Runnable loop){return new EventLoop(loop);}
    public static void signal(){events.incrementAndGet();}
    static boolean due(boolean started,long elapsed,long previous,long current){
        return !started || elapsed>=600_000_000L || (elapsed>=300_000_000L && previous!=current);
    }
    @Override public void run(){
        long now=System.nanoTime(),current=events.get();
        if(!due(started,now-finished,revision,current))return;
        started=true;revision=current;
        long start=Performance.LOOP.begin();
        try{loop.run();}finally{Performance.LOOP.end(start);finished=System.nanoTime();Performance.report();}
    }
}
