package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.*;
import net.runelite.api.*;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.accountstarter.StateChanges;
import net.runelite.client.plugins.microbot.accountstarter.Performance;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.obstacle.LiveScene;
import net.runelite.client.plugins.microbot.util.walker.obstacle.Rs2LiveScene;
import static net.runelite.api.CollisionDataFlag.*;

/** A shared native LiveScene backed by the existing bounded reachability search. */
public final class Reach {
    private static final int TILES = 32;
    private static int tick = -1, world, baseX, baseY, lastPlane;
    private static long session, objects;
    private static WorldView view;
    private static SceneReach tiles;
    private Reach() {}

    static Set<WorldPoint> tiles() {
        long t=Performance.REACH.begin();
        try{return Microbot.getClientThread().runOnClientThreadOptional(Reach::read).orElse(Set.of());}
        finally{Performance.REACH.end(t);}
    }
    private static Set<WorldPoint> read() {
        Client c = Microbot.getClient();
        Player player = c.getLocalPlayer();
        WorldView v = c.getTopLevelWorldView();
        if (player == null || v == null || c.getGameState() != GameState.LOGGED_IN || v.getScene() == null
                || player.getWorldView() != v) { tiles = null; return Set.of(); }
        WorldPoint me = player.getWorldLocation();
        if (me == null) { tiles = null; return Set.of(); }
        int now = c.getTickCount(), plane = v.getPlane();
        long currentSession = StateChanges.SESSION.revision(), currentObjects = StateChanges.OBJECTS.revision();
        CollisionData[] maps = v.getCollisionMaps();
        int[][] flags = maps != null && plane >= 0 && plane < maps.length && maps[plane] != null ? maps[plane].getFlags() : null;
        if (flags == null) { tiles = null; return Set.of(); }
        boolean plain = !v.getScene().isInstance();
        boolean same = tiles != null && !tiles.isEmpty() && currentSession == session && v == view && c.getWorld() == world
                && me.equals(tiles.scene.playerLocation()) && v.getBaseX() == baseX && v.getBaseY() == baseY
                && plane == lastPlane && now >= tick;
        if (same && (plain ? tiles.window != null && tiles.window.matches(flags) : tiles.window == null && now == tick && currentObjects == objects)) return tiles;
        CollisionWindow window = plain ? CollisionWindow.capture(flags, me.getX()-v.getBaseX(), me.getY()-v.getBaseY()) : null;
        if(plain && window==null) { tiles=null; return Set.of(); }
        tiles = new SceneReach(me, Rs2Tile.getReachableTilesFromTile(me, TILES), window, v.getBaseX(), v.getBaseY());
        tick = now; session = currentSession; objects = currentObjects; view = v;
        world = c.getWorld(); baseX = v.getBaseX(); baseY = v.getBaseY(); lastPlane = plane;
        return tiles;
    }

    /** 32 steps plus one tile for object-side checks; never reuse incomplete or nonstandard arrays. */
    public static final class CollisionWindow {
        private final int x, y;
        private final int[][] flags;
        private CollisionWindow(int x, int y, int[][] flags) { this.x=x; this.y=y; this.flags=flags; }
        public static CollisionWindow capture(int[][] source, int cx, int cy) {
            if (source == null || source.length != 104 || cx < 0 || cx >= 104 || cy < 0 || cy >= 104) return null;
            int x = Math.max(0,cx-TILES-1), y = Math.max(0,cy-TILES-1);
            int endX = Math.min(104,cx+TILES+2), endY = Math.min(104,cy+TILES+2);
            int[][] data = new int[endX-x][];
            for (int i=0;i<data.length;i++) {
                if (source[x+i] == null || source[x+i].length != 104) return null;
                data[i] = Arrays.copyOfRange(source[x+i],y,endY);
            }
            return new CollisionWindow(x,y,data);
        }
        public boolean matches(int[][] source) {
            if (source == null || source.length != 104) return false;
            for (int i=0;i<flags.length;i++) {
                int[] row=source[x+i];
                if (row == null || row.length != 104 || !Arrays.equals(flags[i],0,flags[i].length,row,y,y+flags[i].length)) return false;
            }
            return true;
        }
        public int cells() { return flags.length * flags[0].length; }
        int at(int sx,int sy) {
            int i=sx-x,j=sy-y;
            return i<0 || i>=flags.length || j<0 || j>=flags[i].length ? -1 : flags[i][j];
        }
    }
    /** Set compatibility for existing callers; native LiveScene is the membership authority. */
    private static final class SceneReach extends AbstractSet<WorldPoint> {
        final LiveScene scene;
        final Set<WorldPoint> keys;
        final CollisionWindow window;
        final int bx,by;
        SceneReach(WorldPoint from, Map<WorldPoint,Integer> reach, CollisionWindow window,int bx,int by) {
            Map<WorldPoint,Integer> data=Collections.unmodifiableMap(reach);
            scene=new Rs2LiveScene(from,data); keys=data.keySet(); this.window=window; this.bx=bx; this.by=by;
        }
        @Override public Iterator<WorldPoint> iterator() { return keys.iterator(); }
        @Override public int size() { return keys.size(); }
        @Override public boolean contains(Object o) { return o instanceof WorldPoint && scene.isReachable((WorldPoint)o); }
        boolean side(WorldPoint outside,int dx,int dy) {
            if (!scene.isReachable(outside)) return false;
            if (window == null) return true; // preserve the previous instance fallback
            int x=outside.getX()-bx,y=outside.getY()-by;
            return clearSide(window.at(x,y),window.at(x+dx,y+dy),dx,dy);
        }
    }
    /** Object footprints are commonly movement-blocked; only check the intervening wall bits. */
    public static boolean clearSide(int outside,int inside,int dx,int dy) {
        if (Math.abs(dx)+Math.abs(dy)!=1 || outside == -1 || inside == -1) return false;
        int a=dx==1?BLOCK_MOVEMENT_EAST:dx==-1?BLOCK_MOVEMENT_WEST:dy==1?BLOCK_MOVEMENT_NORTH:BLOCK_MOVEMENT_SOUTH;
        int b=dx==1?BLOCK_MOVEMENT_WEST:dx==-1?BLOCK_MOVEMENT_EAST:dy==1?BLOCK_MOVEMENT_SOUTH:BLOCK_MOVEMENT_NORTH;
        return (outside&a)==0 && (inside&b)==0;
    }
    private static boolean side(Set<WorldPoint> reach,WorldPoint p,int dx,int dy) {
        return reach instanceof SceneReach ? ((SceneReach)reach).side(p,dx,dy) : reach.contains(p);
    }
    public static boolean touches(WorldArea area,Set<WorldPoint> reach) {
        if (area==null) return false;
        int x0=area.getX(), y0=area.getY(), x1=x0+area.getWidth()-1, y1=y0+area.getHeight()-1,z=area.getPlane();
        for (int x=x0;x<=x1;x++)
            if (side(reach,new WorldPoint(x,y0-1,z),0,1)||side(reach,new WorldPoint(x,y1+1,z),0,-1)) return true;
        for (int y=y0;y<=y1;y++)
            if (side(reach,new WorldPoint(x0-1,y,z),1,0)||side(reach,new WorldPoint(x1+1,y,z),-1,0)) return true;
        return false;
    }
}
