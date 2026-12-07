package net.runelite.client.plugins.microbot.accountstarter;

import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.atomic.LongAccumulator;
import org.slf4j.LoggerFactory;

/** Optional aggregate elapsed-time profiling. No per-operation logging or new executor. */
public enum Performance {
    LOOP, SNAPSHOT, REACH, NPC_SELECTION, STYLE, KIT, ROUTE, QUEST;
    private static volatile boolean enabled;
    private static volatile long nextReport;
    private final LongAdder calls=new LongAdder(), nanos=new LongAdder();
    private final LongAccumulator maximum=new LongAccumulator(Long::max,0);
    public static void enabled(boolean value) {
        enabled=value;
        if(value) nextReport=System.nanoTime()+30_000_000_000L;
        for(Performance p:values()){p.calls.reset();p.nanos.reset();p.maximum.reset();}
    }
    public long begin(){return enabled?System.nanoTime():0;}
    public void end(long start){if(start!=0 && enabled){long elapsed=Math.max(0,System.nanoTime()-start);calls.increment();nanos.add(elapsed);maximum.accumulate(elapsed);}}
    public static void report(){
        if(!enabled || System.nanoTime()-nextReport<0)return;
        nextReport=System.nanoTime()+30_000_000_000L;
        StringBuilder text=new StringBuilder("Account Starter performance (elapsed wall time, not CPU):");
        for(Performance p:values()){
            long count=p.calls.sumThenReset(),total=p.nanos.sumThenReset(),max=p.maximum.getThenReset();
            if(count>0)text.append(' ').append(p.name()).append(" calls=").append(count).append(" avg_us=").append(total/count/1000).append(" max_us=").append(max/1000).append(';');
        }
        LoggerFactory.getLogger(Performance.class).info(text.toString());
    }
}
