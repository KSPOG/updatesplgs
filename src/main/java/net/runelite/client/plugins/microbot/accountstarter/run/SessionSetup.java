package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.runelite.api.GameState;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.accountstarter.PendingAction;
import net.runelite.client.plugins.microbot.accountselector.AutoLoginPlugin;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerPlugin;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.breakhandler.breakhandlerv2.BreakHandlerV2Plugin;
import net.runelite.client.plugins.microbot.breakhandler.breakhandlerv2.BreakHandlerV2State;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.security.LoginManager;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

/** Login and camera setup run only on the script worker. */
public final class SessionSetup {
    private static final Logger log=LoggerFactory.getLogger(SessionSetup.class);
    static final int MIN_PITCH=345;
    public static final int MAX_LOGIN_TRIES=30;
    private final Random random;
    private long nextLoginAt,frameDueAt,welcomeDueAt,pitchFixAt,nextHold;
    private int loginTries,framedZoom;
    private boolean wasLoggedOut,framed,fromWelcome;
    private PendingAction<Void> welcome;
    public SessionSetup(Random random){this.random=random;}
    public enum Login {WAIT,LOGIN,NO_PROFILE}
    static Login login(boolean atLoginScreen,boolean breakActive,boolean autoLogin,boolean attemptActive,boolean playerHasInput,boolean hasProfile,boolean due){
        if(!atLoginScreen||breakActive||autoLogin||attemptActive||playerHasInput||!due)return Login.WAIT;
        return hasProfile?Login.LOGIN:Login.NO_PROFILE;
    }
    public static boolean breakActive(){
        return (Microbot.isPluginEnabled(BreakHandlerPlugin.class)&&BreakHandlerScript.isBreakActive())
                ||(Microbot.isPluginEnabled(BreakHandlerV2Plugin.class)&&BreakHandlerV2State.isBreakActive());
    }
    public String whileLoggedOut(){
        GameState state=Microbot.getClient().getGameState();
        if(state!=GameState.LOADING)wasLoggedOut=true;
        framed=false;frameDueAt=0;welcomeDueAt=0;welcome=null;nextHold=0;pitchFixAt=0;
        long now=System.currentTimeMillis();
        Login next=login(state==GameState.LOGIN_SCREEN,breakActive(),Microbot.isPluginEnabled(AutoLoginPlugin.class),LoginManager.isLoginAttemptActive(),InputArbiter.isHuman(),LoginManager.getActiveProfile()!=null,now>=nextLoginAt);
        if(next==Login.NO_PROFILE)return "logged out, and there is no login profile to log back in with";
        if(next==Login.LOGIN){
            if(++loginTries>MAX_LOGIN_TRIES)return "could not log in after "+MAX_LOGIN_TRIES+" tries";
            nextLoginAt=now+8000+random.nextInt(7001);log.info("Account Starter: at the login screen; logging back in");LoginManager.login();
        }
        return null;
    }
    private static long activeMillis(){return ScriptPauseController.activeTimeNanos()/1_000_000L;}
    public boolean busy(){
        long now=activeMillis();
        if(Rs2Widget.isWidgetVisible(InterfaceID.WelcomeScreen.PLAY)){
            framed=false;frameDueAt=0;fromWelcome=true;
            if(welcome!=null){
                if(welcome.valid()&&!welcome.expired())return true;
                welcome=null;welcomeDueAt=0;
            }
            if(welcomeDueAt==0){welcomeDueAt=now+600+random.nextInt(901);return true;}
            if(now<welcomeDueAt)return true;
            welcomeDueAt=0;
            if(Rs2Widget.clickWidget(InterfaceID.WelcomeScreen.PLAY))welcome=new PendingAction<>(null,3000);
            return true;
        }
        welcome=null;welcomeDueAt=0;
        if(framed)return false;
        if(frameDueAt==0){frameDueAt=now+(fromWelcome?1000+random.nextInt(2001):600+random.nextInt(901));fromWelcome=false;}
        if(now<frameDueAt)return true;
        framed=true;frameDueAt=0;frame();return false;
    }
    public boolean backFromLogout(){
        loginTries=0;if(!wasLoggedOut)return false;wasLoggedOut=false;
        // AccountStarterScript already verifies at least three settled game ticks after login.
        return true;
    }
    public void hold(){
        long now=activeMillis();
        if(framedZoom<=0||now<nextHold)return;
        nextHold=now+600;
        if(Rs2Player.isMoving()||Rs2Player.isAnimating())return;
        if(Rs2Camera.getZoom()>framedZoom+10){Rs2Camera.setZoom(framedZoom);Global.sleep(200+random.nextInt(201));}
        if(Rs2Camera.getPitch()>=MIN_PITCH){pitchFixAt=0;return;}
        if(pitchFixAt==0){pitchFixAt=now+3000+random.nextInt(57001);return;}
        if(now<pitchFixAt)return;
        pitchFixAt=0;Rs2Camera.setPitch(355+random.nextInt(29));Global.sleep(200+random.nextInt(201));
    }
    private void frame(){
        List<Runnable> steps=new ArrayList<>();
        if(Rs2Camera.getZoom()>140)steps.add(()->Rs2Camera.setZoom(100+random.nextInt(26)));
        if(Rs2Camera.getPitch()<MIN_PITCH)steps.add(()->Rs2Camera.setPitch(355+random.nextInt(29)));
        if(random.nextDouble()<0.6){int by=(random.nextBoolean()?1:-1)*(15+random.nextInt(46));steps.add(()->Rs2Camera.setAngle(Math.floorMod(Rs2Camera.getAngle()+by,360),10));}
        Collections.shuffle(steps,random);
        for(int i=0;i<steps.size();i++){if(i>0)Global.sleep(180+random.nextInt(381));steps.get(i).run();}
        framedZoom=Rs2Camera.getZoom();log.info("Account Starter: camera framed (zoom {}, pitch {})",framedZoom,Rs2Camera.getPitch());
    }
}
