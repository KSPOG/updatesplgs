package net.runelite.client.plugins.microbot.accountstarter;

import com.google.inject.Provides;
import net.runelite.api.events.*;
import java.util.ArrayList;
import java.util.List;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import javax.inject.Inject;

@PluginDescriptor(
    name = AccountStarterPlugin.PREFIX + "Account Starter",
    description = "Sets up a fresh F2P account through Adventure Paths and Mudfoot's Big Adventure. Quest-only mode for mains.",
    tags = {"account builder", "adventure paths", "f2p", "quest", "irked"}, authors = {"irkedMATT"},
    version = AccountStarterPlugin.version, minClientVersion = "2.6.72",
    iconUrl = "https://chsami.github.io/Microbot-Hub/AccountStarterPlugin/assets/icon.png",
    cardUrl = "https://chsami.github.io/Microbot-Hub/AccountStarterPlugin/assets/card.png",
    enabledByDefault = false, isExternal = true
)
public class AccountStarterPlugin extends Plugin {
    static final String version = "1.1.6";
    static final String PREFIX = "<html>[<font color=#FF8FB1>irk</font>] ";
    @Inject private AccountStarterConfig config;
    @Inject private AccountStarterScript script;
    @Inject private ItemManager itemManager;
    @Inject private EventBus eventBus;
    @Inject private OverlayManager overlayManager;
    @Inject private AccountStarterOverlay overlay;
    private final List<EventBus.Subscriber> subscribers = new ArrayList<>();
    @Provides AccountStarterConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(AccountStarterConfig.class);
    }
    @Override protected void startUp() {
        StateChanges.SESSION.changed();
        Performance.enabled(config.performanceDiagnostics());
        subscribers.add(eventBus.register(GameStateChanged.class, e -> { StateChanges.SESSION.changed(); StateChanges.LOOT.changed(); PatchSupport.clearAttackObservation(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(InteractingChanged.class, e -> { PatchSupport.interactionChanged(e); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(StatChanged.class, e -> { StateChanges.STATS.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(ItemContainerChanged.class, e -> { StateChanges.containerChanged(e.getContainerId()); StateChanges.LOOT.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(VarbitChanged.class, e -> { StateChanges.varbitChanged(e.getVarbitId()); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(GameObjectSpawned.class, e -> { StateChanges.OBJECTS.changed(); PatchSupport.resourceChanged(e.getTile(),e.getGameObject()); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(GameObjectDespawned.class, e -> { StateChanges.OBJECTS.changed(); PatchSupport.resourceChanged(e.getTile(),e.getGameObject()); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(ItemSpawned.class, e -> { StateChanges.LOOT.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(ItemDespawned.class, e -> { StateChanges.LOOT.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(ItemQuantityChanged.class, e -> { StateChanges.LOOT.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(ConfigChanged.class, e -> { if (AccountStarterConfig.GROUP.equals(e.getGroup())) { StateChanges.CONFIG.changed(); if ("performanceDiagnostics".equals(e.getKey())) Performance.enabled(config.performanceDiagnostics()); EventLoop.signal(); } }, 0f));
        subscribers.add(eventBus.register(ProfileChanged.class, e -> { StateChanges.CONFIG.changed(); Performance.enabled(config.performanceDiagnostics()); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(RuneScapeProfileChanged.class, e -> { StateChanges.SESSION.changed(); StateChanges.CONFIG.changed(); StateChanges.LOOT.changed(); EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(AnimationChanged.class, e -> { if(e.getActor()==net.runelite.client.plugins.microbot.Microbot.getClient().getLocalPlayer()) EventLoop.signal(); }, 0f));
        subscribers.add(eventBus.register(WidgetLoaded.class, e -> EventLoop.signal(), 0f));
        subscribers.add(eventBus.register(NpcDespawned.class, e -> EventLoop.signal(), 0f));
        script.run(config, this, itemManager);
        overlayManager.add(overlay);
        subscribers.add(eventBus.register(GameTick.class, e -> { StateChanges.LOOT.changed(); StateChanges.OBJECTS.changed(); PatchSupport.clearResourceProbe(); EventLoop.watch(); script.onGameTick(e); }, 0f));
    }
    @Override protected void shutDown() {
        subscribers.forEach(eventBus::unregister);
        subscribers.clear();
        PatchSupport.clearResourceProbe();
        PatchSupport.clearAttackObservation();
        StateChanges.SESSION.changed();
        overlayManager.remove(overlay);
        EventLoop.clear();
        script.shutdown();
        Performance.enabled(false);
    }
}
