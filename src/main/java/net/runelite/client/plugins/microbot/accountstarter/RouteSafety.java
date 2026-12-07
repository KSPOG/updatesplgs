package net.runelite.client.plugins.microbot.accountstarter;

import java.util.*;
import java.util.function.Predicate;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.accountstarter.logic.WildernessGuard;

/** Reuse the result only for the exact same route, session and native predicate. Client thread only. */
public final class RouteSafety {
    private static List<WorldPoint> previous;
    private static long session;
    private static Predicate<WorldPoint> check;
    private static boolean safe;
    private RouteSafety(){}
    public static boolean routeSafe(List<WorldPoint> route,Predicate<WorldPoint> wilderness){
        long start=Performance.ROUTE.begin();
        try{
            if(route==null)return false;
            long now=StateChanges.SESSION.revision();
            if(session==now && check==wilderness && previous!=null && previous.equals(route))return safe;
            // Validate and store the same immutable copy; mutations never reuse a stale decision.
            List<WorldPoint> copy=new ArrayList<>(route);
            boolean result=WildernessGuard.routeSafe(copy,wilderness);
            previous=copy;session=now;check=wilderness;safe=result;
            return result;
        }finally{Performance.ROUTE.end(start);}
    }
    public static void clear(){previous=null;check=null;}
}
